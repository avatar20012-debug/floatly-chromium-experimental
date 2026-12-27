package com.pally.floatinginst;

/**
 * Pure-Java window geometry calculations (no Android dependencies so it runs on JVM unit tests).
 */
public final class WindowGeometry {

    public static final float INIT_WIDTH_RATIO = 0.75f;
    public static final float INIT_HEIGHT_RATIO = 834f / 1600f; // ~52% (834 on 1600px height)
    public static final float INIT_X_RATIO = 31f / 720f;        // ~4.3% (31 on 720px width)
    public static final float INIT_Y_RATIO = 73f / 1600f;       // ~4.56% (73 on 1600px height)
    public static final float CASCADE_STEP_DP = 28f;
    public static final float MIN_SIZE_DP = 150f;
    public static final float MAX_HEIGHT_RATIO = 0.95f;
    public static final float COMPACT_HEADER_WIDTH_DP = 240f;

    private WindowGeometry() {
    }

    public static final class Rect {
        public final int x;
        public final int y;
        public final int width;
        public final int height;

        public Rect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        @Override
        public String toString() {
            return "Rect(" + x + "," + y + " " + width + "x" + height + ")";
        }
    }

    public static int dpToPx(float dp, float density) {
        float safeDensity = density > 0f ? density : 1f;
        return Math.round(dp * safeDensity);
    }

    public static int minWindowPx(float density) {
        return Math.max(1, dpToPx(MIN_SIZE_DP, density));
    }

    public static int maxWindowHeight(int screenHeight) {
        return Math.max(1, Math.round(Math.max(1, screenHeight) * MAX_HEIGHT_RATIO));
    }

    public static boolean shouldHideHeaderText(int windowWidthPx, float density) {
        return windowWidthPx < dpToPx(COMPACT_HEADER_WIDTH_DP, density);
    }

    /**
     * Computes initial or cascaded window bounds guaranteed to stay completely inside the screen
     * with non-negative coordinates, even on very small screens.
     */
    public static Rect cascade(int screenWidth, int screenHeight, float density, int index) {
        int sw = Math.max(1, screenWidth);
        int sh = Math.max(1, screenHeight);
        float safeDensity = density > 0f ? density : 1f;

        int minPx = minWindowPx(safeDensity);
        int maxH = maxWindowHeight(sh);

        int rawW = Math.round(sw * INIT_WIDTH_RATIO);
        int rawH = Math.round(sh * INIT_HEIGHT_RATIO);

        int w = Math.min(sw, Math.max(Math.min(minPx, sw), rawW));
        int h = Math.min(maxH, Math.max(Math.min(minPx, maxH), rawH));
        h = Math.min(sh, h);

        int maxX = Math.max(0, sw - w);
        int maxY = Math.max(0, sh - h);

        int baseX = clamp(Math.round(sw * INIT_X_RATIO), 0, maxX);
        int baseY = clamp(Math.round(sh * INIT_Y_RATIO), 0, maxY);

        int step = Math.max(1, dpToPx(CASCADE_STEP_DP, safeDensity));

        int stepsX = (maxX > baseX) ? ((maxX - baseX) / step) + 1 : 1;
        int stepsY = (maxY > baseY) ? ((maxY - baseY) / step) + 1 : 1;
        int cycle = Math.max(1, Math.min(stepsX, stepsY));

        int k = Math.floorMod(index, cycle);
        int x = clamp(baseX + k * step, 0, maxX);
        int y = clamp(baseY + k * step, 0, maxY);

        return new Rect(x, y, w, h);
    }

    /**
     * Clamps a dragged position so the window never leaves the top of the screen
     * and stays grabbable horizontally and vertically.
     */
    public static Rect clampMove(int x, int y, int width, int height,
                                 int screenWidth, int screenHeight, float density) {
        int sw = Math.max(1, screenWidth);
        int sh = Math.max(1, screenHeight);
        int visibleMargin = Math.min(dpToPx(48f, density), Math.max(1, Math.min(width, sw)));
        int minX = -(width - visibleMargin);
        int maxX = Math.max(0, sw - visibleMargin);
        int titleH = Math.min(dpToPx(42f, density), sh);
        int maxY = Math.max(0, sh - titleH);

        int cx = clamp(x, minX, maxX);
        int cy = clamp(y, 0, maxY);
        return new Rect(cx, cy, width, height);
    }

    /**
     * Clamps resized dimensions to [150dp, screenWidth] x [150dp, 95% screenHeight]
     * and keeps the window inside screen bounds.
     */
    public static Rect clampResize(int x, int y, int requestedWidth, int requestedHeight,
                                   int screenWidth, int screenHeight, float density) {
        int sw = Math.max(1, screenWidth);
        int sh = Math.max(1, screenHeight);
        int minPx = minWindowPx(density);
        int maxW = sw;
        int maxH = Math.min(sh, maxWindowHeight(sh));

        int effectiveMinW = Math.min(minPx, maxW);
        int effectiveMinH = Math.min(minPx, maxH);

        int w = clamp(requestedWidth, effectiveMinW, maxW);
        int h = clamp(requestedHeight, effectiveMinH, maxH);

        int cx = clamp(x, 0, Math.max(0, sw - w));
        int cy = clamp(y, 0, Math.max(0, sh - h));
        return new Rect(cx, cy, w, h);
    }

    /**
     * Clamps a restored session window so it fits cleanly inside the current screen.
     */
    public static Rect clampRestored(int x, int y, int width, int height,
                                     int screenWidth, int screenHeight, float density) {
        return clampResize(x, y, width, height, screenWidth, screenHeight, density);
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
