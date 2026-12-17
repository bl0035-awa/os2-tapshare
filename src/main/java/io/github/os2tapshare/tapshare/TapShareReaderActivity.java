package io.github.os2tapshare.tapshare;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Foreground NFC reader-mode T4T handshake.
 *
 * OS3 TapShare turns the sending phone into a Type-4 Tag. The receiving phone
 * must:
 *   - SELECT the MiTouch AID
 *   - read the remote NDEF URL
 *   - select the Mi NDEF file (E105), write its NDEF length and its own oneHop URL
 *   - notify MiConnect with the remote URL
 *
 * OS2's NfcDispatcher will not pass the tag to our app (it prefers a web-link
 * prompt), so this activity takes the tag directly via enableReaderMode.
 */
public class TapShareReaderActivity extends Activity implements NfcAdapter.ReaderCallback {

    private static final String TAG = "TapShareNfcReader";
    private static final String MICONNECT = "com.xiaomi.mi_connect_service";
    private static final String NFC_RCV = "com.wrapper.nfc.NfcRcvService";
    private static final String SETTING_KEY = "tapshare_local_onehop_url";

    private static final int READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A
            | NfcAdapter.FLAG_READER_NFC_B
            | NfcAdapter.FLAG_READER_NFC_F
            | NfcAdapter.FLAG_READER_NFC_V
            | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK;

    private static final byte[] SELECT_AID = {
            0x00, (byte) 0xA4, 0x04, 0x00, 0x07,
            (byte) 0xD2, 0x76, 0x00, 0x00, (byte) 0x85, 0x01, 0x01, 0x00
    };
    private static final byte[] PROP_SELECT_AID = {
            0x00, (byte) 0xA4, 0x04, 0x00, 0x07,
            (byte) 0xD2, 0x76, 0x00, 0x00, (byte) 0x85, 0x01, 0x01
    };
    private static final byte[] SELECT_CC = {
            0x00, (byte) 0xA4, 0x00, 0x0C, 0x02, (byte) 0xE1, 0x03
    };
    private static final byte[] READ_CC = {
            0x00, (byte) 0xB0, 0x00, 0x00, 0x0F
    };
    private static final byte[] SELECT_NDEF = {
            0x00, (byte) 0xA4, 0x00, 0x0C, 0x02, (byte) 0xE1, 0x04
    };
    private static final byte[] SELECT_MI_NDEF = {
            0x00, (byte) 0xA4, 0x00, 0x0C, 0x02, (byte) 0xE1, 0x05
    };

    private NfcAdapter nfcAdapter;
    private TextView status;
    private boolean handled;
    private M3Palette pal;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean dark = M3Theme.apply(this);
        super.onCreate(savedInstanceState);
        pal = M3Theme.palette(this, dark);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(pal.surface);
        getWindow().setNavigationBarColor(pal.surface);
        setContentView(buildReaderScreen());
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
    }

    private View buildReaderScreen() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(pal.surface);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(shape(pal.surfaceContainer, 28));
        card.setPadding(dp(24), dp(28), dp(24), dp(28));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_share);
        icon.setImageTintList(ColorStateList.valueOf(pal.onPrimaryContainer));
        icon.setBackground(shape(pal.primaryContainer, 28));
        icon.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(icon, iconLp);

        TextView title = text("贴贴分享接收", 22, pal.onSurface, true);
        title.setGravity(Gravity.CENTER);
        addWithMargin(card, title, 14, 0);

        TextView hint = text("将另一台手机的背部 NFC 区域贴近", 13,
                pal.onSurfaceVariant, false);
        hint.setGravity(Gravity.CENTER);
        addWithMargin(card, hint, 6, 0);

        status = text("等待对方手机靠近…", 16, pal.onSurface, false);
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(0, 1.18f);
        status.setMinHeight(dp(64));
        addWithMargin(card, status, 18, 0);

        TextView footer = text("调试页 · 保持两台手机亮屏解锁", 11,
                pal.onSurfaceVariant, false);
        footer.setGravity(Gravity.CENTER);
        addWithMargin(card, footer, 18, 0);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        lp.leftMargin = dp(24);
        lp.rightMargin = dp(24);
        lp.topMargin = dp(24);
        lp.bottomMargin = dp(24);
        root.addView(card, lp);
        return root;
    }

    @Override
    protected void onResume() {
        super.onResume();
        handled = false;
        if (nfcAdapter == null) {
            status.setText("未检测到 NFC 硬件");
            return;
        }
        if (!nfcAdapter.isEnabled()) {
            status.setText("NFC 未开启");
            return;
        }
        try {
            nfcAdapter.enableReaderMode(this, this, READER_FLAGS, null);
            setStatus("等待对方手机靠近…\n保持两台手机亮屏解锁。");
        } catch (Throwable t) {
            setStatus("启动 NFC 读卡失败：" + t.getClass().getSimpleName());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfcAdapter != null) {
            try {
                nfcAdapter.disableReaderMode(this);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        if (handled || tag == null) {
            return;
        }
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            return;
        }
        setStatus("检测到标签，正在完成 T4T 握手…");
        String localUrl = loadLocalUrl();
        if (localUrl == null) {
            setStatus("本机 oneHop URL 尚未生成\n请先在小米互传中开关一次“贴贴分享”");
            return;
        }
        byte[] localNdef;
        try {
            localNdef = new NdefMessage(NdefRecord.createUri(localUrl)).toByteArray();
        } catch (Throwable t) {
            setStatus("生成本地 NDEF 失败");
            return;
        }
        Log.i(TAG, "localUrl=" + localUrl);
        Log.i(TAG, "localNdefLen=" + localNdef.length);
        if (localNdef.length > 251) {
            setStatus("本地 NDEF 过长：" + localNdef.length);
            return;
        }
        T4tOutcome outcome;
        try {
            iso.setTimeout(3000);
            iso.connect();
            outcome = handshake(iso, localNdef);
        } catch (Throwable t) {
            Log.w(TAG, "T4T handshake failed", t);
            setStatus("T4T 握手失败：" + t.getClass().getSimpleName());
            return;
        } finally {
            try {
                iso.close();
            } catch (Throwable ignored) {
            }
        }
        if (outcome == null || outcome.remoteUrl == null) {
            setStatus("已检测到标签，但未读取到 oneHop URL");
            return;
        }
        handled = true;
        Log.i(TAG, "remoteUrl=" + outcome.remoteUrl + " writeOk=" + outcome.writeOk);
        if (!outcome.writeOk) {
            setStatus("已读取对端 URL，但本地 URL 回写失败\n" + outcome.error);
            return;
        }
        setStatus("已读取对端 URL 并回写本地 URL\n等待对方发送…");
        sendOneHop(outcome.remoteUrl);
    }

    private T4tOutcome handshake(IsoDep iso, byte[] localNdef) throws IOException {
        byte[] resp = transceive(iso, SELECT_AID, "SELECT_AID");
        if (!isOk(resp)) {
            resp = transceive(iso, PROP_SELECT_AID, "PROP_SELECT_AID");
        }
        if (!isOk(resp)) {
            return new T4tOutcome(null, false, "AID select failed");
        }
        requireOk(iso, SELECT_CC, "SELECT_CC");
        requireOk(iso, READ_CC, "READ_CC");
        requireOk(iso, SELECT_NDEF, "SELECT_NDEF");

        byte[] lenBytes = readBinary(iso, 0, 2);
        int remoteLen = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF);
        Log.i(TAG, "remoteNdefLen=" + remoteLen);
        if (remoteLen <= 0 || remoteLen > 4096) {
            return new T4tOutcome(null, false, "bad remote NDEF length " + remoteLen);
        }
        byte[] remoteNdef = readBinary(iso, 2, remoteLen);
        NdefMessage remoteMessage;
        try {
            remoteMessage = new NdefMessage(remoteNdef);
        } catch (Throwable t) {
            return new T4tOutcome(null, false, "parse remote NDEF failed: " + t);
        }
        String remoteUrl = findOneHopUrl(remoteMessage);
        if (remoteUrl == null) {
            return new T4tOutcome(null, false, "remote oneHop URL not found");
        }
        Log.i(TAG, "remoteUrl=" + remoteUrl);

        requireOk(iso, SELECT_MI_NDEF, "SELECT_MI_NDEF");
        int localLen = localNdef.length;
        byte[] writeLen = {
                0x00, (byte) 0xD6, 0x00, 0x00, 0x02,
                (byte) ((localLen >> 8) & 0xFF), (byte) (localLen & 0xFF)
        };
        requireOk(iso, writeLen, "WRITE_MI_LEN");
        byte[] writeData = new byte[5 + localLen];
        writeData[0] = 0x00;
        writeData[1] = (byte) 0xD6;
        writeData[2] = 0x00;
        writeData[3] = 0x02;
        writeData[4] = (byte) (localLen & 0xFF);
        System.arraycopy(localNdef, 0, writeData, 5, localLen);
        byte[] writeResp = transceive(iso, writeData, "WRITE_LOCAL_URL");
        boolean ok = isOk(writeResp);
        return new T4tOutcome(remoteUrl, ok, ok ? "" : "write response " + hex(writeResp));
    }

    private byte[] readBinary(IsoDep iso, int offset, int length) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int remaining = length;
        int pos = offset;
        while (remaining > 0) {
            int chunk = Math.min(remaining, 255);
            byte[] cmd = {
                    0x00, (byte) 0xB0,
                    (byte) ((pos >> 8) & 0xFF), (byte) (pos & 0xFF),
                    (byte) chunk
            };
            byte[] resp = transceive(iso, cmd, "READ_BINARY " + pos + "+" + chunk);
            if (!isOk(resp)) {
                throw new IOException("readBinary failed at " + pos);
            }
            out.write(resp, 0, resp.length - 2);
            pos += chunk;
            remaining -= chunk;
        }
        return out.toByteArray();
    }

    private void requireOk(IsoDep iso, byte[] cmd, String label) throws IOException {
        byte[] resp = transceive(iso, cmd, label);
        if (!isOk(resp)) {
            throw new IOException(label + " failed: " + hex(resp));
        }
    }

    private byte[] transceive(IsoDep iso, byte[] cmd, String label) throws IOException {
        byte[] resp = iso.transceive(cmd);
        Log.i(TAG, label + " -> " + hex(resp));
        return resp;
    }

    private static boolean isOk(byte[] resp) {
        return resp != null && resp.length >= 2
                && resp[resp.length - 2] == (byte) 0x90
                && resp[resp.length - 1] == 0x00;
    }

    private static String hex(byte[] data) {
        if (data == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    private String loadLocalUrl() {
        try {
            String value = Settings.System.getString(getContentResolver(), SETTING_KEY);
            if (value != null && value.startsWith("https://g.hyperconnect.mi.com/oneHop/")) {
                Log.i(TAG, "loaded local URL from settings");
                return value;
            }
        } catch (Throwable t) {
            Log.w(TAG, "read local URL from settings failed", t);
        }
        Log.w(TAG, "local oneHop URL unavailable in settings");
        return null;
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

    private void sendOneHop(String url) {
        Intent state = new Intent("com.miui.nfc.action.MITOUCH_STATE_CHANGED");
        state.setComponent(new ComponentName(MICONNECT, NFC_RCV));
        state.putExtra("TRANSMIT_STATE", 1);
        startService(state);

        Intent done = new Intent("com.miui.nfc.action.MITOUCH_TRANSMIT_DONE");
        done.setComponent(new ComponentName(MICONNECT, NFC_RCV));
        done.putExtra("PEER_URL", url);
        done.putExtra("PEER_TYPE", "mi");
        done.putExtra("NFC_MODE", "reader");
        startService(done);
    }

    private void addWithMargin(LinearLayout parent, View child, int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        parent.addView(child, lp);
    }

    private TextView text(CharSequence value, float sizeSp, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif",
                Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        return view;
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

    private void setStatus(final String text) {
        runOnUiThread(() -> status.setText(text));
    }

    private static final class T4tOutcome {
        final String remoteUrl;
        final boolean writeOk;
        final String error;

        T4tOutcome(String remoteUrl, boolean writeOk, String error) {
            this.remoteUrl = remoteUrl;
            this.writeOk = writeOk;
            this.error = error;
        }
    }
}
