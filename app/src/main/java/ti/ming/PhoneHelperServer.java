package ti.ming;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 后台虚拟屏助手：以 shell 身份建一块独立屏，帧经 localhost 回传 App，
 * App 侧点击/输入/启动 App 全部只作用在这块屏上。
 *
 * 屏由助手自己创建，displayId 由助手直接回报，不依赖 dumpsys 文本解析和
 * screencap 的 display token，因此不会出现「ID 失效 / 截到白图」。
 */
public final class PhoneHelperServer {

    private static final String TAG = "CxyraHelper";
    private static final String DISPLAY_NAME = "cxyra-vd";
    private int WIDTH = 720;
    private int HEIGHT = 1440;
    private int DPI = 320;
    private static final int PREVIEW_SHORT = 720;
    private static final long FRAME_INTERVAL_MS = 100L;

    private static final byte TYPE_FRAME = 1;
    private static final byte TYPE_JSON = 2;

    private final Context ctx;
    private final int port;
    private final String token;
    private final int appUid;

    private final AtomicBoolean released = new AtomicBoolean(false);
    private VirtualDisplay display;
    private int displayId = -1;
    private ImageReader reader;
    private HandlerThread frameThread;
    private Handler frameHandler;
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private final Object writeLock = new Object();

    private volatile long lastFrameAt = 0L;
    private volatile boolean framePending = false;

    public PhoneHelperServer(Context ctx, int port, String token, int appUid) {
        this.ctx = ctx;
        this.port = port;
        this.token = token;
        this.appUid = appUid;
    }

    public void start() {
        Thread t = new Thread(this::connectAndRun, "cxyra-helper-main");
        t.setDaemon(true);
        t.start();
    }

    private void connectAndRun() {
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", port), 8000);
            s.setTcpNoDelay(true);
            socket = s;
            in = new DataInputStream(s.getInputStream());
            out = new DataOutputStream(s.getOutputStream());
            JSONObject hello = new JSONObject();
            hello.put("ev", "hello");
            hello.put("token", token);
            hello.put("uid", appUid);
            hello.put("pid", android.os.Process.myPid());
            sendJson(hello);
            JSONObject ack = readJson();
            if (ack == null || !ack.optBoolean("ok")) {
                closeAll();
                return;
            }
            if (!createDisplay()) {
                closeAll();
                return;
            }
            JSONObject ready = new JSONObject();
            ready.put("ev", "ready");
            ready.put("display", displayId);
            ready.put("width", WIDTH);
            ready.put("height", HEIGHT);
            sendJson(ready);
            startFrames();
            commandLoop();
        } catch (Throwable t) {
            Log.w(TAG, "connect failed: " + t);
            closeAll();
        }
    }

    /** 按主屏等比缩放：dp 宽高与主屏一致，App 不会因为屏更窄而挤在一起。 */
    private void computeMetrics() {
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            android.view.Display d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            if (d != null) d.getRealMetrics(m);
            if (m.widthPixels > 0 && m.heightPixels > 0) {
                WIDTH = Math.min(1080, m.widthPixels);
                HEIGHT = (int) ((long) WIDTH * m.heightPixels / m.widthPixels);
                DPI = Math.max(160, (int) (m.densityDpi * (float) WIDTH / m.widthPixels));
            }
        } catch (Throwable t) {
            Log.w(TAG, "computeMetrics failed: " + t);
        }
        Log.i(TAG, "display metrics: " + WIDTH + "x" + HEIGHT + " @" + DPI + "dpi");
    }

    private boolean createDisplay() {
        computeMetrics();
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2);
            int flags = displayFlags(Build.VERSION.SDK_INT, true);
            try {
                display = createRaw(dm, reader.getSurface(), flags);
            } catch (Throwable t) {
                Log.w(TAG, "trusted display refused, retry public", t);
                display = createRaw(dm, reader.getSurface(),
                        displayFlags(Build.VERSION.SDK_INT, false));
            }
            if (display == null) return false;
            displayId = display.getDisplay().getDisplayId();
            setWindowingMode(displayId);
            Log.i(TAG, "display created id=" + displayId);
            return displayId > 0;
        } catch (Throwable t) {
            Log.e(TAG, "createDisplay failed", t);
            return false;
        }
    }

    /**
     * Android 15 的 DisplayManager 会用系统 context 的包名（android）去建屏，和 shell uid 对不上。
     * HelperContext 已让 DisplayManager 的 mContext 报 com.android.shell，走公开重载即可通过校验。
     */
    private VirtualDisplay createRaw(DisplayManager dm, android.view.Surface surface, int flags) {
        return dm.createVirtualDisplay(DISPLAY_NAME, WIDTH, HEIGHT, DPI, surface, flags);
    }

    private void startFrames() {
        frameThread = new HandlerThread("cxyra-helper-frames");
        frameThread.start();
        frameHandler = new Handler(frameThread.getLooper());
        reader.setOnImageAvailableListener(r -> scheduleFrame(), frameHandler);
        frameHandler.post(this::scheduleFrame);
    }

    private void scheduleFrame() {
        if (released.get() || framePending) return;
        long wait = lastFrameAt + FRAME_INTERVAL_MS - SystemClock.uptimeMillis();
        if (wait <= 0) {
            framePending = true;
            frameHandler.post(this::pushFrame);
        } else {
            framePending = true;
            frameHandler.postDelayed(this::pushFrame, wait);
        }
    }

    private void pushFrame() {
        framePending = false;
        if (released.get()) return;
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            lastFrameAt = SystemClock.uptimeMillis();
            Image.Plane plane = image.getPlanes()[0];
            int strideWidth = plane.getRowStride() / plane.getPixelStride();
            ByteBuffer buffer = plane.getBuffer();
            buffer.rewind();
            Bitmap raw = Bitmap.createBitmap(strideWidth, HEIGHT, Bitmap.Config.ARGB_8888);
            raw.copyPixelsFromBuffer(buffer);
            Bitmap src = raw;
            if (strideWidth != WIDTH) {
                src = Bitmap.createBitmap(raw, 0, 0, WIDTH, HEIGHT);
                raw.recycle();
            }
            // 虚拟屏顶部是系统通知横幅/状态栏区域，只推送应用画面：裁掉顶部约 11%
            int cropTop = Math.round(WIDTH * 0.11f);
            if (cropTop >= HEIGHT / 3) cropTop = 0;
            int viewH = Math.max(1, HEIGHT - cropTop);
            if (cropTop > 0) {
                Bitmap cropped = Bitmap.createBitmap(src, 0, cropTop, WIDTH, viewH);
                src.recycle();
                src = cropped;
            }
            int sw = PREVIEW_SHORT;
            int sh = Math.max(1, (int) ((long) viewH * PREVIEW_SHORT / WIDTH));
            Bitmap scaled = Bitmap.createScaledBitmap(src, sw, sh, true);
            if (src != raw) src.recycle();
            else raw.recycle();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, bos);
            scaled.recycle();
            sendFrame(bos.toByteArray());
        } catch (Throwable t) {
            Log.w(TAG, "frame failed: " + t);
        } finally {
            if (image != null) image.close();
        }
    }

    private void commandLoop() {
        while (!released.get()) {
            JSONObject cmd = readJson();
            if (cmd == null) break;
            try {
                handle(cmd);
            } catch (Throwable t) {
                Log.w(TAG, "command failed: " + t);
                sendEvent("error", cmd.optString("cmd"), t.getMessage());
            }
        }
        /*
         * 这里**绝对不能**再把宿主 App 拉起来。
         *
         * 以前 socket 一断就执行 `am start -n <包名>/MainActivity`，把 App 强行
         * 拽回前台。结果：用户切到后台 → 系统回收/挂起 → 助手发现连接断了 →
         * 立刻重启 App → 看起来就是「在后台莫名其妙自己重启」，而且反复打断
         * 其他 App。包名还是硬编码的旧值，换包名后会去拉起另一个 App。
         *
         * 断线只是断线：助手安静退出，下次真正需要虚拟屏时由 App 重新拉起。
         */
        closeAll();
    }

    private void handle(JSONObject cmd) throws Exception {
        String name = cmd.optString("cmd");
        if ("open".equals(name)) {
            String pkg = cmd.optString("pkg");
            int requestedUser = cmd.optInt("user", -1);
            int launchedUser = startApp(pkg, requestedUser);
            sendEvent(launchedUser >= 0 ? "ok" : "fail", name,
                    pkg + (launchedUser >= 0 ? "@u" + launchedUser : ""));
        } else if ("tap".equals(name)) {
            int x = cmd.optInt("x");
            int y = cmd.optInt("y");
            boolean ok = tap(x, y);
            sendEvent(ok ? "ok" : "fail", name, ok ? (x + "," + y) : "inject rejected at " + x + "," + y);
        } else if ("longPress".equals(name)) {
            int x = cmd.optInt("x");
            int y = cmd.optInt("y");
            int ms = cmd.optInt("ms", 700);
            boolean ok = longPress(x, y, ms);
            sendEvent(ok ? "ok" : "fail", name, null);
        } else if ("swipe".equals(name)) {
            boolean ok = swipe(cmd.optInt("x1"), cmd.optInt("y1"), cmd.optInt("x2"), cmd.optInt("y2"),
                    cmd.optInt("ms", 300));
            sendEvent(ok ? "ok" : "fail", name, null);
        } else if ("key".equals(name)) {
            boolean ok = key(cmd.optInt("code", 4));
            sendEvent(ok ? "ok" : "fail", name, null);
        } else if ("text".equals(name)) {
            boolean ok = inputText(cmd.optString("text", ""));
            sendEvent(ok ? "ok" : "fail", name, null);
        } else if ("back".equals(name)) {
            key(KeyEvent.KEYCODE_BACK);
            sendEvent("ok", name, null);
        } else if ("home".equals(name)) {
            key(KeyEvent.KEYCODE_HOME);
            sendEvent("ok", name, null);
        } else if ("recents".equals(name)) {
            key(KeyEvent.KEYCODE_APP_SWITCH);
            sendEvent("ok", name, null);
        } else if ("status".equals(name)) {
            JSONObject o = new JSONObject();
            o.put("ev", "status");
            o.put("display", displayId);
            o.put("width", WIDTH);
            o.put("height", HEIGHT);
            sendJson(o);
        } else if ("release".equals(name)) {
            sendEvent("ok", name, null);
            closeAll();
            System.exit(0);
        } else {
            sendEvent("unknown", name, null);
        }
    }

    private int startApp(String pkg, int requestedUser) {
        try {
            // resolve-activity + cmd activity start-activity works for dual-app /
            // secondary users (u999) and keeps the task on the virtual display.
            int userId = requestedUser >= 0 ? requestedUser : findPackageUser(pkg);
            if (userId < 0) {
                Log.w(TAG, "package not installed for any user: " + pkg);
                return -1;
            }
            String component = resolveComponent(pkg, userId);
            if (component == null) {
                Log.w(TAG, "no launch activity for " + pkg + " user=" + userId);
                return -1;
            }
            // 单实例 App（QQ 等）若已经在实体屏运行，start-activity 只会把 intent
            // 送到现有实例，仍留在 display 0。先停掉该用户下的进程，再在虚拟屏建新任务。
            execCapture("am force-stop --user " + userId + " " + pkg);
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            String out = execCapture("cmd activity start-activity --user " + userId
                    + " --display " + displayId
                    + " -f 0x10008000 -n " + component);
            Log.i(TAG, "start-activity user=" + userId + " display=" + displayId
                    + " component=" + component + " -> " + out.trim());
            String lower = out.toLowerCase();
            if (lower.contains("error") || lower.contains("exception")
                    || lower.contains("does not exist") || lower.contains("unable")
                    || lower.contains("not started") || lower.contains("warning")) {
                Log.w(TAG, "cmd activity start-activity failed: " + out);
                return -1;
            }
            return userId;
        } catch (Throwable t) {
            Log.w(TAG, "startApp failed", t);
            return -1;
        }
    }

    private int findPackageUser(String pkg) {
        try {
            String usersOut = execCapture("pm list users");
            java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("UserInfo\\{(\\d+):")
                    .matcher(usersOut);
            while (matcher.find()) {
                ids.add(Integer.parseInt(matcher.group(1)));
            }
            if (ids.isEmpty()) ids.add(0);
            // 主程序优先：按 userId 升序，先 0，再 10/11/999 等分身用户。
            for (Integer id : ids) {
                String listing = execCapture("pm list packages --user " + id + " " + pkg);
                if (listing != null && listing.contains("package:" + pkg)) {
                    return id;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "findPackageUser failed: " + t);
        }
        return -1;
    }

    private String resolveComponent(String pkg, int userId) {
        try {
            String out = execCapture("cmd package resolve-activity --brief --user "
                    + userId + " " + pkg);
            if (out == null) return null;
            for (String line : out.split("\\R")) {
                String value = line.trim();
                int slash = value.indexOf('/');
                if (slash > 0 && !value.contains(" ")) {
                    return value;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "resolveComponent failed: " + t);
        }
        return null;
    }

    /**
     * 点击：先反射 injectInputEvent；注入被系统拒绝（返回 false）时退回
     * `input -d <display> tap`，保证「点了真的点到了」而不是静默失败。
     */
    private boolean tap(int x, int y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0);
        boolean okDown;
        boolean okUp;
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            okDown = inject(down, displayId, 0);
            okUp = inject(up, displayId, 0);
        } finally {
            down.recycle();
            up.recycle();
        }
        if (okDown && okUp) return true;
        Log.w(TAG, "reflect tap rejected at " + x + "," + y + ", fallback to input");
        return exec("input -d " + displayId + " tap " + x + " " + y) == 0;
    }

    private boolean longPress(int x, int y, int ms) {
        long now = SystemClock.uptimeMillis();
        int hold = Math.max(400, ms);
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + hold, MotionEvent.ACTION_UP, x, y, 0);
        boolean okDown;
        boolean okUp;
        try {
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            okDown = inject(down, displayId, 0);
            SystemClock.sleep(hold);
            okUp = inject(up, displayId, 0);
        } finally {
            down.recycle();
            up.recycle();
        }
        if (okDown && okUp) return true;
        return exec("input -d " + displayId + " swipe " + x + " " + y + " " + x + " " + y
                + " " + hold) == 0;
    }

    private boolean swipe(int x1, int y1, int x2, int y2, int ms) {
        long now = SystemClock.uptimeMillis();
        int steps = 8;
        int accepted = 0;
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x1, y1, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        if (inject(down, displayId, 0)) accepted++;
        down.recycle();
        try {
            for (int i = 1; i <= steps; i++) {
                float f = (float) i / steps;
                float x = x1 + (x2 - x1) * f;
                float y = y1 + (y2 - y1) * f;
                MotionEvent move = MotionEvent.obtain(now, now + (long) (ms * f), MotionEvent.ACTION_MOVE, x, y, 0);
                move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                if (inject(move, displayId, 0)) accepted++;
                move.recycle();
                SystemClock.sleep(Math.max(4, ms / steps));
            }
            MotionEvent up = MotionEvent.obtain(now, now + ms, MotionEvent.ACTION_UP, x2, y2, 0);
            up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            if (inject(up, displayId, 0)) accepted++;
            up.recycle();
        } catch (Throwable t) {
            Log.w(TAG, "swipe failed: " + t);
            accepted = 0;
        }
        // 只要按下、移动、抬起都被系统接受，就算成功；全被拒才退回 shell input
        if (accepted >= steps + 1) return true;
        Log.w(TAG, "reflect swipe partially rejected (" + accepted + "), fallback to input");
        return exec("input -d " + displayId + " swipe " + x1 + " " + y1 + " " + x2 + " " + y2
                + " " + Math.max(50, ms)) == 0;
    }

    private boolean key(int code) {
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0, -1, 0, 0,
                InputDevice.SOURCE_KEYBOARD);
        KeyEvent up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP);
        boolean okDown = inject(down, displayId, 1);
        boolean okUp = inject(up, displayId, 1);
        if (okDown && okUp) return true;
        return exec("input -d " + displayId + " keyevent " + code) == 0;
    }

    private boolean inputText(String text) {
        if (text == null || text.isEmpty()) return false;
        // ASCII 直接 input text；中文/表情由 App 先写剪贴板，这里只发粘贴键。
        if (text.matches("[\\x00-\\x7F]*")) {
            String escaped = text.replace(" ", "%s").replace("'", "\\'");
            return exec("input -d " + displayId + " text " + escaped) == 0;
        }
        return exec("input -d " + displayId + " keyevent 279") == 0;
    }

    private boolean inject(InputEvent event, int displayId, int mode) {
        if (displayId <= 0) return false;
        try {
            event.getClass().getMethod("setDisplayId", int.class).invoke(event, displayId);
            Object manager = inputManager();
            return (Boolean) manager.getClass()
                    .getMethod("injectInputEvent", InputEvent.class, int.class)
                    .invoke(manager, event, mode);
        } catch (Throwable t) {
            Log.w(TAG, "inject failed: " + t);
            return false;
        }
    }

    private Object inputManager() throws Exception {
        try {
            return Class.forName("android.hardware.input.InputManagerGlobal")
                    .getMethod("getInstance").invoke(null);
        } catch (Throwable ignored) {
        }
        return Class.forName("android.hardware.input.InputManager")
                .getMethod("getInstance").invoke(null);
    }

    private void setWindowingMode(int id) {
        try {
            Object wm = Class.forName("android.view.WindowManagerGlobal")
                    .getMethod("getWindowManagerService").invoke(null);
            wm.getClass().getMethod("setWindowingMode", int.class, int.class).invoke(wm, id, 1);
        } catch (Throwable ignored) {
        }
    }

    private String execCapture(String command) {
        try {
            Process p = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = p.getInputStream().read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            p.waitFor();
            return bos.toString("UTF-8");
        } catch (Throwable t) {
            return "Exception: " + t;
        }
    }

    private int exec(String command) {
        try {
            Process p = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
            byte[] buf = new byte[4096];
            while (p.getInputStream().read(buf) != -1) {
            }
            return p.waitFor();
        } catch (Throwable t) {
            return -1;
        }
    }

    private void sendFrame(byte[] jpeg) {
        synchronized (writeLock) {
            try {
                out.writeByte(TYPE_FRAME);
                out.writeInt(jpeg.length);
                out.write(jpeg);
                out.flush();
            } catch (Throwable t) {
                closeAll();
            }
        }
    }

    private void sendJson(JSONObject o) {
        synchronized (writeLock) {
            try {
                byte[] data = o.toString().getBytes("UTF-8");
                out.writeByte(TYPE_JSON);
                out.writeInt(data.length);
                out.write(data);
                out.flush();
            } catch (Throwable t) {
                closeAll();
            }
        }
    }

    private void sendEvent(String status, String cmd, String detail) {
        try {
            JSONObject o = new JSONObject();
            o.put("ev", "result");
            o.put("status", status);
            o.put("cmd", cmd);
            if (detail != null) o.put("detail", detail);
            sendJson(o);
        } catch (Throwable ignored) {
        }
    }

    private JSONObject readJson() {
        try {
            byte[] data = readPacket();
            if (data == null) return null;
            return new JSONObject(new String(data, "UTF-8"));
        } catch (Throwable t) {
            return null;
        }
    }

    private byte[] readPacket() {
        try {
            byte type = in.readByte();
            if (type != TYPE_JSON) return null;
            int len = in.readInt();
            if (len <= 0 || len > 1024 * 1024) return null;
            byte[] data = new byte[len];
            in.readFully(data);
            return data;
        } catch (Throwable t) {
            return null;
        }
    }

    private void closeAll() {
        if (!released.compareAndSet(false, true)) return;
        try {
            if (display != null) display.release();
        } catch (Throwable ignored) {
        }
        try {
            if (reader != null) reader.close();
        } catch (Throwable ignored) {
        }
        try {
            if (socket != null) socket.close();
        } catch (Throwable ignored) {
        }
        try {
            if (frameThread != null) frameThread.quitSafely();
        } catch (Throwable ignored) {
        }
    }

    private static final int FLAG_PUBLIC = 1;
    private static final int FLAG_OWN_CONTENT_ONLY = 1 << 3;
    private static final int FLAG_SUPPORTS_TOUCH = 1 << 6;
    private static final int FLAG_ROTATES_WITH_CONTENT = 1 << 7;
    private static final int FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    private static final int FLAG_TRUSTED = 1 << 10;
    private static final int FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int FLAG_ALWAYS_UNLOCKED = 1 << 12;
    private static final int FLAG_TOUCH_FEEDBACK_DISABLED = 1 << 13;
    private static final int FLAG_OWN_FOCUS = 1 << 14;
    private static final int FLAG_STEAL_TOP_FOCUS_DISABLED = 1 << 16;

    private static int displayFlags(int sdk, boolean trusted) {
        int flags = FLAG_PUBLIC | FLAG_OWN_CONTENT_ONLY | FLAG_SUPPORTS_TOUCH
                | FLAG_ROTATES_WITH_CONTENT | FLAG_DESTROY_CONTENT_ON_REMOVAL;
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            flags |= FLAG_TOUCH_FEEDBACK_DISABLED;
            if (trusted) {
                flags |= FLAG_TRUSTED | FLAG_OWN_DISPLAY_GROUP | FLAG_ALWAYS_UNLOCKED;
            }
        }
        if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && trusted) {
            flags |= FLAG_OWN_FOCUS | FLAG_STEAL_TOP_FOCUS_DISABLED;
        }
        return flags;
    }
}