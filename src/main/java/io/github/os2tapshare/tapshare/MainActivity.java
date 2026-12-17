package io.github.os2tapshare.tapshare;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String MISHARE_PKG = "com.miui.mishare.connectivity";
    private static final String MICONNECT_PKG = "com.xiaomi.mi_connect_service";
    private static final String MILINK_PKG = "com.milink.service";
    private static final String LSPOSED_PKG = "org.lsposed.manager";

    private static final int STYLE_FILLED = 0;
    private static final int STYLE_TONAL = 1;
    private static final int STYLE_OUTLINED = 2;
    private static final int STYLE_TEXT = 3;

    private static final String STEPS_GLOBAL =
            "1. 在 LSPosed 中启用本模块，并勾选 小米互传、小米互联通信服务、设备互联、NFC 服务。\n"
                    + "2. 在 设置 → 更多连接 → 小米互传 中开启“贴贴分享”。\n"
                    + "3. 两台手机保持亮屏解锁，NFC、蓝牙和 WLAN 开启。\n"
                    + "4. K50 接收：OS3 手机在文件管理中长按选中文件并保持选择/发送等待，"
                    + "K50 无需打开本应用或选择文件，背部贴近即可自动接收。";
    private static final String NOTE_SEND =
            "K50 发送：在 K50 文件管理中长按选中一个或多个文件并保持选择状态，"
                    + "与已解锁的 OS3 手机背部贴合，OS3 会进入接收流程。发送等待期间模块会暂时关闭 "
                    + "K50 的 NFC 监听，使 K50 稳定作为读卡器；取消选择后监听自动恢复。";
    private static final String NOTE_TSM =
            "开启贴贴分享时，模块会屏蔽交通卡快捷卡的自动弹出以避免打断；"
                    + "交通卡数据和 SE 路由未改动。关闭贴贴分享可恢复自动弹出。";

    private M3Palette pal;

    private interface SegmentListener {
        void onSelected(int index);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        boolean dark = M3Theme.apply(this);
        super.onCreate(savedInstanceState);
        pal = M3Theme.palette(this, dark);
        configureWindow();
        setContentView(buildScreen());
    }

    private void configureWindow() {
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(pal.surface);
        window.setNavigationBarColor(pal.surface);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.setNavigationBarDividerColor(pal.surface);
        }
        window.getDecorView().setBackgroundColor(pal.surface);
    }

    private View buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(pal.surface);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(16), dp(20), dp(32));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addBlock(root, buildHeader(), 4, 18);
        addBlock(root, buildHero(), 0, 0);

        addSectionHeader(root, R.drawable.ic_palette, "外观与配色");
        addBlock(root, buildAppearanceCard(), 0, 0);

        addSectionHeader(root, R.drawable.ic_smartphone, "组件与状态");
        addBlock(root, buildInfoCard(), 0, 0);

        addSectionHeader(root, R.drawable.ic_info, "使用方式");
        addBlock(root, buildGuideCard(), 0, 0);

        addSectionHeader(root, 0, "快捷操作");
        addActions(root);

        addBlock(root, buildFooterNote(), 22, 0);
        return scroll;
    }

    private View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_share);
        icon.setImageTintList(ColorStateList.valueOf(pal.onPrimaryContainer));
        icon.setBackground(filledShape(pal.primaryContainer, 24));
        icon.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.addView(text("OS2 贴贴分享", 24, pal.onSurface, true));
        TextView subtitle = text("全局 NFC 接收 · Material 3", 13, pal.onSurfaceVariant, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(2);
        lines.addView(subtitle, sp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(12);
        row.addView(lines, lp);
        return row;
    }

    private View buildHero() {
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        boolean nfcAvailable = nfc != null;
        boolean nfcOn = nfcAvailable && nfc.isEnabled();
        int near = nearShareValue();

        int bg;
        int fg;
        int pillBg;
        int pillFg;
        String title;
        String body;
        String pill;

        if (!nfcAvailable) {
            bg = pal.errorContainer;
            fg = pal.onErrorContainer;
            pillBg = pal.error;
            pillFg = pal.onError;
            title = "未检测到 NFC 硬件";
            body = "此设备没有 NFC，无法使用贴贴分享。";
            pill = "不可用";
        } else if (!nfcOn) {
            bg = pal.errorContainer;
            fg = pal.onErrorContainer;
            pillBg = pal.error;
            pillFg = pal.onError;
            title = "NFC 尚未开启";
            body = "请在系统设置中打开 NFC；贴贴分享开启后即可将另一台手机贴近接收。";
            pill = "NFC 关闭";
        } else if (near == 0) {
            bg = pal.errorContainer;
            fg = pal.onErrorContainer;
            pillBg = pal.error;
            pillFg = pal.onError;
            title = "贴贴分享尚未开启";
            body = "请在 设置 → 更多连接 → 小米互传 中开启“贴贴分享”。";
            pill = "需开启";
        } else {
            bg = pal.primaryContainer;
            fg = pal.onPrimaryContainer;
            pillBg = pal.primary;
            pillFg = pal.onPrimary;
            title = "全局接收已开启";
            body = "无需打开本应用。OS3 手机在文件管理中长按选中文件后，将两台手机背部贴近即可自动接收。";
            pill = "已就绪";
        }

        LinearLayout card = newCard(bg, 28, 20, 18);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView titleView = text(title, 18, fg, true);
        top.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pillView = text(pill, 11, pillFg, true);
        pillView.setPadding(dp(12), dp(4), dp(12), dp(4));
        pillView.setBackground(filledShape(pillBg, 16));
        top.addView(pillView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addBlock(card, top, 0, 0);

        TextView bodyView = text(body, 14, fg, false);
        bodyView.setLineSpacing(0, 1.18f);
        addBlock(card, bodyView, 10, 0);
        return card;
    }

    private View buildAppearanceCard() {
        LinearLayout card = newCard(pal.surfaceContainer, 24, 20, 16);

        addBlock(card, text("主题模式", 13, pal.onSurface, true), 0, 0);
        LinearLayout themeTrack = segmentedControl(
                new String[]{"跟随系统", "浅色", "深色"},
                M3Theme.getAppearance(this),
                index -> {
                    M3Theme.setAppearance(this, index);
                    recreate();
                });
        addFixedHeight(card, themeTrack, 52, 10, 0);

        addBlock(card, text("配色方案", 13, pal.onSurface, true), 18, 0);
        LinearLayout colorTrack = segmentedControl(
                new String[]{"动态取色", "经典 M3"},
                M3Theme.getColorMode(this),
                index -> {
                    M3Theme.setColorMode(this, index);
                    recreate();
                });
        addFixedHeight(card, colorTrack, 52, 10, 0);

        String hint;
        if (M3Theme.dynamicColorAvailable()) {
            hint = "动态取色读取系统 Material You 调色板；不可用时自动回退到经典 M3。";
        } else {
            hint = "当前系统低于 Android 12，无法读取动态调色板，将使用经典 M3。";
        }
        TextView hintView = text(hint, 12, pal.onSurfaceVariant, false);
        hintView.setLineSpacing(0, 1.15f);
        addBlock(card, hintView, 10, 0);

        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(filledShape(pal.surfaceContainerHighest, 16));
        strip.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView swatchLabel = text(
                "当前调色板 · " + (pal.dynamic ? "Material You" : "经典 M3"),
                12, pal.onSurfaceVariant, false);
        strip.addView(swatchLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int[] swatchColors = {pal.primary, pal.primaryContainer, pal.secondary, pal.tertiary};
        for (int i = 0; i < swatchColors.length; i++) {
            View swatch = new View(this);
            GradientDrawable oval = new GradientDrawable();
            oval.setShape(GradientDrawable.OVAL);
            oval.setColor(swatchColors[i]);
            oval.setStroke(dp(1), withAlpha(pal.outlineVariant, 0.55f));
            swatch.setBackground(oval);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(20), dp(20));
            lp.leftMargin = dp(6);
            strip.addView(swatch, lp);
        }
        addBlock(card, strip, 14, 0);
        return card;
    }

    private View buildInfoCard() {
        LinearLayout card = newCard(pal.surfaceContainer, 24, 20, 8);

        String nfcText = nfcState();
        String nearText = nearShareState();
        addInfoRow(card, "小米互传", pkgVersion(MISHARE_PKG),
                pkgVersion(MISHARE_PKG).equals("未安装"), false);
        addInfoRow(card, "Mi Connect", pkgVersion(MICONNECT_PKG),
                pkgVersion(MICONNECT_PKG).equals("未安装"), false);
        addInfoRow(card, "设备互联", pkgVersion(MILINK_PKG),
                pkgVersion(MILINK_PKG).equals("未安装"), false);
        addInfoRow(card, "系统 NFC", nfcText,
                "未开启".equals(nfcText) || "无硬件".equals(nfcText), false);
        addInfoRow(card, "贴贴分享", nearText,
                "已关闭".equals(nearText) || "无法读取".equals(nearText), false);
        addInfoRow(card, "模块版本", moduleVersion(), false, true);
        return card;
    }

    private void addInfoRow(LinearLayout card, String label, String value,
                            boolean error, boolean last) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));

        TextView labelView = text(label, 14, pal.onSurfaceVariant, false);
        row.addView(labelView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView valueView = text(value, 13, error ? pal.error : pal.onSurface, false);
        valueView.setGravity(Gravity.END);
        valueView.setMaxWidth(dp(195));
        row.addView(valueView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addBlock(card, row, 0, 0);

        if (!last) {
            View divider = new View(this);
            divider.setBackgroundColor(withAlpha(pal.outlineVariant, 0.6f));
            addFixedHeight(card, divider, 1, 0, 0);
        }
    }

    private View buildGuideCard() {
        LinearLayout card = newCard(pal.surfaceContainer, 24, 20, 16);

        addBlock(card, text("全局接收", 14, pal.primary, true), 0, 6);
        TextView steps = text(STEPS_GLOBAL, 13, pal.onSurfaceVariant, false);
        steps.setLineSpacing(0, 1.2f);
        addBlock(card, steps, 0, 0);

        addBlock(card, text("K50 主动发送", 14, pal.onSurface, true), 16, 6);
        TextView send = text(NOTE_SEND, 13, pal.onSurfaceVariant, false);
        send.setLineSpacing(0, 1.2f);
        addBlock(card, send, 0, 0);

        addBlock(card, text("交通卡提示", 14, pal.onSurface, true), 16, 6);
        TextView tsm = text(NOTE_TSM, 13, pal.onSurfaceVariant, false);
        tsm.setLineSpacing(0, 1.2f);
        addBlock(card, tsm, 0, 0);
        return card;
    }

    private void addActions(LinearLayout root) {
        View lsposed = actionButton("打开 LSPosed 管理器", R.drawable.ic_extension, STYLE_FILLED);
        lsposed.setOnClickListener(v -> openLsposed());
        addFixedHeight(root, lsposed, 48, 4, 0);

        View settings = actionButton("系统设置", R.drawable.ic_settings, STYLE_TONAL);
        settings.setOnClickListener(v -> openSystemSettings());
        addFixedHeight(root, settings, 48, 8, 0);

        View reader = actionButton("接收监听页（调试）", R.drawable.ic_share, STYLE_OUTLINED);
        reader.setOnClickListener(v -> openReader());
        addFixedHeight(root, reader, 48, 8, 0);

        View copy = actionButton("复制使用说明", R.drawable.ic_copy, STYLE_TEXT);
        copy.setOnClickListener(v -> copyGuide());
        addFixedHeight(root, copy, 48, 8, 0);
    }

    private View buildFooterNote() {
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView note = text("小米互传 / Mi Connect / MiLink 更新后钩子可能失效。",
                11, pal.onSurfaceVariant, false);
        note.setGravity(Gravity.CENTER);
        footer.addView(note);

        String colorMode = pal.dynamic ? "Material You" : "经典 M3";
        TextView meta = text("Material 3 · " + colorMode + " · 模块 " + moduleVersion(),
                11, pal.onSurfaceVariant, false);
        meta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(5);
        footer.addView(meta, mp);
        return footer;
    }

    private LinearLayout segmentedControl(String[] labels, int selected,
                                          final SegmentListener listener) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(filledShape(pal.surfaceContainerHighest, 24));
        track.setPadding(dp(4), dp(4), dp(4), dp(4));

        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean isSelected = i == selected;
            Button button = new Button(this);
            button.setText(labels[i]);
            button.setAllCaps(false);
            button.setTextSize(13);
            button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            button.setIncludeFontPadding(false);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setPadding(0, 0, 0, 0);
            button.setStateListAnimator(null);
            button.setGravity(Gravity.CENTER);
            button.setSingleLine(true);
            button.setTextColor(isSelected ? pal.onSecondaryContainer : pal.onSurface);
            if (isSelected) {
                button.setBackground(rippleFilled(
                        pal.secondaryContainer,
                        withAlpha(pal.onSecondaryContainer, 0.18f), 20));
            } else {
                button.setBackground(rippleTransparent(
                        withAlpha(pal.onSurface, 0.12f), 20));
            }
            button.setSelected(isSelected);
            button.setContentDescription(labels[i] + (isSelected ? "，已选中" : ""));
            button.setOnClickListener(v -> listener.onSelected(index));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            track.addView(button, lp);
        }
        return track;
    }

    private View actionButton(String label, int iconRes, int style) {
        int bg = Color.TRANSPARENT;
        int fg;
        int iconTint;
        int rippleColor;
        boolean outlined = false;

        if (style == STYLE_FILLED) {
            bg = pal.primary;
            fg = pal.onPrimary;
            iconTint = pal.onPrimary;
            rippleColor = withAlpha(pal.onPrimary, 0.2f);
        } else if (style == STYLE_TONAL) {
            bg = pal.secondaryContainer;
            fg = pal.onSecondaryContainer;
            iconTint = pal.onSecondaryContainer;
            rippleColor = withAlpha(pal.onSecondaryContainer, 0.18f);
        } else if (style == STYLE_OUTLINED) {
            fg = pal.primary;
            iconTint = pal.primary;
            rippleColor = withAlpha(pal.primary, 0.12f);
            outlined = true;
        } else {
            fg = pal.primary;
            iconTint = pal.primary;
            rippleColor = withAlpha(pal.primary, 0.1f);
        }

        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER);
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription(label);
        button.setPadding(dp(16), 0, dp(16), 0);
        if (outlined) {
            button.setBackground(rippleOutlined(
                    Color.TRANSPARENT, pal.outline, rippleColor, 24));
        } else if (style == STYLE_TEXT) {
            button.setBackground(rippleTransparent(rippleColor, 24));
        } else {
            button.setBackground(rippleFilled(bg, rippleColor, 24));
        }

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setImageTintList(ColorStateList.valueOf(iconTint));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(18), dp(18));
        ip.rightMargin = dp(8);
        button.addView(icon, ip);
        button.addView(text(label, 14, fg, true));
        return button;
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

    private LinearLayout newCard(int color, int radiusDp, int padHDp, int padVDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(filledShape(color, radiusDp));
        card.setPadding(dp(padHDp), dp(padVDp), dp(padHDp), dp(padVDp));
        return card;
    }

    private void addSectionHeader(LinearLayout root, int iconRes, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        if (iconRes != 0) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(pal.primary));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(20), dp(20));
            ip.rightMargin = dp(8);
            row.addView(icon, ip);
        }
        row.addView(text(title, 16, pal.onSurface, true));
        addBlock(root, row, 26, 10);
    }

    private void addBlock(LinearLayout parent, View child, int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        parent.addView(child, lp);
    }

    private void addFixedHeight(LinearLayout parent, View child, int heightDp,
                                int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        parent.addView(child, lp);
    }

    private GradientDrawable filledShape(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private GradientDrawable outlinedShape(int fill, int strokeColor, int strokeDp,
                                           int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setStroke(dp(strokeDp), strokeColor);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private RippleDrawable rippleFilled(int color, int rippleColor, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                filledShape(color, radiusDp), filledShape(Color.WHITE, radiusDp));
    }

    private RippleDrawable rippleOutlined(int fill, int strokeColor, int rippleColor,
                                          int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                outlinedShape(fill, strokeColor, 1, radiusDp),
                filledShape(Color.WHITE, radiusDp));
    }

    private RippleDrawable rippleTransparent(int rippleColor, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null,
                filledShape(Color.WHITE, radiusDp));
    }

    private int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String pkgVersion(String pkg) {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "未安装";
        }
    }

    private String moduleVersion() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "未知";
        }
    }

    private int nearShareValue() {
        try {
            return Settings.System.getInt(getContentResolver(), "mishare_near_share", -1);
        } catch (Throwable t) {
            return -2;
        }
    }

    private String nearShareState() {
        int value = nearShareValue();
        if (value == 1) return "已开启";
        if (value == 0) return "已关闭";
        if (value == -1) return "默认开启";
        return "无法读取";
    }

    private String nfcState() {
        try {
            NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
            if (nfc == null) return "无硬件";
            return nfc.isEnabled() ? "已开启" : "未开启";
        } catch (Throwable t) {
            return "无法读取";
        }
    }

    private void openLsposed() {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(LSPOSED_PKG);
            if (intent == null) {
                toast("未安装 LSPosed 管理器");
            } else {
                startActivity(intent);
            }
        } catch (Throwable t) {
            toast("无法打开 LSPosed：" + t.getClass().getSimpleName());
        }
    }

    private void openSystemSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        } catch (Throwable t) {
            toast("无法打开系统设置：" + t.getClass().getSimpleName());
        }
    }

    private void openReader() {
        try {
            startActivity(new Intent(this, TapShareReaderActivity.class));
        } catch (Throwable t) {
            toast("无法打开接收页：" + t.getClass().getSimpleName());
        }
    }

    private String buildGuideText() {
        return "全局接收\n" + STEPS_GLOBAL
                + "\n\nK50 主动发送\n" + NOTE_SEND
                + "\n\n交通卡提示\n" + NOTE_TSM;
    }

    private void copyGuide() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                toast("剪贴板不可用");
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("OS2贴贴分享步骤", buildGuideText()));
            toast("使用说明已复制");
        } catch (Throwable t) {
            toast("复制失败：" + t.getClass().getSimpleName());
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
