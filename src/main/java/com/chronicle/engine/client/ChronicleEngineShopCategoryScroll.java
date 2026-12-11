package com.chronicle.engine.client;

/** Row-based category scrolling, shared by rendering and input without changing GUI scale. */
public final class ChronicleEngineShopCategoryScroll {
    private ChronicleEngineShopCategoryScroll() {
    }

    public record Layout(int left, int top, int right, int bottom, int rowHeight, int count) {
        public int visibleRows() {
            return Math.max(0, (bottom - top) / Math.max(1, rowHeight));
        }

        public int maxScroll() {
            return Math.max(0, count - visibleRows());
        }

        public int clamp(int scroll) {
            return Math.max(0, Math.min(maxScroll(), scroll));
        }

        public boolean hasScrollbar() {
            return visibleRows() > 0 && maxScroll() > 0;
        }

        public int keepVisible(int scroll, int selectedIndex) {
            if (selectedIndex < 0 || selectedIndex >= count || visibleRows() == 0) {
                return clamp(scroll);
            }
            if (selectedIndex < scroll) {
                return clamp(selectedIndex);
            }
            return clamp(Math.max(scroll, selectedIndex - visibleRows() + 1));
        }

        public boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }

        public int trackLeft() {
            return right - 6;
        }

        public int trackHeight() {
            return Math.max(0, visibleRows() * rowHeight - 5);
        }

        public int thumbHeight() {
            if (!hasScrollbar()) {
                return trackHeight();
            }
            return Math.min(trackHeight(), Math.max(12, trackHeight() * visibleRows() / count));
        }

        public int thumbTop(int scroll) {
            int travel = trackHeight() - thumbHeight();
            return top + (maxScroll() == 0 ? 0 : (int) Math.round(travel * (double) clamp(scroll) / maxScroll()));
        }

        public int scrollAtThumbTop(double y) {
            int travel = trackHeight() - thumbHeight();
            return travel <= 0 ? 0 : clamp((int) Math.round((y - top) * maxScroll() / travel));
        }

        public boolean overTrack(double x, double y) {
            return hasScrollbar() && x >= trackLeft() - 2 && x < right
                    && y >= top && y < top + trackHeight();
        }
    }
}
