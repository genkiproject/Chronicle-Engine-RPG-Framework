package com.chronicle.engine.client;

/** Pure geometry regression; no game process or client-only Minecraft classes needed. */
public final class ChronicleEngineShopCategoryScrollChecks {
    private static int checks;

    public static void main(String[] args) {
        System.out.println("CERF shop category checks passed: " + runChecks());
    }

    public static int runChecks() {
        checks = 0;
        // GUI coordinates, including the requested 1920 x 1080 at 4x.
        for (int[] size : new int[][]{{480, 270}, {480, 254}, {320, 180}, {640, 360}, {960, 540}}) {
            int width = size[0], height = size[1];
            int panelWidth = Math.min(820, width - 20), panelHeight = Math.min(500, height - 20);
            int left = (width - panelWidth) / 2;
            int top = (height - panelHeight) / 2;
            int categoryWidth = Math.max(88, Math.min(132, panelWidth / 4));
            int rowHeight = height <= 340 || width <= 560 ? 23 : 28;
            for (int count : new int[]{0, 1, 3, 7, 8, 12, 30, 60}) {
                var layout = new ChronicleEngineShopCategoryScroll.Layout(
                        left + 10, top + 40, left + categoryWidth - 5, top + panelHeight - 30, rowHeight, count);
                check(layout.visibleRows() > 0, "usable viewport " + width + "x" + height);
                check(layout.hasScrollbar() == (count > layout.visibleRows()), "overflow-only scrollbar");
                check(layout.clamp(-99) == 0, "upper bound clamp");
                check(layout.clamp(9999) == layout.maxScroll(), "lower bound clamp");
                check(layout.contains(layout.left(), layout.top()), "top-left inside viewport");
                check(!layout.contains(layout.right(), layout.top()), "right edge is not clickable");
                check(!layout.contains(layout.left(), layout.bottom()), "bottom edge is not clickable");
                check(!layout.overTrack(layout.trackLeft(), layout.top() - 1), "header is not scrollbar");
                if (layout.hasScrollbar()) {
                    check(layout.thumbTop(0) == layout.top(), "first thumb at top");
                    check(layout.thumbTop(layout.maxScroll()) + layout.thumbHeight() == layout.top() + layout.trackHeight(), "last thumb at bottom");
                    check(layout.scrollAtThumbTop(-1000) == 0, "drag beyond top clamps");
                    check(layout.scrollAtThumbTop(10000) == layout.maxScroll(), "drag beyond bottom clamps");
                    check(layout.overTrack(layout.trackLeft(), layout.top()), "track click accepted");
                    check(!layout.overTrack(layout.right(), layout.top()), "track right edge excluded");
                } else {
                    check(!layout.overTrack(layout.trackLeft(), layout.top()), "no phantom scrollbar");
                }
                for (int selected = 0; selected < count; selected++) {
                    int offset = layout.keepVisible(0, selected);
                    check(selected >= offset && selected < offset + layout.visibleRows(), "new selection visible");
                    int reverseOffset = layout.keepVisible(layout.maxScroll(), selected);
                    check(selected >= reverseOffset && selected < reverseOffset + layout.visibleRows(), "selection visible after refresh/resize");
                    check(offset >= 0 && offset <= layout.maxScroll(), "selection clamp");
                }
                int lastOffset = -1;
                for (int y = layout.top() - 5; y <= layout.top() + layout.trackHeight() + 5; y++) {
                    int offset = layout.scrollAtThumbTop(y);
                    check(offset >= lastOffset, "drag monotonic");
                    check(offset >= 0 && offset <= layout.maxScroll(), "drag in bounds");
                    lastOffset = offset;
                }
            }
        }
        return checks;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
