package io.github.os2tapshare.tapshare;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Keeps FileManager's TapShare send callback alive while its native share panel is
 * opening. FileManager unregisters the callback from TapShareManager when its
 * activity is stopped by the chooser; without this guard MiShare drops send state
 * and treats the later NFC touch as an incoming transfer, while our sender marker
 * still selects the reader-as-sender flow.
 *
 * The callback is restored (unregistered normally) once the TapShare send window
 * stored in tapshare_sender_until has expired.
 */
final class FileManagerTapShareKeepAlive {

    private static final String TAG = "TapShareOS2";
    private static final String SETTING_SENDER_UNTIL = "tapshare_sender_until";
    private static final long MAX_CLEANUP_DELAY_MS = 10L * 60L * 1000L;

    private static final Object LOCK = new Object();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final ThreadLocal<Boolean> BYPASS = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return Boolean.FALSE;
        }
    };

    private static final String[] TAP_SHARE_DATA_CLASSES = {
            "com.android.fileexplorer.fragment.BaseFragment",
            "com.android.fileexplorer.fragment.RecentFragment",
            "com.android.fileexplorer.fragment.RecentSecondaryFragment",
            "com.android.fileexplorer.fragment.SearchResultFragment",
            "com.android.fileexplorer.fragment.category.AbsCategoryFragment",
            "com.android.fileexplorer.fragment.category.AppCategoryFragment"
    };

    private static volatile ClassLoader fileManagerClassLoader;
    private static volatile Context appContext;
    private static volatile Object cachedTapShareData;

    private static Object pendingManager;
    private static Object pendingActivity;
    private static Object pendingCallback;
    private static Context pendingContext;
    private static Runnable pendingCleanup;

    private FileManagerTapShareKeepAlive() {
    }

    static void install(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> managerClass = XposedHelpers.findClass(
                    "com.miui.mishare.tapshare.TapShareManager", lpparam.classLoader);
            int hooked = XposedBridge.hookAllMethods(managerClass, "unregisterSendCallback",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (Boolean.TRUE.equals(BYPASS.get())) {
                                    return;
                                }
                                if (param.args == null || param.args.length < 2
                                        || !(param.args[0] instanceof Activity)) {
                                    return;
                                }
                                Activity activity = (Activity) param.args[0];
                                Context context = activity.getApplicationContext();
                                if (context == null) {
                                    context = activity;
                                }
                                long until = readSenderUntil(context);
                                if (until <= System.currentTimeMillis()) {
                                    return;
                                }
                                param.setResult(0);
                                appContext = context;
                                synchronized (LOCK) {
                                    pendingManager = param.thisObject;
                                    pendingActivity = param.args[0];
                                    pendingCallback = param.args[1];
                                    pendingContext = context;
                                    scheduleCleanupLocked(until);
                                }
                                Log.i(TAG, "file manager TapShare unregister deferred while send wait active");
                            } catch (Throwable t) {
                                Log.w(TAG, "file manager TapShare unregister hook failed", t);
                            }
                        }
                    }).size();
            if (hooked <= 0) {
                throw new IllegalStateException("no unregisterSendCallback method hooked");
            }
            XposedBridge.log(TAG + ": hooked file manager TapShareManager.unregisterSendCallback");

            try {
                XposedBridge.hookAllMethods(managerClass, "registerSendCallback",
                        new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                try {
                                    if (param.args == null) {
                                        return;
                                    }
                                    for (Object arg : param.args) {
                                        if (arg instanceof Activity) {
                                            Activity activity = (Activity) arg;
                                            Context context = activity.getApplicationContext();
                                            if (context == null) {
                                                context = activity;
                                            }
                                            appContext = context;
                                            armSenderWait(context);
                                            break;
                                        }
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        });
                XposedBridge.log(TAG + ": hooked file manager TapShareManager.registerSendCallback");
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": failed to hook file manager TapShareManager.registerSendCallback: " + t);
            }

            fileManagerClassLoader = lpparam.classLoader;
            installTapShareDataHooks(lpparam);
            installShareIntentHooks(lpparam);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook file manager TapShareManager: " + t);
        }
    }

    private static void installTapShareDataHooks(XC_LoadPackage.LoadPackageParam lpparam) {
        final XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (isUsableTapShareData(param.getResult())) {
                        return;
                    }
                    Object fallback = cachedTapShareData;
                    if (!isUsableTapShareData(fallback)) {
                        return;
                    }
                    Context context = currentContext();
                    if (context == null) {
                        try {
                            Object value = XposedHelpers.callMethod(param.thisObject, "getContext");
                            if (value instanceof Context) {
                                context = (Context) value;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (context == null || !isSenderActive(context)) {
                        return;
                    }
                    param.setResult(fallback);
                    Log.i(TAG, "file manager TapShare getTapShareData fallback used");
                } catch (Throwable t) {
                    Log.w(TAG, "file manager TapShare getTapShareData hook failed", t);
                }
            }
        };
        int hookedClasses = 0;
        for (String className : TAP_SHARE_DATA_CLASSES) {
            try {
                Class<?> clazz = XposedHelpers.findClass(className, lpparam.classLoader);
                int count = XposedBridge.hookAllMethods(clazz, "getTapShareData", hook).size();
                if (count > 0) {
                    hookedClasses++;
                }
            } catch (Throwable t) {
                Log.w(TAG, "file manager TapShare getTapShareData hook skipped: " + className, t);
            }
        }
        XposedBridge.log(TAG + ": hooked getTapShareData fallback on "
                + hookedClasses + " file manager classes");
    }

    private static void installShareIntentHooks(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedBridge.hookAllMethods(Intent.class, "createChooser", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0
                                && param.args[0] instanceof Intent) {
                            captureFromIntent((Intent) param.args[0], "createChooser");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "file manager TapShare chooser capture failed", t);
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked Intent.createChooser in file manager");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook Intent.createChooser: " + t);
        }
        try {
            Class<?> builderClass = XposedHelpers.findClass(
                    "com.android.fileexplorer.controller.IntentBuilder", lpparam.classLoader);
            XposedBridge.hookAllMethods(builderClass, "buildSendFile", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object result = param.getResult();
                        if (result instanceof Intent) {
                            captureFromIntent((Intent) result, "buildSendFile");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "file manager TapShare buildSendFile capture failed", t);
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked IntentBuilder.buildSendFile in file manager");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook IntentBuilder.buildSendFile: " + t);
        }
    }

    private static void captureFromIntent(Intent intent, String source) {
        try {
            Context context = currentContext();
            if (context == null || !isSenderActive(context)) {
                return;
            }
            ArrayList<Uri> uris = extractUris(intent);
            if (uris.isEmpty()) {
                return;
            }
            ClassLoader classLoader = fileManagerClassLoader;
            if (classLoader == null) {
                return;
            }
            Class<?> beanClass = XposedHelpers.findClass(
                    "com.android.fileexplorer.model.TapShareDataBean", classLoader);
            Object bean = XposedHelpers.newInstance(beanClass);
            XposedHelpers.setObjectField(bean, "uris", uris);
            cachedTapShareData = bean;
            Log.i(TAG, "file manager TapShare cached " + uris.size()
                    + " URIs from " + source);
        } catch (Throwable t) {
            Log.w(TAG, "file manager TapShare cache capture failed", t);
        }
    }

    private static ArrayList<Uri> extractUris(Intent intent) {
        ArrayList<Uri> uris = new ArrayList<>();
        if (intent == null) {
            return uris;
        }
        try {
            ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    addUri(uris, clip.getItemAt(i).getUri());
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            addUri(uris, intent.getData());
        } catch (Throwable ignored) {
        }
        try {
            Object extra = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri) {
                addUri(uris, (Uri) extra);
            } else if (extra instanceof List) {
                for (Object item : (List<?>) extra) {
                    if (item instanceof Uri) {
                        addUri(uris, (Uri) item);
                    }
                }
            } else if (extra instanceof Parcelable[]) {
                for (Parcelable item : (Parcelable[]) extra) {
                    if (item instanceof Uri) {
                        addUri(uris, (Uri) item);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return uris;
    }

    private static void addUri(ArrayList<Uri> uris, Uri uri) {
        if (uri != null && !uris.contains(uri)) {
            uris.add(uri);
        }
    }

    private static boolean isUsableTapShareData(Object bean) {
        if (bean == null) {
            return false;
        }
        try {
            Object uris = XposedHelpers.callMethod(bean, "getUris");
            return uris instanceof List && !((List<?>) uris).isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    private static Context currentContext() {
        Context context = appContext;
        if (context != null) {
            return context;
        }
        try {
            ClassLoader classLoader = fileManagerClassLoader;
            if (classLoader != null) {
                Class<?> applicationClass = XposedHelpers.findClass(
                        "com.android.fileexplorer.FileExplorerApplication", classLoader);
                Object value = XposedHelpers.callStaticMethod(applicationClass, "getAppContext");
                if (value instanceof Context) {
                    context = (Context) value;
                    appContext = context;
                }
            }
        } catch (Throwable ignored) {
        }
        return context;
    }

    private static boolean isSenderActive(Context context) {
        return readSenderUntil(context) > System.currentTimeMillis();
    }

    private static long readSenderUntil(Context context) {
        try {
            String value = Settings.System.getString(
                    context.getContentResolver(), SETTING_SENDER_UNTIL);
            if (value == null || value.isEmpty()) {
                return 0L;
            }
            return Long.parseLong(value);
        } catch (Throwable t) {
            return 0L;
        }
    }

    /**
     * FileManager registers the TapShare send callback before its service binding
     * completes. If the native share sheet is opened in that gap, the callback can
     * be unregistered before MiConnect writes tapshare_sender_until, so the first
     * touch is treated as a receive task. Pre-arm the send window here, while
     * FileManager has WRITE_SETTINGS, so the unregister hook keeps the callback.
     */
    private static void armSenderWait(Context context) {
        try {
            long desired = System.currentTimeMillis() + 60_000L;
            if (desired > readSenderUntil(context)) {
                boolean ok = Settings.System.putString(
                        context.getContentResolver(),
                        SETTING_SENDER_UNTIL,
                        Long.toString(desired));
                Log.i(TAG, "file manager TapShare pre-armed send wait ok=" + ok);
            }
        } catch (Throwable t) {
            Log.w(TAG, "file manager TapShare pre-arm failed", t);
        }
    }

    private static void scheduleCleanupLocked(long until) {
        if (pendingCleanup != null) {
            MAIN_HANDLER.removeCallbacks(pendingCleanup);
        }
        long delay = Math.max(0L, until - System.currentTimeMillis()) + 1000L;
        if (delay > MAX_CLEANUP_DELAY_MS) {
            delay = MAX_CLEANUP_DELAY_MS;
        }
        pendingCleanup = new Runnable() {
            @Override
            public void run() {
                cleanup();
            }
        };
        MAIN_HANDLER.postDelayed(pendingCleanup, delay);
    }

    private static void cleanup() {
        final Object manager;
        final Object activity;
        final Object fallbackCallback;
        synchronized (LOCK) {
            if (pendingManager == null) {
                pendingCleanup = null;
                return;
            }
            Context context = pendingContext;
            long until = context == null ? 0L : readSenderUntil(context);
            if (until > System.currentTimeMillis()) {
                scheduleCleanupLocked(until);
                return;
            }
            manager = pendingManager;
            activity = pendingActivity;
            fallbackCallback = pendingCallback;
            pendingManager = null;
            pendingActivity = null;
            pendingCallback = null;
            pendingContext = null;
            pendingCleanup = null;
        }
        if (manager == null || activity == null) {
            return;
        }
        Object callback = fallbackCallback;
        try {
            Object current = XposedHelpers.getObjectField(manager, "mTapShareSendCallback");
            if (current != null) {
                callback = current;
            }
        } catch (Throwable ignored) {
        }
        if (callback == null) {
            return;
        }
        try {
            BYPASS.set(Boolean.TRUE);
            XposedHelpers.callMethod(manager, "unregisterSendCallback", activity, callback);
            cachedTapShareData = null;
            Log.i(TAG, "file manager TapShare unregister restored after send wait");
        } catch (Throwable t) {
            Log.w(TAG, "file manager TapShare unregister restore failed", t);
        } finally {
            BYPASS.remove();
        }
    }
}
