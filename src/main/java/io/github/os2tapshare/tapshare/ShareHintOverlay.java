package io.github.os2tapshare.tapshare;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Shows a small "可碰碰分享" pill above the native MIUI chooser while a
 * TapShare send session is armed. The pill is a non-touchable overlay owned by
 * MiConnect (which already has SYSTEM_ALERT_WINDOW / INTERNAL_SYSTEM_WINDOW), so
 * it does not need a system-framework LSPosed hook.
 */
final class ShareHintOverlay {

    private static final String TAG = "TapShareOS2";
    private static final String CHOOSER_PACKAGE = "android";
    private static final String CHOOSER_CLASS =
            "com.android.internal.app.MiuiChooserActivity";
    private static final String HINT_TEXT = "可碰碰分享";

    private static final Object LOCK = new Object();

    private static Context appContext;
    private static long activeUntil;
    private static boolean monitorStarted;
    private static boolean topAccessErrorLogged;
    private static boolean overlayFallbackUsed;
    private static Handler mainHandler;

    private static View overlayView;
    private static WindowManager overlayWindowManager;

    private ShareHintOverlay() {
    }

    static void start(Context context, int timeoutSeconds) {
        if (context == null) {
            return;
        }
        int timeout = Math.max(1, timeoutSeconds);
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        synchronized (LOCK) {
            appContext = app;
            long deadline = System.currentTimeMillis() + timeout * 1000L;
            if (deadline > activeUntil) {
                activeUntil = deadline;
            }
            if (!monitorStarted) {
                monitorStarted = true;
                Thread thread = new Thread(ShareHintOverlay::monitorLoop, "TapShareHint");
                thread.setDaemon(true);
                thread.start();
                Log.i(TAG, "share hint monitor started");
            }
            LOCK.notifyAll();
        }
    }

    private static void monitorLoop() {
        boolean wanted = false;
        String lastTopLabel = null;
        while (true) {
            try {
                synchronized (LOCK) {
                    while (appContext == null || System.currentTimeMillis() >= activeUntil) {
                        if (wanted) {
                            wanted = false;
                            postWanted(false);
                        }
                        LOCK.wait();
                    }
                }

                ComponentName top = topComponent();
                String topLabel = top == null ? "none" : top.flattenToShortString();
                if (!topLabel.equals(lastTopLabel)) {
                    lastTopLabel = topLabel;
                    Log.i(TAG, "share hint top=" + topLabel);
                }
                boolean shouldShow = top != null
                        && CHOOSER_PACKAGE.equals(top.getPackageName())
                        && CHOOSER_CLASS.equals(top.getClassName());
                if (shouldShow != wanted) {
                    wanted = shouldShow;
                    postWanted(wanted);
                }
                Thread.sleep(300L);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                Log.w(TAG, "share hint monitor error", t);
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private static ComponentName topComponent() {
        Context context = appContext;
        if (context == null) {
            return null;
        }
        try {
            ActivityManager activityManager =
                    (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (activityManager == null) {
                return null;
            }
            List<ActivityManager.RunningTaskInfo> tasks =
                    activityManager.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) {
                return null;
            }
            return tasks.get(0).topActivity;
        } catch (Throwable t) {
            if (!topAccessErrorLogged) {
                topAccessErrorLogged = true;
                Log.w(TAG, "share hint cannot read top activity", t);
            }
            return null;
        }
    }

    private static void postWanted(final boolean show) {
        Handler handler = mainHandler;
        if (handler == null) {
            synchronized (LOCK) {
                if (mainHandler == null) {
                    mainHandler = new Handler(Looper.getMainLooper());
                }
                handler = mainHandler;
            }
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (show) {
                    showOverlay();
                } else {
                    hideOverlay();
                }
            }
        });
    }

    private static void showOverlay() {
        if (overlayView != null) {
            return;
        }
        Context context = appContext;
        if (context == null) {
            return;
        }
        WindowManager windowManager =
                (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) {
            return;
        }

        int y = statusBarHeight(context) + dp(context, 14);
        int[] types = {
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        };
        for (int type : types) {
            View view = buildBanner(context);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = y;
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            try {
                windowManager.addView(view, lp);
                overlayView = view;
                overlayWindowManager = windowManager;
                Log.i(TAG, "share hint overlay shown type=" + type);
                return;
            } catch (Throwable t) {
                Log.w(TAG, "share hint overlay type " + type + " failed", t);
            }
        }

        Log.w(TAG, "share hint overlay unavailable on all window types");
        if (!overlayFallbackUsed) {
            overlayFallbackUsed = true;
            try {
                Toast toast = Toast.makeText(context, HINT_TEXT, Toast.LENGTH_LONG);
                toast.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, y);
                toast.show();
            } catch (Throwable t) {
                Log.w(TAG, "share hint toast fallback failed", t);
            }
        }
    }

    private static void hideOverlay() {
        View view = overlayView;
        WindowManager windowManager = overlayWindowManager;
        overlayView = null;
        overlayWindowManager = null;
        if (view != null && windowManager != null) {
            try {
                windowManager.removeView(view);
                Log.i(TAG, "share hint overlay hidden");
            } catch (Throwable t) {
                Log.w(TAG, "share hint overlay remove failed", t);
            }
        }
    }

    private static View buildBanner(Context context) {
        TextView text = new TextView(context);
        text.setText(HINT_TEXT);
        text.setTextColor(Color.WHITE);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setSingleLine(true);
        text.setIncludeFontPadding(false);
        text.setPadding(dp(context, 20), dp(context, 9),
                dp(context, 20), dp(context, 9));

        GradientDrawable background = new GradientDrawable();
        background.setColor(0xE6222226);
        background.setCornerRadius(dp(context, 24));
        background.setStroke(dp(context, 1), 0x33FFFFFF);
        text.setBackground(background);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(0xFFC7BFFF);
        int dotSize = dp(context, 8);
        dot.setBounds(0, 0, dotSize, dotSize);
        text.setCompoundDrawables(dot, null, null, null);
        text.setCompoundDrawablePadding(dp(context, 8));
        text.setElevation(dp(context, 6));
        return text;
    }

    private static int statusBarHeight(Context context) {
        int id = context.getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        if (id > 0) {
            return context.getResources().getDimensionPixelSize(id);
        }
        return dp(context, 24);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
