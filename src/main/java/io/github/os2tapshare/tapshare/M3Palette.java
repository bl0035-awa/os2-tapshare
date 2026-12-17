package io.github.os2tapshare.tapshare;

import android.content.Context;
import android.content.res.Resources;
import android.os.Build;

/**
 * Material 3 color roles.
 *
 * Classic mode uses the canonical M3 baseline palette. Dynamic mode overlays
 * Android 12+ Material You role colors (system_*_light/dark) when available,
 * falling back to the baseline per role.
 */
final class M3Palette {

    final boolean dark;
    final boolean dynamic;

    int primary;
    int onPrimary;
    int primaryContainer;
    int onPrimaryContainer;
    int secondary;
    int onSecondary;
    int secondaryContainer;
    int onSecondaryContainer;
    int tertiary;
    int onTertiary;
    int tertiaryContainer;
    int onTertiaryContainer;
    int error;
    int onError;
    int errorContainer;
    int onErrorContainer;
    int surface;
    int onSurface;
    int surfaceVariant;
    int onSurfaceVariant;
    int outline;
    int outlineVariant;
    int surfaceContainerLowest;
    int surfaceContainerLow;
    int surfaceContainer;
    int surfaceContainerHigh;
    int surfaceContainerHighest;

    private M3Palette(boolean dark, boolean dynamic) {
        this.dark = dark;
        this.dynamic = dynamic;
    }

    static M3Palette resolve(Context context, boolean dark, boolean dynamic) {
        boolean useDynamic = dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        M3Palette palette = new M3Palette(dark, useDynamic);
        palette.applyBaseline();
        if (useDynamic) {
            palette.applySystemRoles(context);
        }
        return palette;
    }

    private void applyBaseline() {
        if (dark) {
            primary = 0xFFD0BCFF;
            onPrimary = 0xFF381E72;
            primaryContainer = 0xFF4F378B;
            onPrimaryContainer = 0xFFEADDFF;
            secondary = 0xFFCCC2DC;
            onSecondary = 0xFF332D41;
            secondaryContainer = 0xFF4A4458;
            onSecondaryContainer = 0xFFE8DEF8;
            tertiary = 0xFFEFB8C8;
            onTertiary = 0xFF492532;
            tertiaryContainer = 0xFF633B48;
            onTertiaryContainer = 0xFFFFD8E4;
            error = 0xFFF2B8B5;
            onError = 0xFF601410;
            errorContainer = 0xFF8C1D18;
            onErrorContainer = 0xFFF9DEDC;
            surface = 0xFF141218;
            onSurface = 0xFFE6E0E9;
            surfaceVariant = 0xFF49454F;
            onSurfaceVariant = 0xFFCAC4D0;
            outline = 0xFF938F99;
            outlineVariant = 0xFF49454F;
            surfaceContainerLowest = 0xFF0F0D13;
            surfaceContainerLow = 0xFF1D1B20;
            surfaceContainer = 0xFF211F26;
            surfaceContainerHigh = 0xFF2B2930;
            surfaceContainerHighest = 0xFF36343B;
        } else {
            primary = 0xFF6750A4;
            onPrimary = 0xFFFFFFFF;
            primaryContainer = 0xFFEADDFF;
            onPrimaryContainer = 0xFF21005D;
            secondary = 0xFF625B71;
            onSecondary = 0xFFFFFFFF;
            secondaryContainer = 0xFFE8DEF8;
            onSecondaryContainer = 0xFF1D192B;
            tertiary = 0xFF7D5260;
            onTertiary = 0xFFFFFFFF;
            tertiaryContainer = 0xFFFFD8E4;
            onTertiaryContainer = 0xFF31111D;
            error = 0xFFB3261E;
            onError = 0xFFFFFFFF;
            errorContainer = 0xFFF9DEDC;
            onErrorContainer = 0xFF410E0B;
            surface = 0xFFFEF7FF;
            onSurface = 0xFF1D1B20;
            surfaceVariant = 0xFFE7E0EC;
            onSurfaceVariant = 0xFF49454F;
            outline = 0xFF79747E;
            outlineVariant = 0xFFCAC4D0;
            surfaceContainerLowest = 0xFFFFFFFF;
            surfaceContainerLow = 0xFFF7F2FA;
            surfaceContainer = 0xFFF3EDF7;
            surfaceContainerHigh = 0xFFECE6F0;
            surfaceContainerHighest = 0xFFE6E0E9;
        }
    }

    private void applySystemRoles(Context context) {
        primary = role(context, "primary", primary);
        onPrimary = role(context, "on_primary", onPrimary);
        primaryContainer = role(context, "primary_container", primaryContainer);
        onPrimaryContainer = role(context, "on_primary_container", onPrimaryContainer);
        secondary = role(context, "secondary", secondary);
        onSecondary = role(context, "on_secondary", onSecondary);
        secondaryContainer = role(context, "secondary_container", secondaryContainer);
        onSecondaryContainer = role(context, "on_secondary_container", onSecondaryContainer);
        tertiary = role(context, "tertiary", tertiary);
        onTertiary = role(context, "on_tertiary", onTertiary);
        tertiaryContainer = role(context, "tertiary_container", tertiaryContainer);
        onTertiaryContainer = role(context, "on_tertiary_container", onTertiaryContainer);
        error = role(context, "error", error);
        onError = role(context, "on_error", onError);
        errorContainer = role(context, "error_container", errorContainer);
        onErrorContainer = role(context, "on_error_container", onErrorContainer);
        surface = role(context, "surface", surface);
        onSurface = role(context, "on_surface", onSurface);
        surfaceVariant = role(context, "surface_variant", surfaceVariant);
        onSurfaceVariant = role(context, "on_surface_variant", onSurfaceVariant);
        outline = role(context, "outline", outline);
        outlineVariant = role(context, "outline_variant", outlineVariant);
        surfaceContainerLowest = role(context, "surface_container_lowest", surfaceContainerLowest);
        surfaceContainerLow = role(context, "surface_container_low", surfaceContainerLow);
        surfaceContainer = role(context, "surface_container", surfaceContainer);
        surfaceContainerHigh = role(context, "surface_container_high", surfaceContainerHigh);
        surfaceContainerHighest = role(context, "surface_container_highest", surfaceContainerHighest);
    }

    private int role(Context context, String role, int fallback) {
        try {
            Resources resources = context.getResources();
            String name = "system_" + role + (dark ? "_dark" : "_light");
            int id = resources.getIdentifier(name, "color", "android");
            if (id == 0) {
                return fallback;
            }
            return resources.getColor(id, context.getTheme());
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
