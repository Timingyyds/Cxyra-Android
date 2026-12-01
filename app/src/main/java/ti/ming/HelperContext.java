package ti.ming;

import android.app.Application;
import android.app.Instrumentation;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/** 以 com.android.shell 身份暴露给系统服务的 Context，让 createVirtualDisplay 通过 uid 校验。 */
public final class HelperContext extends ContextWrapper {

    private static final String SHELL_PACKAGE = "com.android.shell";
    private static final int SHELL_UID = 2000;

    private HelperContext(Context base) {
        super(base);
    }

    @Override
    public String getPackageName() {
        return SHELL_PACKAGE;
    }

    @Override
    public String getOpPackageName() {
        return SHELL_PACKAGE;
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    @Override
    public Object getSystemService(String name) {
        if (Context.DISPLAY_SERVICE.equals(name)) {
            try {
                Constructor<android.hardware.display.DisplayManager> c =
                        android.hardware.display.DisplayManager.class.getDeclaredConstructor(Context.class);
                c.setAccessible(true);
                return c.newInstance(this);
            } catch (Throwable ignored) {
            }
        }
        return super.getSystemService(name);
    }

    @Override
    public AttributionSource getAttributionSource() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return new AttributionSource.Builder(SHELL_UID).setPackageName(SHELL_PACKAGE).build();
            } catch (Throwable ignored) {
            }
        }
        return super.getAttributionSource();
    }

    public static Context create() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = null;
            try {
                thread = at.getMethod("currentActivityThread").invoke(null);
            } catch (Throwable ignored) {
            }
            if (thread == null) thread = newActivityThread(at);
            Context system = (Context) at.getDeclaredMethod("getSystemContext").invoke(thread);
            HelperContext ctx = new HelperContext(system);
            try {
                Field f = at.getDeclaredField("mInitialApplication");
                f.setAccessible(true);
                if (f.get(thread) == null) {
                    Application app = Instrumentation.newApplication(Application.class, ctx);
                    f.set(thread, app);
                }
            } catch (Throwable ignored) {
            }
            return ctx;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object newActivityThread(Class<?> at) throws Exception {
        Constructor<?> c = at.getDeclaredConstructor();
        c.setAccessible(true);
        Object thread = c.newInstance();
        Field sc = at.getDeclaredField("sCurrentActivityThread");
        sc.setAccessible(true);
        sc.set(null, thread);
        Field st = at.getDeclaredField("mSystemThread");
        st.setAccessible(true);
        st.setBoolean(thread, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                Class<?> cc = Class.forName("android.app.ConfigurationController");
                Class<?> internal = Class.forName("android.app.ActivityThreadInternal");
                Constructor<?> ctor = cc.getDeclaredConstructor(internal);
                ctor.setAccessible(true);
                Object controller = ctor.newInstance(thread);
                Field f = at.getDeclaredField("mConfigurationController");
                f.setAccessible(true);
                f.set(thread, controller);
            } catch (Throwable ignored) {
            }
        }
        try {
            Class<?> abd = Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> ctor = abd.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object data = ctor.newInstance();
            ApplicationInfo info = new ApplicationInfo();
            info.packageName = SHELL_PACKAGE;
            Field f = abd.getDeclaredField("appInfo");
            f.setAccessible(true);
            f.set(data, info);
            Field bf = at.getDeclaredField("mBoundApplication");
            bf.setAccessible(true);
            bf.set(thread, data);
        } catch (Throwable ignored) {
        }
        return thread;
    }
}