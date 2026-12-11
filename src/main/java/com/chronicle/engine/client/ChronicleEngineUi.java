package com.chronicle.engine.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Shared visual language for Chronicle Engine screens and overlays. */
public final class ChronicleEngineUi {
    public static final int GOLD = 0xE3B880;
    public static final int BLUE = 0x9DC9E1;
    public static final int GREEN = 0x9CDACC;
    public static final int TEXT = 0xF2F6F5;
    public static final int MUTED = 0xB6CFDA;

    private ChronicleEngineUi() {
    }

    public static float openProgress(long openedAt, float durationMillis) {
        return easeOutCubic(Mth.clamp((System.currentTimeMillis() - openedAt) / durationMillis, 0.0F, 1.0F));
    }

    public static float stagger(long openedAt, int order, long delayMillis, float durationMillis) {
        long elapsed = System.currentTimeMillis() - openedAt - order * delayMillis;
        return easeOutCubic(Mth.clamp(elapsed / durationMillis, 0.0F, 1.0F));
    }

    public static float pulse(float speed) {
        return 0.5F + 0.5F * (float) Math.sin(System.currentTimeMillis() / 1000.0 * speed);
    }

    public static float easeOutCubic(float value) {
        float inverse = 1.0F - Mth.clamp(value, 0.0F, 1.0F);
        return 1.0F - inverse * inverse * inverse;
    }

    public static int argb(int alpha, int rgb) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    public static void renderBackdrop(GuiGraphics graphics, int width, int height, float progress) {
        graphics.fillGradient(0, 0, width, height, argb((int)(178 * progress), 0x090714),
                argb((int)(205 * progress), 0x283658));
        graphics.fillGradient(0, height / 2, width, height, 0, argb((int)(205 * progress), 0x080815));
    }

    public static void renderFrame(GuiGraphics g, int l, int t, int r, int b, int headerHeight, float p) {
        renderFrame(g, l, t, r, b, headerHeight, p, 1.0F);
    }

    public static void renderFrame(GuiGraphics g, int l, int t, int r, int b, int headerHeight, float p, float opacity) {
        float backdrop = p * opacity;
        int glow = t + (b - t) * 2 / 5;
        g.fillGradient(l, t, r, glow, argb((int)(214 * backdrop), 0x121C36), argb((int)(190 * backdrop), 0x2F4069));
        g.fillGradient(l, glow, r, b, argb((int)(190 * backdrop), 0x2F4069), argb((int)(230 * backdrop), 0x0B132A));
        g.renderOutline(l, t, r - l, b - t, argb((int)(138 * p), 0x6A83A8));
        if (headerHeight > 0) {
            g.fillGradient(l, t, r, t + headerHeight, argb((int)(185 * backdrop), 0x40547C), argb((int)(170 * backdrop), 0x233053));
            g.fill(l, t + headerHeight, r, t + headerHeight + 1, argb((int)(156 * p), 0x879EBD));
            g.fill(l, t + headerHeight, l + (int)((r - l) * .18F * p), t + headerHeight + 1, argb(224, GOLD));
        }
        g.fill(l, t, l + 2, t + Math.max(headerHeight, 9), argb((int)(231 * p), GOLD));
        for (int i = 0; i < 3; i++) {
            int x = r - 15 + 4 * i;
            g.fill(x, b - 3, x + 2, b - 2, argb((int)((80 + i * 55) * p), BLUE));
        }
    }

    public static int groupBar(GuiGraphics g, int left, int y, int right, int height, int color, boolean selected) {
        int brightness = (color >> 16) * 3 + ((color >> 8) & 255) * 6 + (color & 255);
        int ink = selected && brightness >= 1460 ? 0x10182E : TEXT;
        g.fill(left, y, right, y + height, argb(selected ? 238 : 92, color));
        g.fill(left, y, left + 3, y + height, argb(255, color));
        int cx = left + 10, cy = y + height / 2;
        g.renderOutline(cx - 4, cy - 4, 9, 9, argb(240, ink));
        for (int i = -2; i <= 2; i++) {
            g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, argb(245, ink));
            g.fill(cx + i, cy - i, cx + i + 1, cy - i + 1, argb(245, ink));
        }
        return ink;
    }

    public static void row(GuiGraphics g, int l, int t, int r, int b, boolean selected, boolean hover, int color, float p) {
        g.fillGradient(l, t, r, b, argb((int)(205 * p), selected ? 0x5C6996 : hover ? 0x435981 : 0x253452),
                argb((int)(185 * p), selected ? 0x354370 : hover ? 0x2D4068 : 0x15213A));
        g.fill(l, t, l + (selected ? 2 : 1), b, argb((int)((selected || hover ? 255 : 94) * p), color));
        if (hover) renderHoverGlow(g, l, t, r, b, p, color);
    }

    public static void renderHoverGlow(GuiGraphics g, int l, int t, int r, int b, float p, int color) {
        g.renderOutline(l, t, r - l, b - t, argb((int)((128 + pulse(3.5F) * 55) * p), color));
    }

    public static void renderPulseMarker(GuiGraphics g, int x, int y, float p, int color) {
        g.renderOutline(x - 3, y - 3, 7, 7, argb((int)((125 + pulse(3) * 106) * p), color));
        g.fill(x - 1, y - 1, x + 2, y + 2, argb((int)(235 * p), color));
    }

    public static void scrollbar(GuiGraphics g, int x, int y, int height, int content, int offset, int color) {
        if (height <= 0 || content <= height) return;
        int thumb = Math.min(height, Math.max(8, height * height / content));
        int top = y + (height - thumb) * Mth.clamp(offset, 0, content - height) / (content - height);
        g.fill(x, y, x + 1, y + height, 0x556A83A8);
        g.fill(x, top, x + 2, top + thumb, argb(228, color));
    }
}
