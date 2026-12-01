package ti.ming;

import android.content.Context;
import android.os.Looper;
import android.util.Log;

import java.io.InputStream;

/**
 * shell 身份助手进程入口。
 *
 * 启动方式（App 自己经已配对的无线调试执行）：
 *   echo '<token>' | CLASSPATH=<base.apk> app_process /system/bin \
 *       --nice-name=ti.ming:helper ti.ming.PhoneHelperMain <port> <appUid>
 */
public final class PhoneHelperMain {

    public static void main(String[] args) {
        try {
            if (args.length < 2) {
                Log.e("CxyraHelper", "usage: PhoneHelperMain <port> <appUid>");
                System.exit(2);
            }
            int port = Integer.parseInt(args[0]);
            int appUid = Integer.parseInt(args[1]);
            String token = readLine(System.in);
            if (token == null || token.isEmpty()) {
                Log.e("CxyraHelper", "missing token");
                System.exit(2);
            }
            Looper.prepareMainLooper();
            Context ctx = HelperContext.create();
            if (ctx == null) {
                Log.e("CxyraHelper", "cannot create shell context");
                System.exit(3);
            }
            new PhoneHelperServer(ctx, port, token, appUid).start();
            Looper.loop();
        } catch (Throwable t) {
            Log.e("CxyraHelper", "fatal", t);
            System.exit(1);
        }
    }

    private static String readLine(InputStream in) {
        try {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = in.read()) != -1) {
                if (c == '\n' || c == '\r') break;
                sb.append((char) c);
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return null;
        }
    }
}