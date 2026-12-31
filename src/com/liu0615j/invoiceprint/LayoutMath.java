package com.liu0615j.invoiceprint;

/**
 * Pure A4 layout math for invoice photos. No Android imports so the
 * desktop test suite can exercise exactly the code the app ships.
 *
 * Page coordinates are in whatever unit the caller uses (preview pixels,
 * print pixels). Rects are double[]{x, y, width, height}.
 */
public final class LayoutMath {

    /** A4 portrait aspect: height / width = 297 / 210. */
    public static final double A4_RATIO = 297.0 / 210.0;

    /** Page margin as a fraction of page width. */
    public static final double MARGIN_FRAC = 0.035;
    /** Gap between cells as a fraction of page width. */
    public static final double GAP_FRAC = 0.025;

    private LayoutMath() { }

    public static int colsFor(int perPage) {
        return perPage == 4 ? 2 : 1;
    }

    public static int rowsFor(int perPage) {
        return perPage == 4 ? 2 : 2;
    }

    /** Number of A4 pages needed; 0 photos -> 0 pages. */
    public static int pageCount(int photoCount, int perPage) {
        if (photoCount <= 0) return 0;
        return (photoCount + perPage - 1) / perPage;
    }

    /**
     * Cell rect for the indexInPage-th photo on a page.
     * 2 per page: stacked top, bottom. 4 per page: reading order
     * top-left, top-right, bottom-left, bottom-right.
     */
    public static double[] cellRect(double pageW, double pageH,
                                    int perPage, int indexInPage) {
        int cols = colsFor(perPage);
        int rows = rowsFor(perPage);
        double margin = pageW * MARGIN_FRAC;
        double gap = pageW * GAP_FRAC;
        double contentW = pageW - margin * 2;
        double contentH = pageH - margin * 2;
        double cellW = (contentW - gap * (cols - 1)) / cols;
        double cellH = (contentH - gap * (rows - 1)) / rows;
        int col = indexInPage % cols;
        int row = indexInPage / cols;
        double x = margin + col * (cellW + gap);
        double y = margin + row * (cellH + gap);
        return new double[]{x, y, cellW, cellH};
    }

    /**
     * Largest rect with the image's aspect ratio that fits inside the
     * cell, centred. Never stretches: width/height ratio is preserved
     * for landscape, portrait and square images alike.
     */
    public static double[] fitRect(double[] cell, double imgW, double imgH) {
        if (imgW <= 0 || imgH <= 0) return cell.clone();
        double scale = Math.min(cell[2] / imgW, cell[3] / imgH);
        double w = imgW * scale;
        double h = imgH * scale;
        double x = cell[0] + (cell[2] - w) / 2.0;
        double y = cell[1] + (cell[3] - h) / 2.0;
        return new double[]{x, y, w, h};
    }

    /** Dimensions after a user rotation of 0/90/180/270 degrees. */
    public static int[] effectiveDims(int w, int h, int rotationDeg) {
        int r = ((rotationDeg % 360) + 360) % 360;
        if (r == 90 || r == 270) return new int[]{h, w};
        return new int[]{w, h};
    }

    /**
     * Power-of-two BitmapFactory sample size so the decoded image is
     * at most about maxW x maxH (never upscales, minimum 1). Keeps
     * huge phone photos from blowing up memory.
     */
    public static int sampleSize(int srcW, int srcH, int maxW, int maxH) {
        if (srcW <= 0 || srcH <= 0) return 1;
        int sample = 1;
        while (srcW / (sample * 2) >= 1 && srcH / (sample * 2) >= 1
                && (srcW / (sample * 2) > maxW || srcH / (sample * 2) > maxH)) {
            sample *= 2;
        }
        // Final guard: if still far over the cap, keep halving.
        while ((srcW / sample > maxW * 3 / 2 || srcH / sample > maxH * 3 / 2)
                && srcW / (sample * 2) >= 1 && srcH / (sample * 2) >= 1) {
            sample *= 2;
        }
        return sample;
    }

    /** BitmapFactory bounds of a corrupt/unsupported image come back <= 0. */
    public static boolean isValidBounds(int w, int h) {
        return w > 0 && h > 0;
    }
}
