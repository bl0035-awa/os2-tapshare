package io.github.os2tapshare.tapshare;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Receives the HyperOS oneHop NFC URI on HyperOS 2 and forwards it to the
 * Xiaomi Mi Connect NFC receive service, which parses advdata and notifies
 * the Lyra/OneHop stack.
 */
public class NfcReceiveActivity extends Activity {

    private static final String TAG = "TapShareNfcBridge";
    private static final String ACTION_TRANSMIT_DONE = "com.miui.nfc.action.MITOUCH_TRANSMIT_DONE";
    private static final String MICONNECT_PKG = "com.xiaomi.mi_connect_service";
    private static final String NFC_RCV_SERVICE = "com.wrapper.nfc.NfcRcvService";
    private static final String HOST = "g.hyperconnect.mi.com";
    private static final String PATH_PREFIX = "/oneHop/";

    private boolean handled;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean dark = M3Theme.apply(this);
        super.onCreate(savedInstanceState);
        M3Palette pal = M3Theme.palette(this, dark);
        getWindow().setStatusBarColor(pal.surface);
        getWindow().setNavigationBarColor(pal.surface);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(pal.surface);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(shape(pal.surfaceContainer, 28));
        card.setPadding(dp(24), dp(28), dp(24), dp(28));

        TextView title = new TextView(this);
        title.setText("贴贴分享");
        title.setTextSize(22);
        title.setTextColor(pal.onSurface);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        card.addView(title);

        TextView message = new TextView(this);
        message.setText("正在连接对方设备…");
        message.setTextSize(16);
        message.setTextColor(pal.onSurfaceVariant);
        message.setGravity(Gravity.CENTER);
        message.setIncludeFontPadding(false);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(12);
        card.addView(message, mp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        lp.leftMargin = dp(24);
        lp.rightMargin = dp(24);
        root.addView(card, lp);
        setContentView(root);
        handleIntent(getIntent());
    }

    private GradientDrawable shape(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handled = false;
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null || handled) {
            return;
        }
        handled = true;
        String url = extractOneHopUrl(intent);
        if (url == null) {
            finishWithError("未读到 oneHop 链接");
            return;
        }
        if (!url.contains("/oneHop/")) {
            finishWithError("不是 oneHop 链接：" + url);
            return;
        }
        Log.i(TAG, "Received oneHop URL: " + url);
        try {
            Intent forward = new Intent(ACTION_TRANSMIT_DONE);
            forward.setComponent(new ComponentName(MICONNECT_PKG, NFC_RCV_SERVICE));
            forward.putExtra("PEER_URL", url);
            forward.putExtra("PEER_TYPE", "mi");
            forward.putExtra("NFC_MODE", "reader");
            startService(forward);
            Log.i(TAG, "Forwarded MITOUCH_TRANSMIT_DONE to " + MICONNECT_PKG);
            Toast.makeText(this, "已收到碰一碰请求，正在交给小米互传处理…", Toast.LENGTH_SHORT).show();
            new Handler(Looper.getMainLooper()).postDelayed(this::finish, 2500);
        } catch (Throwable t) {
            Log.e(TAG, "Forward failed", t);
            finishWithError("转发失败：" + t.getClass().getSimpleName());
        }
    }

    private String extractOneHopUrl(Intent intent) {
        String data = intent.getDataString();
        if (data != null && !data.isEmpty()) {
            return data;
        }
        Parcelable[] raw = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES);
        if (raw != null && raw.length > 0 && raw[0] instanceof NdefMessage) {
            NdefRecord[] records = ((NdefMessage) raw[0]).getRecords();
            for (NdefRecord record : records) {
                try {
                    Uri uri = record.toUri();
                    if (uri != null) {
                        return uri.toString();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private void finishWithError(String message) {
        Log.w(TAG, message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 2500);
    }
}
