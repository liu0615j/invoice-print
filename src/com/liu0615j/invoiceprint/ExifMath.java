package com.liu0615j.invoiceprint;

/**
 * Pure EXIF orientation math (values 1-8), no Android imports so the
 * desktop tests can verify it. The transform maps stored image
 * coordinates to display coordinates: (x, y) -> (a*x + b*y, c*x + d*y)
 * in image space (y pointing down). The caller adds a translation so
 * all corners land at non-negative coordinates.
 */
public final class ExifMath {

    private ExifMath() { }

    /** Returns {a, b, c, d} for an EXIF orientation value. */
    public static float[] matrixFor(int orientation) {
        switch (orientation) {
            case 2:  // flip horizontal
                return new float[]{-1, 0, 0, 1};
            case 3:  // rotate 180
                return new float[]{-1, 0, 0, -1};
            case 4:  // flip vertical
                return new float[]{1, 0, 0, -1};
            case 5:  // transpose (reflect over main diagonal)
                return new float[]{0, 1, 1, 0};
            case 6:  // rotate 90 clockwise
                return new float[]{0, -1, 1, 0};
            case 7:  // transverse (reflect over anti-diagonal)
                return new float[]{0, -1, -1, 0};
            case 8:  // rotate 270 clockwise
                return new float[]{0, 1, -1, 0};
            case 1:  // normal
            default: // unknown / undefined: treat as normal
                return new float[]{1, 0, 0, 1};
        }
    }

    /** True when the orientation swaps width and height (5, 6, 7, 8). */
    public static boolean swapsDims(int orientation) {
        return orientation >= 5 && orientation <= 8;
    }

    /** Display dimensions for a stored image of w x h. */
    public static int[] displayDims(int w, int h, int orientation) {
        return swapsDims(orientation) ? new int[]{h, w} : new int[]{w, h};
    }

    /**
     * Maps a stored point to display coordinates, translated so the
     * whole image fits in [0, displayW] x [0, displayH].
     * Returns {x, y} as doubles.
     */
    public static double[] mapPoint(double x, double y, int w, int h,
                                    int orientation) {
        float[] m = matrixFor(orientation);
        double[][] corners = {{0, 0}, {w, 0}, {0, h}, {w, h}};
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        for (double[] p : corners) {
            double cx = m[0] * p[0] + m[1] * p[1];
            double cy = m[2] * p[0] + m[3] * p[1];
            if (cx < minX) minX = cx;
            if (cy < minY) minY = cy;
        }
        double dx = m[0] * x + m[1] * y - minX;
        double dy = m[2] * x + m[3] * y - minY;
        return new double[]{dx, dy};
    }
}
