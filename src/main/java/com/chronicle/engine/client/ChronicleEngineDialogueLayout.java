package com.chronicle.engine.client;

/** GUI-space geometry shared by rendering and hit testing; independent from Minecraft for regression checks. */
public record ChronicleEngineDialogueLayout(float scale, int speakerX, int speakerY, Rect body, Rect choices,
                                            int lineHeight, int choiceGap) {
    public static ChronicleEngineDialogueLayout forSize(int width, int height) {
        float scale = Math.max(0.65F, Math.min(4.0F, Math.min(width / 480.0F, height / 270.0F)));
        int margin = Math.max(8, Math.round(width * 0.058F));
        int speakerY = Math.round(height * 0.66F);
        int bodyTop = speakerY + Math.max(10, Math.round(14 * scale));
        int bodyBottom = Math.max(bodyTop + 10, height - Math.max(8, Math.round(height * 0.11F)));
        Rect body = new Rect(margin + Math.round(6 * scale), bodyTop, width - margin, bodyBottom);
        Rect choices = new Rect(Math.round(width * 0.474F), Math.round(height * 0.16F),
                width - Math.max(10, Math.round(margin * 0.48F)), Math.round(height * 0.55F));
        return new ChronicleEngineDialogueLayout(scale, margin, speakerY, body, choices,
                Math.max(8, Math.round(11 * scale)), Math.max(3, Math.round(5 * scale)));
    }

    public record Rect(int left, int top, int right, int bottom) {
        public int width() { return right - left; }
        public int height() { return bottom - top; }
        public boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }
}
