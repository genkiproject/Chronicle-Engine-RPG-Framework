package com.chronicle.engine.client;

public final class ChronicleEngineDialogueLayoutChecks {
    public static void main(String[] args) {
        System.out.println("Dialogue layout checks passed: " + runChecks());
    }

    public static int runChecks() {
        int checks = 0;
        int[][] sizes = {{480, 270}, {480, 259}, {320, 180}, {426, 240}, {640, 360}, {960, 540},
                {1920, 1080}, {2560, 1440}, {3440, 1440}, {320, 320}, {853, 480}};
        for (int[] size : sizes) {
            ChronicleEngineDialogueLayout layout = ChronicleEngineDialogueLayout.forSize(size[0], size[1]);
            require(layout.choices().left() > size[0] * 0.45, "choices remain right aligned"); checks++;
            require(layout.choices().bottom() < layout.speakerY(), "choices do not cover speaker"); checks++;
            require(layout.body().top() > layout.speakerY(), "body below speaker"); checks++;
            require(layout.body().bottom() < size[1], "body fits"); checks++;
            require(layout.body().right() < size[0], "body right fits"); checks++;
            require(layout.choices().right() < size[0], "choice right fits"); checks++;
            require(layout.body().height() >= layout.lineHeight() * 2, "two text lines always fit"); checks++;
            require(layout.choices().height() > 0 && layout.choices().width() > 0, "positive choice viewport"); checks++;
            require(layout.choices().contains(layout.choices().left(), layout.choices().top()), "top-left hit"); checks++;
            require(!layout.choices().contains(layout.choices().right(), layout.choices().bottom()), "half-open bottom-right"); checks++;
            require(!layout.choices().contains(layout.choices().left() - 1, layout.choices().top()), "outside does not hit"); checks++;
        }
        ChronicleEngineDialogueLayout normal = ChronicleEngineDialogueLayout.forSize(480, 270);
        require(normal.scale() == 1.0F, "1920x1080 GUI4 base font scale"); checks++;
        require(normal.speakerX() >= 24 && normal.speakerX() <= 32, "reference speaker margin"); checks++;
        require(normal.speakerY() >= 175 && normal.speakerY() <= 182, "reference speaker height"); checks++;
        return checks;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
