package io.github.os2tapshare.tapshare;

import android.content.Context;
import android.net.Uri;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.provider.Settings;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * MiTouch Type-4-Tag handshake shared by the foreground reader page and the
 * global com.android.nfc dispatcher hook.
 */
final class OneHopT4t {

    private static final String TAG = "TapShareT4t";
    private static final String SETTING_KEY = "tapshare_local_onehop_url";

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
    private static final byte[] SELECT_PRIVATE_AID = {
            0x00, (byte) 0xA4, 0x04, 0x00, 0x0F,
            (byte) 0xF0, 0x78, 0x69, 0x61, 0x6F, 0x6D, 0x69, 0x2E,
            0x63, 0x6F, 0x6D, 0x2F, 0x74, 0x61, 0x70
    };
    private static final byte[] VERIFY_TX_OK = {
            0x00, 0x20, 0x00, 0x00, 0x01, 0x00
    };
    private static final byte[] VERIFY_TX_FAIL = {
            0x00, 0x20, 0x00, 0x00, 0x01, 0x01
    };
    private static final String MI_TOUCH_TAP_TOP_TYPE =
            "com.xiaomi.mi_connect_service:tap_top";

    private OneHopT4t() {
    }

    static final class Outcome {
        final String remoteUrl;
        final boolean writeOk;
        final String error;

        Outcome(String remoteUrl, boolean writeOk, String error) {
            this.remoteUrl = remoteUrl;
            this.writeOk = writeOk;
            this.error = error;
        }
    }

    static String loadLocalUrl(Context context) {
        if (context != null) {
            try {
                String value = Settings.System.getString(
                        context.getContentResolver(), SETTING_KEY);
                if (value != null
                        && value.startsWith("https://g.hyperconnect.mi.com/oneHop/")) {
                    Log.i(TAG, "local URL loaded from settings");
                    return value;
                }
            } catch (Throwable t) {
                Log.w(TAG, "read local URL from settings failed", t);
            }
        }
        Log.w(TAG, "local oneHop URL unavailable in settings; cannot build local URL");
        return null;
    }

    static Outcome handshake(Tag tag, String localUrl) {
        if (localUrl == null || localUrl.isEmpty()) {
            return new Outcome(null, false, "local oneHop URL unavailable");
        }
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            return new Outcome(null, false, "tag has no IsoDep");
        }
        byte[] localNdef;
        try {
            localNdef = new NdefMessage(NdefRecord.createUri(localUrl)).toByteArray();
        } catch (Throwable t) {
            return new Outcome(null, false, "cannot build local NDEF: " + t);
        }
        Log.i(TAG, "localNdefLen=" + localNdef.length + " localUrl=" + localUrl);
        try {
            iso.setTimeout(3000);
            iso.connect();
            return handshake(iso, localNdef);
        } catch (Throwable t) {
            Log.w(TAG, "T4T handshake failed", t);
            return new Outcome(null, false, t.toString());
        } finally {
            try {
                iso.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Reader-side send path for an idle OS3 phone.
     *
     * An OS3 phone that is not currently sending exposes an idle MiTouch card
     * whose NDEF only contains the tap_top external record. While K50 has an
     * active TapShare send session, we complete the private-AID exchange:
     * write our external+URL NDEF, read back OS3's URL, then verify. OS3's card
     * side then notifies its MiConnect, and we notify K50's MiConnect in reader
     * mode so its active send session can connect.
     */
    static Outcome handshakeSenderIdle(Tag tag, String localUrl) {
        if (localUrl == null || localUrl.isEmpty()) {
            return new Outcome(null, false, "local oneHop URL unavailable");
        }
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            return new Outcome(null, false, "tag has no IsoDep");
        }
        byte[] localNdef;
        try {
            localNdef = buildExternalUrlNdef(localUrl);
        } catch (Throwable t) {
            return new Outcome(null, false, "cannot build local sender NDEF: " + t);
        }
        try {
            iso.setTimeout(3000);
            iso.connect();
            return handshakeSenderIdle(iso, localNdef);
        } catch (Throwable t) {
            Log.w(TAG, "sender idle T4T failed", t);
            return new Outcome(null, false, t.toString());
        } finally {
            try {
                iso.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] buildExternalUrlNdef(String localUrl) throws Exception {
        byte[] payload = {
                0x00, 0x01, 0x01,
                0x01, 0x01, 0x01,
                0x02, 0x01, 0x00
        };
        NdefRecord external = NdefRecord.createExternal(
                "com.xiaomi.mi_connect_service", "tap_top", payload);
        NdefRecord link = NdefRecord.createUri(localUrl);
        return new NdefMessage(new NdefRecord[] {external, link}).toByteArray();
    }

    private static Outcome handshakeSenderIdle(IsoDep iso, byte[] localNdef)
            throws IOException {
        byte[] resp = transceive(iso, SELECT_AID, "SENDER_SELECT_AID");
        if (!isOk(resp)) {
            resp = transceive(iso, PROP_SELECT_AID, "SENDER_PROP_SELECT_AID");
        }
        if (!isOk(resp)) {
            return new Outcome(null, false, "sender AID select failed");
        }
        requireOk(iso, SELECT_CC, "SENDER_SELECT_CC");
        requireOk(iso, READ_CC, "SENDER_READ_CC");
        NdefMessage initial = readNdef(iso);
        int targetType = getMiTouchTargetType(initial);
        Log.i(TAG, "sender idle initial targetType=" + targetType
                + " miTouch=" + hasMiTouchExternal(initial));

        requireOk(iso, SELECT_PRIVATE_AID, "SELECT_PRIVATE_AID");
        int localLen = localNdef.length;
        byte[] writeLen = {
                0x00, (byte) 0xD6, 0x00, 0x00, 0x02,
                (byte) ((localLen >> 8) & 0xFF), (byte) (localLen & 0xFF)
        };
        requireOk(iso, writeLen, "WRITE_PRIVATE_LEN");

        int offset = 2;
        int sent = 0;
        while (sent < localLen) {
            int chunk = Math.min(localLen - sent, 248);
            byte[] cmd = new byte[5 + chunk];
            cmd[0] = 0x00;
            cmd[1] = (byte) 0xD6;
            cmd[2] = (byte) ((offset >> 8) & 0xFF);
            cmd[3] = (byte) (offset & 0xFF);
            cmd[4] = (byte) chunk;
            System.arraycopy(localNdef, sent, cmd, 5, chunk);
            requireOk(iso, cmd, "WRITE_PRIVATE_DATA " + offset);
            sent += chunk;
            offset += chunk;
        }

        String remoteUrl = null;
        try {
            NdefMessage after = readNdefCurrent(iso);
            remoteUrl = findOneHopUrl(after);
            Log.i(TAG, "sender idle remote URL after write=" + remoteUrl);
        } catch (Throwable t) {
            Log.w(TAG, "sender idle read-back failed", t);
        }

        byte[] verify = transceive(iso,
                remoteUrl != null ? VERIFY_TX_OK : VERIFY_TX_FAIL,
                "VERIFY_SENDER_IDLE");
        boolean verifyOk = isOk(verify);
        Log.i(TAG, "sender idle verifyOk=" + verifyOk + " remoteUrl=" + remoteUrl);
        return new Outcome(remoteUrl, verifyOk,
                verifyOk ? "" : "verify failed: " + hex(verify));
    }

    private static NdefMessage readNdefCurrent(IsoDep iso) throws IOException {
        byte[] lenBytes = readBinary(iso, 0, 2);
        int remoteLen = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF);
        Log.i(TAG, "sender idle remote NDEF length=" + remoteLen);
        if (remoteLen <= 0 || remoteLen > 4096) {
            throw new IOException("bad remote NDEF length " + remoteLen);
        }
        byte[] remoteNdef = readBinary(iso, 2, remoteLen);
        try {
            return new NdefMessage(remoteNdef);
        } catch (Throwable t) {
            throw new IOException("parse remote NDEF failed: " + t);
        }
    }

    private static Outcome handshake(IsoDep iso, byte[] localNdef) throws IOException {
        byte[] resp = transceive(iso, SELECT_AID, "SELECT_AID");
        if (!isOk(resp)) {
            resp = transceive(iso, PROP_SELECT_AID, "PROP_SELECT_AID");
        }
        if (!isOk(resp)) {
            return new Outcome(null, false, "AID select failed");
        }
        requireOk(iso, SELECT_CC, "SELECT_CC");
        requireOk(iso, READ_CC, "READ_CC");
        NdefMessage remoteMessage = readNdef(iso);
        String remoteUrl = findOneHopUrl(remoteMessage);
        int remoteTargetType = getMiTouchTargetType(remoteMessage);
        boolean remoteMiTouch = hasMiTouchExternal(remoteMessage);
        boolean shareToMi = remoteTargetType >= 0 && (remoteTargetType & 1) != 0;
        Log.i(TAG, "remote targetType=" + remoteTargetType + " miTouch=" + remoteMiTouch
                + " shareToMi=" + shareToMi);
        if (remoteUrl == null && !shareToMi) {
            return new Outcome(null, false,
                    "no oneHop URL and no MiTouch share-to-Mi record");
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
        if (remoteUrl == null && ok) {
            try {
                NdefMessage again = readNdef(iso);
                String url2 = findOneHopUrl(again);
                if (url2 != null) {
                    remoteUrl = url2;
                    Log.i(TAG, "remote URL after write=" + url2);
                } else {
                    int tt2 = getMiTouchTargetType(again);
                    Log.i(TAG, "still no remote URL after write; targetType=" + tt2);
                }
            } catch (Throwable t) {
                Log.w(TAG, "re-read remote NDEF failed", t);
            }
        }
        return new Outcome(remoteUrl, ok, ok ? "" : "write response " + hex(writeResp));
    }

    private static NdefMessage readNdef(IsoDep iso) throws IOException {
        requireOk(iso, SELECT_NDEF, "SELECT_NDEF");
        byte[] lenBytes = readBinary(iso, 0, 2);
        int remoteLen = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF);
        Log.i(TAG, "remoteNdefLen=" + remoteLen);
        if (remoteLen <= 0 || remoteLen > 4096) {
            throw new IOException("bad remote NDEF length " + remoteLen);
        }
        byte[] remoteNdef = readBinary(iso, 2, remoteLen);
        try {
            return new NdefMessage(remoteNdef);
        } catch (Throwable t) {
            throw new IOException("parse remote NDEF failed: " + t);
        }
    }

    private static byte[] readBinary(IsoDep iso, int offset, int length) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int remaining = length;
        int pos = offset;
        while (remaining > 0) {
            int chunk = Math.min(remaining, 251);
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

    private static void requireOk(IsoDep iso, byte[] cmd, String label) throws IOException {
        byte[] resp = transceive(iso, cmd, label);
        if (!isOk(resp)) {
            throw new IOException(label + " failed: " + hex(resp));
        }
    }

    private static byte[] transceive(IsoDep iso, byte[] cmd, String label) throws IOException {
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

    static boolean hasMiTouchExternal(NdefMessage message) {
        if (message == null) {
            return false;
        }
        for (NdefRecord record : message.getRecords()) {
            try {
                if (record.getTnf() == NdefRecord.TNF_EXTERNAL_TYPE
                        && MI_TOUCH_TAP_TOP_TYPE.equals(
                        new String(record.getType(), StandardCharsets.UTF_8))) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    static int getMiTouchTargetType(NdefMessage message) {
        if (message == null) {
            return -1;
        }
        for (NdefRecord record : message.getRecords()) {
            try {
                if (record.getTnf() == NdefRecord.TNF_EXTERNAL_TYPE
                        && MI_TOUCH_TAP_TOP_TYPE.equals(
                        new String(record.getType(), StandardCharsets.UTF_8))) {
                    return parseTargetType(record.getPayload());
                }
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    private static int parseTargetType(byte[] payload) {
        if (payload == null) {
            return -1;
        }
        int i = 0;
        int targetType = -1;
        while (i + 1 < payload.length) {
            int field = payload[i] & 0xFF;
            int len = payload[i + 1] & 0xFF;
            i += 2;
            if (len <= 0 || i + len > payload.length) {
                break;
            }
            if (field == 1) {
                targetType = payload[i] & 0xFF;
            }
            i += len;
        }
        return targetType;
    }

    static String findOneHopUrl(NdefMessage message) {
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
}
