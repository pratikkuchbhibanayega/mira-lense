package com.mira.tester.audit;

/**
 * Comparing two small patches of the screen, on the phone, without sending anything anywhere.
 *
 * Some of what an app does is only visible: a chosen card turns blue, a button goes from grey to orange. His
 * app does not report either of those to the accessibility tree - the element list is identical before and
 * after - so the only honest evidence that a tap landed is that the pixels moved.
 *
 * Everything here is local: a small crop, averaged down to a grid, compared cell by cell. Nothing leaves the
 * device and no model is involved.
 */
public final class Pixels {

    private Pixels() {
    }

    /**
     * A patch of the screen as a coarse grid of average colours, {cols x rows} values packed as 0xRRGGBB.
     *
     * Averaging is what makes this cheap and stable: a grid of a few dozen cells is enough to see a card change
     * colour, and small rendering noise does not move an average far.
     */
    public static int[] sample(int[] argb, int w, int h, int cols, int rows) {
        if (argb == null || w <= 0 || h <= 0 || cols <= 0 || rows <= 0) return null;
        int[] out = new int[cols * rows];
        for (int cy = 0; cy < rows; cy++) {
            int y0 = (int) ((long) h * cy / rows), y1 = (int) ((long) h * (cy + 1) / rows);
            for (int cx = 0; cx < cols; cx++) {
                int x0 = (int) ((long) w * cx / cols), x1 = (int) ((long) w * (cx + 1) / cols);
                long r = 0, g = 0, b = 0;
                int n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = argb[y * w + x];
                        r += (p >> 16) & 0xff;
                        g += (p >> 8) & 0xff;
                        b += p & 0xff;
                        n++;
                    }
                }
                if (n == 0) {
                    out[cy * cols + cx] = 0;
                    continue;
                }
                out[cy * cols + cx] = (int) ((r / n) << 16 | (g / n) << 8 | (b / n));
            }
        }
        return out;
    }

    /**
     * True when enough cells moved by more than {@code tolerance} on any channel.
     *
     * One cell changing is noise - a cursor blinking, a ripple. A few cells changing together is a card turning
     * blue or a button changing colour.
     */
    public static boolean changed(int[] a, int[] b, int tolerance, int cells) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return false;
        int moved = 0;
        for (int i = 0; i < a.length; i++) {
            int p = a[i], q = b[i];
            int dr = Math.abs(((p >> 16) & 0xff) - ((q >> 16) & 0xff));
            int dg = Math.abs(((p >> 8) & 0xff) - ((q >> 8) & 0xff));
            int db = Math.abs((p & 0xff) - (q & 0xff));
            if (Math.max(dr, Math.max(dg, db)) > tolerance) moved++;
        }
        return moved >= Math.max(1, cells);
    }

    /**
     * True when a patch has almost no colour in it: greys, whites and blacks.
     *
     * A control that is not usable yet is drawn greyed out; one that is usable is drawn in the app's own colour.
     * Telling those apart is a colour difference of tens of levels, so it needs no more than this.
     */
    public static boolean colourless(int[] grid) {
        if (grid == null || grid.length == 0) return false;
        long spread = 0;
        int n = 0;
        for (int p : grid) {
            int r = (p >> 16) & 0xff, g = (p >> 8) & 0xff, b = p & 0xff;
            int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
            spread += hi - lo;
            n++;
        }
        return n > 0 && spread / n < 18;
    }
}
