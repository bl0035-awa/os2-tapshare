package io.github.os2tapshare.tapshare;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import java.net.URLEncoder;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed entry point.
 *
 * MiShare 4.13.8: i2.s0.Q()
 * MiShare 4.13.13: j2.w0.z() and j2.w0.R()
 * forced true to bypass the Android 16 / HyperOS 3 gates.
 *
 * 1.4:
 * - NfcHelper support checks -> true in MiConnect.
 * - NfcHelper.saveLocalUrl / startWaitTransmit are intercepted to log the arguments
 *   (deviceId/advdata) because K50's old com.xiaomi.nfc MiNfcAdapter client lacks
 *   these methods. With these forced, K50 generates its own oneHop URL and the
 *   OneHopTransformActivity can be started from a peer URL.
 *
 * 1.5:
 * - Hook com.android.nfc.NfcDispatcher.dispatchTag(Tag) so that the OS3 oneHop
 *   URL is intercepted before the OS2 "matched Web link - prompting user" path,
 *   and forwarded to MiConnect's NfcRcvService.
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String TAG = "TapShareOS2";
    private static final String MICONNECT_CLASS = "com.wrapper.nfc.NfcHelper";
    private static final String MISSHARE = "com.miui.mishare.connectivity";
    private static final String MICONNECT = "com.xiaomi.mi_connect_service";
    private static final String MILINK = "com.milink.service";
    private static final String FILE_MANAGER = "com.android.fileexplorer";
    private static final String NFC_PACKAGE = "com.android.nfc";
    private static final String OLD_CLASS = "i2.s0";
    private static final String OLD_Q = "Q";
    private static final String NEW_CLASS = "j2.w0";
    private static final String NEW_Z = "z";
    private static final String NEW_R = "R";
    private static final String SETTING_LOCAL_URL = "tapshare_local_onehop_url";
    private static final String SETTING_SENDER_UNTIL = "tapshare_sender_until";
    private static volatile boolean hookInstalledLogged;
    private static volatile boolean senderGuardMonitorStarted;
    private static volatile boolean senderListenSuppressed;
    private static volatile int savedListenTech;
    private static volatile long lastSenderGuardErrorAt;
    private static volatile String lastOneHopUrl;
    private static volatile long lastOneHopAt;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        String pkg = lpparam.packageName;
        if (NFC_PACKAGE.equals(pkg)) {
            hookNfcDispatcher(lpparam);
            hookTsmRfOn(lpparam);
            hookNfcApplication(lpparam);
            return;
        }
        if (FILE_MANAGER.equals(pkg)) {
            FileManagerTapShareKeepAlive.install(lpparam);
            return;
        }
        if (!MISSHARE.equals(pkg) && !MICONNECT.equals(pkg) && !MILINK.equals(pkg)) {
            return;
        }
        if (MISSHARE.equals(pkg)) {
            hookBoolean(OLD_CLASS, OLD_Q, lpparam, true);
            hookBoolean(NEW_CLASS, NEW_Z, lpparam, false);
            hookBoolean(NEW_CLASS, NEW_R, lpparam, false);
        }
        if (MICONNECT.equals(pkg)) {
            hookNfcHelper(lpparam);
        }
    }

    private void hookBoolean(String className, String methodName,
                             XC_LoadPackage.LoadPackageParam lpparam, boolean legacy) {
        try {
            XposedHelpers.findAndHookMethod(
                    className,
                    lpparam.classLoader,
                    methodName,
                    new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) {
                            if (!hookInstalledLogged) {
                                hookInstalledLogged = true;
                                XposedBridge.log(TAG + ": " + className + "#" + methodName
                                        + " forced true in " + lpparam.processName);
                            }
                            return Boolean.TRUE;
                        }
                    });
            XposedBridge.log(TAG + ": hooked " + className + "#" + methodName
                    + " in " + lpparam.processName);
        } catch (Throwable t) {
            if (legacy) {
                XposedBridge.log(TAG + ": legacy hook " + className + "#" + methodName
                        + " unavailable in " + lpparam.processName);
            } else {
                XposedBridge.log(TAG + ": failed to hook " + className + "#" + methodName
                        + " in " + lpparam.processName + ": " + t);
            }
        }
    }

    private void hookNfcDispatcher(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.nfc.NfcDispatcher",
                    lpparam.classLoader,
                    "dispatchTag",
                    Tag.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args == null || param.args.length == 0
                                        || !(param.args[0] instanceof Tag)) {
                                    return;
                                }
                                Tag tag = (Tag) param.args[0];
                                Ndef ndef = Ndef.get(tag);
                                if (ndef == null) {
                                    return;
                                }
                                Object messageObj = null;
                                try {
                                    messageObj = XposedHelpers.callMethod(ndef, "getCachedNdefMessage");
                                } catch (Throwable t) {
                                    Log.w(TAG, "getCachedNdefMessage failed", t);
                                }
                                if (!(messageObj instanceof NdefMessage)) {
                                    return;
                                }
                                NdefMessage cached = (NdefMessage) messageObj;
                                String url = OneHopT4t.findOneHopUrl(cached);
                                int targetType = OneHopT4t.getMiTouchTargetType(cached);
                                boolean miTouch = OneHopT4t.hasMiTouchExternal(cached);
                                if (url == null && !miTouch) {
                                    return;
                                }
                                String key = url != null ? url : ("tap_top:" + targetType);
                                long now = SystemClock.elapsedRealtime();
                                if (key.equals(lastOneHopUrl) && now - lastOneHopAt < 1500) {
                                    return;
                                }
                                lastOneHopUrl = key;
                                lastOneHopAt = now;
                                Object contextObj = XposedHelpers.getObjectField(
                                        param.thisObject, "mContext");
                                if (!(contextObj instanceof Context)) {
                                    Log.w(TAG, "NfcDispatcher context unavailable");
                                    return;
                                }
                                final Context ctxRef = (Context) contextObj;
                                final Tag tagRef = tag;
                                new Thread(() -> {
                                    try {
                                        String localUrl = OneHopT4t.loadLocalUrl(ctxRef);
                                        boolean localSender = isTapShareSenderActive(ctxRef);
                                        OneHopT4t.Outcome outcome;
                                        if (localSender && url == null && miTouch
                                                && targetType == 0) {
                                            Log.i(TAG, "using reader-as-sender idle-card flow");
                                            outcome = OneHopT4t.handshakeSenderIdle(
                                                    tagRef, localUrl);
                                        } else {
                                            outcome = OneHopT4t.handshake(tagRef, localUrl);
                                        }
                                        Log.i(TAG, "global T4T remoteUrl=" + outcome.remoteUrl
                                                + " writeOk=" + outcome.writeOk
                                                + " error=" + outcome.error);
                                        if (outcome.remoteUrl != null && outcome.writeOk) {
                                            sendOneHop(ctxRef, outcome.remoteUrl);
                                            Log.i(TAG, "global hook notified MiConnect");
                                        } else if (outcome.writeOk) {
                                            Log.i(TAG, "tap_top fallback: local URL written, "
                                                    + "remote URL still unknown");
                                        }
                                    } catch (Throwable t) {
                                        Log.e(TAG, "global T4T failed", t);
                                    }
                                }, "TapShareGlobalT4T").start();
                                // Skip OS2's web-link prompt, TechListChooser and normal dispatch.
                                param.setResult(1);
                                Log.i(TAG, "NfcDispatcher MiTouch intercepted (global): url=" + url
                                        + " targetType=" + targetType + " tapTop=" + miTouch);
                                XposedBridge.log(TAG + ": intercepted MiTouch tag via NfcDispatcher");
                            } catch (Throwable t) {
                                Log.e(TAG, "NfcDispatcher hook error", t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked com.android.nfc.NfcDispatcher#dispatchTag");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook NfcDispatcher: " + t);
        }
    }

    private void hookTsmRfOn(XC_LoadPackage.LoadPackageParam lpparam) {
        hookStartService("android.app.ContextImpl", lpparam);
        hookStartService("android.content.ContextWrapper", lpparam);
    }

    private void hookStartService(String className, XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(className, lpparam.classLoader,
                    "startService", Intent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (shouldSkipTsmRfOn(param)) {
                                param.setResult(null);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked " + className + "#startService");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook " + className + "#startService: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod(className, lpparam.classLoader,
                    "startServiceAsUser", Intent.class, UserHandle.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (shouldSkipTsmRfOn(param)) {
                                param.setResult(null);
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    private boolean shouldSkipTsmRfOn(XC_MethodHook.MethodHookParam param) {
        try {
            if (param.args == null || param.args.length == 0
                    || !(param.args[0] instanceof Intent)) {
                return false;
            }
            Intent intent = (Intent) param.args[0];
            if (!"com.miui.nfc.action.RF_ON".equals(intent.getAction())) {
                return false;
            }
            String pkg = intent.getPackage();
            if (pkg == null && intent.getComponent() != null) {
                pkg = intent.getComponent().getPackageName();
            }
            if (!"com.miui.tsmclient".equals(pkg)) {
                return false;
            }
            if (!(param.thisObject instanceof Context)) {
                return false;
            }
            Context ctx = (Context) param.thisObject;
            int nearShare = Settings.System.getInt(
                    ctx.getContentResolver(), "mishare_near_share", 0);
            if (nearShare != 1) {
                return false;
            }
            Log.i(TAG, "Suppressed TSM RF_ON quick-card start (TapShare enabled)");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "shouldSkipTsmRfOn error", t);
            return false;
        }
    }

    private String findOneHopUrl(NdefMessage message) {
        if (message == null) {
            return null;
        }
        for (NdefRecord record : message.getRecords()) {
            try {
                Uri uri = record.toUri();
                if (uri == null) {
                    continue;
                }
                if ("https".equalsIgnoreCase(uri.getScheme())
                        && "g.hyperconnect.mi.com".equalsIgnoreCase(uri.getHost())
                        && uri.getPath() != null
                        && uri.getPath().startsWith("/oneHop/")) {
                    return uri.toString();
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * K50 sends TapShare in reader mode: it reads the other phone's idle
     * MiTouch card and notifies MiConnect. To make the direction deterministic,
     * disable K50's NFC listen mode while a FileManager TapShare send session
     * is waiting, but keep polling enabled. That also prevents the other phone
     * from reading K50's eSE/tag while K50 is acting as the sender.
     */
    private static void startSenderNfcGuardMonitor(final Context appContext,
                                                   final ClassLoader nfcClassLoader) {
        if (senderGuardMonitorStarted) {
            return;
        }
        senderGuardMonitorStarted = true;
        Thread thread = new Thread(() -> {
            Class<?> nfcServiceClass = null;
            while (true) {
                try {
                    if (nfcServiceClass == null) {
                        nfcServiceClass = XposedHelpers.findClass(
                                "com.android.nfc.NfcService", nfcClassLoader);
                    }
                    boolean senderActive = isTapShareSenderActive(appContext);
                    if (senderActive || senderListenSuppressed) {
                        Object nfcService = XposedHelpers.callStaticMethod(
                                nfcServiceClass, "getInstance");
                        if (nfcService != null) {
                            Object miAdapter = XposedHelpers.getObjectField(
                                    nfcService, "mMiNfcAdapter");
                            if (miAdapter != null) {
                                Object listenObj = XposedHelpers.callMethod(
                                        miAdapter, "getDiscoveryTech", 1);
                                int currentListen = listenObj instanceof Number
                                        ? ((Number) listenObj).intValue() & 7 : 0;
                                if (senderActive) {
                                    if (!senderListenSuppressed) {
                                        savedListenTech = currentListen;
                                        Log.i(TAG, "TapShare send active: suppressing NFC "
                                                + "listen, saved listen mask=0x"
                                                + Integer.toHexString(currentListen));
                                    }
                                    if (currentListen != 0) {
                                        if (senderListenSuppressed) {
                                            Log.i(TAG, "NFC listen was re-enabled by the system; "
                                                    + "suppressing it again");
                                        }
                                        XposedHelpers.callMethod(
                                                miAdapter, "setDiscoveryTech", 1, 0);
                                    }
                                    senderListenSuppressed = true;
                                } else if (senderListenSuppressed) {
                                    if (currentListen == 0 && savedListenTech != 0) {
                                        XposedHelpers.callMethod(
                                                miAdapter, "setDiscoveryTech", 1,
                                                savedListenTech);
                                        Log.i(TAG, "TapShare send ended: NFC listen restored "
                                                + "to 0x"
                                                + Integer.toHexString(savedListenTech));
                                    }
                                    senderListenSuppressed = false;
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastSenderGuardErrorAt > 5000) {
                        lastSenderGuardErrorAt = now;
                        Log.w(TAG, "sender NFC guard monitor error", t);
                    }
                }
                try {
                    Thread.sleep(250L);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "TapShareNfcGuard");
        thread.setDaemon(true);
        thread.start();
    }

    private static boolean isTapShareSenderActive(Context context) {
        try {
            String until = Settings.System.getString(
                    context.getContentResolver(), SETTING_SENDER_UNTIL);
            if (until == null || until.isEmpty()) {
                return false;
            }
            return Long.parseLong(until) > System.currentTimeMillis();
        } catch (Throwable t) {
            return false;
        }
    }

    private void sendOneHop(Context context, String url) {
        Intent state = new Intent("com.miui.nfc.action.MITOUCH_STATE_CHANGED");
        state.setComponent(new ComponentName(MICONNECT, "com.wrapper.nfc.NfcRcvService"));
        state.putExtra("TRANSMIT_STATE", 1);
        context.startService(state);

        Intent done = new Intent("com.miui.nfc.action.MITOUCH_TRANSMIT_DONE");
        done.setComponent(new ComponentName(MICONNECT, "com.wrapper.nfc.NfcRcvService"));
        done.putExtra("PEER_URL", url);
        done.putExtra("PEER_TYPE", "mi");
        done.putExtra("NFC_MODE", "reader");
        context.startService(done);
    }

    private void hookNfcApplication(XC_LoadPackage.LoadPackageParam lpparam) {
        final ClassLoader nfcClassLoader = lpparam.classLoader;
        final String processName = lpparam.processName;
        try {
            XposedHelpers.findAndHookMethod(
                    "com.android.nfc.NfcApplication",
                    nfcClassLoader,
                    "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                if (!(param.thisObject instanceof Context)) {
                                    XposedBridge.log(TAG + ": NfcApplication is not a Context");
                                    return;
                                }
                                if ("com.android.nfc".equals(processName)) {
                                    startSenderNfcGuardMonitor((Context) param.thisObject,
                                            nfcClassLoader);
                                }
                            } catch (Throwable t) {
                                Log.e(TAG, "NFC guard monitor start failed", t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": hooked com.android.nfc.NfcApplication#onCreate");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook NfcApplication#onCreate: " + t);
        }
    }

    private void hookNfcHelper(XC_LoadPackage.LoadPackageParam lpparam) {
        hookStaticTrue(lpparam, "isDeviceSupportedTapShare");
        hookStaticTrue(lpparam, "isMiTouchSupported");
        hookStaticTrueWithContext(lpparam, "isSupportMiNfc");
        hookInstanceTrue(lpparam, "isNfcEnable");

        try {
            XposedHelpers.findAndHookMethod(
                    MICONNECT_CLASS, lpparam.classLoader,
                    "saveLocalUrl", String.class, String.class,
                    new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) {
                            String deviceId = String.valueOf(param.args[0]);
                            String adv = String.valueOf(param.args[1]);
                            Log.i(TAG, "NfcHelper.saveLocalUrl deviceId=" + deviceId
                                    + " advdata=" + adv);
                            try {
                                String localUrl = "https://g.hyperconnect.mi.com/oneHop/receive"
                                        + "?deviceid=" + deviceId
                                        + "&advdata=" + URLEncoder.encode(adv, "UTF-8");
                                Context ctx = null;
                                try {
                                    Object obj = XposedHelpers.getObjectField(
                                            param.thisObject, "mAppContext");
                                    if (obj instanceof Context) {
                                        ctx = (Context) obj;
                                    }
                                } catch (Throwable ignored) {
                                }
                                if (ctx != null) {
                                    boolean ok = Settings.System.putString(
                                            ctx.getContentResolver(),
                                            "tapshare_local_onehop_url", localUrl);
                                    Log.i(TAG, "Stored local oneHop URL in settings: " + ok);
                                } else {
                                    Log.w(TAG, "saveLocalUrl hook: no Context available");
                                }
                            } catch (Throwable t) {
                                Log.w(TAG, "Failed to store local oneHop URL in settings", t);
                            }
                            return Boolean.TRUE;
                        }
                    });
            XposedBridge.log(TAG + ": hooked " + MICONNECT_CLASS + "#saveLocalUrl");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook saveLocalUrl: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    MICONNECT_CLASS, lpparam.classLoader,
                    "startWaitTransmit", String.class, String.class, int.class, int.class,
                    new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) {
                            String deviceId = String.valueOf(param.args[0]);
                            String adv = String.valueOf(param.args[1]);
                            Log.i(TAG, "NfcHelper.startWaitTransmit deviceId=" + deviceId
                                    + " advdata=" + adv + " arg2=" + param.args[2]
                                    + " arg3=" + param.args[3]);
                            try {
                                int timeout = 60;
                                if (param.args[2] instanceof Number) {
                                    timeout = ((Number) param.args[2]).intValue();
                                }
                                if (timeout <= 0) {
                                    timeout = 60;
                                }
                                Context ctx = null;
                                try {
                                    Object obj = XposedHelpers.getObjectField(
                                            param.thisObject, "mAppContext");
                                    if (obj instanceof Context) {
                                        ctx = (Context) obj;
                                    }
                                } catch (Throwable ignored) {
                                }
                                if (ctx != null) {
                                    String localUrl = "https://g.hyperconnect.mi.com/oneHop/receive"
                                            + "?deviceid=" + deviceId
                                            + "&advdata=" + URLEncoder.encode(adv, "UTF-8");
                                    boolean okUrl = Settings.System.putString(
                                            ctx.getContentResolver(),
                                            SETTING_LOCAL_URL, localUrl);
                                    long until = System.currentTimeMillis()
                                            + timeout * 1000L;
                                    boolean okActive = Settings.System.putString(
                                            ctx.getContentResolver(),
                                            SETTING_SENDER_UNTIL,
                                            Long.toString(until));
                                    Log.i(TAG, "TapShare send active for " + timeout
                                            + "s; url=" + okUrl + " active=" + okActive);
                                    ShareHintOverlay.start(ctx, timeout);
                                } else {
                                    Log.w(TAG, "startWaitTransmit: no Context available");
                                }
                            } catch (Throwable t) {
                                Log.w(TAG, "Failed to store TapShare send state", t);
                            }
                            return Boolean.TRUE;
                        }
                    });
            XposedBridge.log(TAG + ": hooked " + MICONNECT_CLASS + "#startWaitTransmit");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook startWaitTransmit: " + t);
        }
    }

    private void hookStaticTrue(XC_LoadPackage.LoadPackageParam lpparam, String method) {
        try {
            XposedHelpers.findAndHookMethod(
                    MICONNECT_CLASS, lpparam.classLoader, method,
                    constantTrueReplacement(method));
            XposedBridge.log(TAG + ": hooked " + MICONNECT_CLASS + "#" + method);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook " + method + ": " + t);
        }
    }

    private void hookStaticTrueWithContext(XC_LoadPackage.LoadPackageParam lpparam, String method) {
        try {
            XposedHelpers.findAndHookMethod(
                    MICONNECT_CLASS, lpparam.classLoader, method, Context.class,
                    constantTrueReplacement(method));
            XposedBridge.log(TAG + ": hooked " + MICONNECT_CLASS + "#" + method);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook " + method + ": " + t);
        }
    }

    private void hookInstanceTrue(XC_LoadPackage.LoadPackageParam lpparam, String method) {
        try {
            XposedHelpers.findAndHookMethod(
                    MICONNECT_CLASS, lpparam.classLoader, method,
                    constantTrueReplacement(method));
            XposedBridge.log(TAG + ": hooked " + MICONNECT_CLASS + "#" + method);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": failed to hook " + method + ": " + t);
        }
    }

    private XC_MethodReplacement constantTrueReplacement(final String label) {
        return new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) {
                if (!hookInstalledLogged) {
                    hookInstalledLogged = true;
                    XposedBridge.log(TAG + ": NfcHelper#" + label + " forced true");
                }
                return Boolean.TRUE;
            }
        };
    }
}
