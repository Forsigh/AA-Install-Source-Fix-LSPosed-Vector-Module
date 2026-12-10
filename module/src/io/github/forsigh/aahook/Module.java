package io.github.forsigh.aahook;

import android.content.pm.PackageManager;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Makes Android Auto stop asking who installed an app.
 *
 * Android Auto accepts a sideloaded app only when the install session was created by a package
 * named com.google.android.packageinstaller: on Android 11+ it reads
 * PackageManager#getInstallSourceInfo(pkg).getInitiatingPackageName() and compares that string.
 * Xiaomi ROMs do not ship that package (they ship com.android.packageinstaller and
 * com.miui.packageinstaller), so every sideload is refused, whatever installer was used. Samsung
 * ships it, which is why the same APK installs fine there.
 *
 * Instead of planting a fake Google installer on the phone, this module rewrites the answer inside
 * Android Auto's own process: the initiating package always reads as Google's installer and the
 * installing package as the Play Store. Nothing outside com.google.android.projection.gearhead is
 * touched, no system package is renamed, and the stock installer is left alone.
 *
 * Scope is META-INF/xposed/scope.list = com.google.android.projection.gearhead.
 */
public class Module extends XposedModule {

    private static final String TAG = "aahook";
    private static final String VERSION = "v1.0.0";
    private static final String TARGET = "com.google.android.projection.gearhead";
    private static final String GOOGLE_INSTALLER = "com.google.android.packageinstaller";
    private static final String PLAY_STORE = "com.android.vending";
    /** Values Android Auto already accepts; anything else is a sideload it would refuse. */
    private static final String[] ACCEPTED = {GOOGLE_INSTALLER, PLAY_STORE};
    private static final String INSTALL_SOURCE_INFO = "android.content.pm.InstallSourceInfo";
    private static final String APP_PM = "android.app.ApplicationPackageManager";

    private volatile boolean installed = false;
    private volatile boolean disabled = false;
    private volatile int spoofed = 0;
    private volatile int calls = 0;
    private volatile int sourceSeen = 0;
    private volatile boolean selfTested = false;
    private volatile int queries = 0;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        log(Log.INFO, TAG, VERSION + " onModuleLoaded api=" + getApiVersion()
                + " process=" + param.getProcessName());
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        log(Log.INFO, TAG, "onPackageLoaded pkg=" + param.getPackageName());
        if (!TARGET.equals(param.getPackageName())) {
            return;
        }
        install(param.getDefaultClassLoader());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!TARGET.equals(param.getPackageName()) || selfTested) {
            return;
        }
        selfTested = true;
        selfTest();
    }

    private synchronized void install(ClassLoader cl) {
        if (installed || disabled) {
            return;
        }
        if (cl == null) {
            cl = Module.class.getClassLoader();
        }
        int hooks = 0;
        StringBuilder names = new StringBuilder();
        try {
            Class<?> info = Class.forName(INSTALL_SOURCE_INFO, false, cl);
            for (Method method : info.getDeclaredMethods()) {
                if (method.getParameterCount() != 0) {
                    continue;
                }
                String name = method.getName();
                if ("getInitiatingPackageName".equals(name) && method.getReturnType() == String.class) {
                    if (hookString(method, GOOGLE_INSTALLER, ACCEPTED)) {
                        hooks++;
                        names.append("initiating ");
                    }
                } else if ("getInstallingPackageName".equals(name) && method.getReturnType() == String.class) {
                    if (hookString(method, PLAY_STORE, new String[]{PLAY_STORE})) {
                        hooks++;
                        names.append("installing ");
                    }
                } else if ("getPackageSource".equals(name) && method.getReturnType() == int.class) {
                    if (hookPackageSource(method)) {
                        names.append("sourceDiag ");
                    }
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "InstallSourceInfo not hookable, module inert", t);
        }
        try {
            Class<?> apm = Class.forName(APP_PM, false, cl);
            for (Method method : apm.getDeclaredMethods()) {
                String name = method.getName();
                if ("getInstallSourceInfo".equals(name) && method.getParameterCount() == 1) {
                    if (hookQuery(method)) {
                        hooks++;
                        names.append("query ");
                    }
                } else if ("getInstallerPackageName".equals(name) && method.getParameterCount() == 1
                        && method.getReturnType() == String.class) {
                    if (hookStringSingleArg(method)) {
                        hooks++;
                        names.append("installerName ");
                    }
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "ApplicationPackageManager not hookable", t);
        }
        installed = hooks > 0;
        if (!installed) {
            disabled = true;
        }
        log(Log.INFO, TAG, VERSION + " hooks=" + hooks + " api=" + getApiVersion() + " [" + names + "]");
    }

    /**
     * Spoof a no-argument getter, but only when the real value is not already one Android Auto
     * accepts. A genuinely Play-installed app keeps its truthful record; only sideloads are
     * rewritten. The real value is read first so the log can show what was changed.
     */
    private boolean hookString(Method method, String value, String[] passthrough) {
        try {
            XposedInterface.HookBuilder builder = hook(method);
            builder.setId("aahook_" + method.getName());
            protective(builder);
            builder.intercept(chain -> {
                if (disabled) {
                    return chain.proceed();
                }
                Object real;
                try {
                    real = chain.proceed();
                } catch (Throwable t) {
                    return value;
                }
                if (calls < 12) {
                    calls++;
                    log(Log.INFO, TAG, method.getName() + " real=" + real
                            + (real instanceof String && in(passthrough, (String) real) ? " (kept)" : " -> " + value));
                }
                if (real instanceof String && in(passthrough, (String) real)) {
                    return real;
                }
                return value;
            });
            return true;
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook " + method.getName() + " failed", t);
            return false;
        }
    }

    /** Diagnostic only: the STORE constant is hidden from the SDK, so record what AA really sees. */
    private boolean hookPackageSource(Method method) {
        try {
            XposedInterface.HookBuilder builder = hook(method);
            builder.setId("aahook_packageSource");
            protective(builder);
            builder.intercept(chain -> {
                Object real = chain.proceed();
                if (sourceSeen < 6) {
                    sourceSeen++;
                    log(Log.INFO, TAG, "getPackageSource real=" + real);
                }
                return real;
            });
            return true;
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook getPackageSource failed", t);
            return false;
        }
    }

    /**
     * Proves the hook works from inside AA without waiting for a car session: it waits for the
     * process to finish starting, then asks the framework about a known sideload and logs what
     * this process now sees.
     */
    private void selfTest() {
        Thread worker = new Thread(() -> {
            Object app = null;
            for (int i = 0; i < 120 && app == null; i++) {
                try {
                    Class<?> at = Class.forName("android.app.ActivityThread");
                    Object thread = at.getMethod("currentActivityThread").invoke(null);
                    app = at.getMethod("getApplication").invoke(thread);
                } catch (Throwable ignored) {
                    // not up yet
                }
                if (app == null) {
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            if (app == null) {
                log(Log.WARN, TAG, "self-test gave up: no application");
                return;
            }
            try {
                Object pm = app.getClass().getMethod("getPackageManager").invoke(app);
                java.lang.reflect.Method get = pm.getClass().getMethod("getInstallSourceInfo", String.class);
                for (String pkg : new String[]{"com.mixplorer", "com.forsigh.aahook", "com.google.android.projection.gearhead"}) {
                    try {
                        Object info = get.invoke(pm, pkg);
                        Object initiator = info.getClass().getMethod("getInitiatingPackageName").invoke(info);
                        Object installer = info.getClass().getMethod("getInstallingPackageName").invoke(info);
                        log(Log.INFO, TAG, "self-test " + pkg + " initiating=" + initiator + " installing=" + installer);
                    } catch (Throwable t) {
                        log(Log.WARN, TAG, "self-test " + pkg + " failed: " + t);
                    }
                }
            } catch (Throwable t) {
                log(Log.WARN, TAG, "self-test could not run: " + t);
            }
        }, "aahook-selftest");
        worker.setDaemon(true);
        worker.start();
    }

    /** getInstallerPackageName(String): the deprecated API AA may still use. */
    private boolean hookStringSingleArg(Method method) {
        try {
            XposedInterface.HookBuilder builder = hook(method);
            builder.setId("aahook_installerName");
            protective(builder);
            builder.intercept(chain -> {
                if (disabled) {
                    return chain.proceed();
                }
                if (calls < 12) {
                    calls++;
                    log(Log.INFO, TAG, "getInstallerPackageName(" + arg0(chain) + ") -> " + PLAY_STORE);
                }
                return PLAY_STORE;
            });
            return true;
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook getInstallerPackageName failed", t);
            return false;
        }
    }

    /** Diagnostics only: record which packages Android Auto asks about, then call through. */
    private boolean hookQuery(Method method) {
        try {
            XposedInterface.HookBuilder builder = hook(method);
            builder.setId("aahook_query");
            protective(builder);
            builder.intercept(chain -> {
                if (queries < 60) {
                    queries++;
                    log(Log.INFO, TAG, "AA queried install source of " + arg0(chain));
                }
                return chain.proceed();
            });
            return true;
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook getInstallSourceInfo failed", t);
            return false;
        }
    }

    private static boolean in(String[] values, String candidate) {
        for (String value : values) {
            if (value.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static Object arg0(XposedInterface.Chain chain) {
        try {
            Object[] args = chain.getArgs().toArray();
            return args.length > 0 ? args[0] : null;
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void protective(XposedInterface.HookBuilder builder) {
        try {
            builder.setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE);
        } catch (Throwable ignored) {
            // Runtime without exception modes; the intercept bodies are already defensive.
        }
    }
}
