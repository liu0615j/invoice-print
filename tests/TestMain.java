import com.liu0615j.invoiceprint.ExifMath;
import com.liu0615j.invoiceprint.LayoutMath;
import com.liu0615j.invoiceprint.PdfWriter;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Desktop tests for the pure classes shipped in the app:
 * LayoutMath, ExifMath, PdfWriter. Also renders synthetic A4
 * preview images so the layout can be eyeballed.
 */
public class TestMain {

    static int passed = 0;

    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    static boolean close(double a, double b) {
        return Math.abs(a - b) < 0.01;
    }

    public static void main(String[] args) throws Exception {
        String outDir = args.length > 0 ? args[0] : ".";
        layoutTests();
        exifTests();
        pdfTests();
        corruptTests();
        renderPreviews(outDir);
        System.out.println("ALL " + passed + " CHECKS PASSED");
    }

    // ---------------------------------------------------------- layout

    static void layoutTests() {
        check(LayoutMath.pageCount(0, 2) == 0, "pageCount 0 photos = 0 pages");
        check(LayoutMath.pageCount(1, 2) == 1, "pageCount 1 photo / 2 = 1 page");
        check(LayoutMath.pageCount(2, 2) == 1, "pageCount 2 photos / 2 = 1 page");
        check(LayoutMath.pageCount(5, 2) == 3, "pageCount 5 photos / 2 = 3 pages (odd)");
        check(LayoutMath.pageCount(5, 4) == 2, "pageCount 5 photos / 4 = 2 pages (odd)");
        check(LayoutMath.pageCount(8, 4) == 2, "pageCount 8 photos / 4 = 2 pages");
        check(LayoutMath.pageCount(9, 4) == 3, "pageCount 9 photos / 4 = 3 pages");

        double W = 1240, H = W * LayoutMath.A4_RATIO;

        // 2 per page: stacked, inside page, no overlap
        double[] c0 = LayoutMath.cellRect(W, H, 2, 0);
        double[] c1 = LayoutMath.cellRect(W, H, 2, 1);
        check(c0[1] < c1[1] && close(c0[0], c1[0]), "2-per-page cells stack top/bottom");
        check(c0[0] > 0 && c0[1] > 0 && c1[0] + c1[2] < W && c1[1] + c1[3] < H,
                "2-per-page cells inside page with margin");
        check(c0[1] + c0[3] < c1[1], "2-per-page cells do not overlap");
        check(close(c0[2], c1[2]) && close(c0[3], c1[3]),
                "2-per-page cells equal size");

        // 4 per page: reading order TL, TR, BL, BR
        double[] q0 = LayoutMath.cellRect(W, H, 4, 0);
        double[] q1 = LayoutMath.cellRect(W, H, 4, 1);
        double[] q2 = LayoutMath.cellRect(W, H, 4, 2);
        double[] q3 = LayoutMath.cellRect(W, H, 4, 3);
        check(q0[0] < q1[0] && close(q0[1], q1[1]), "4-per-page: 1 left, 2 right, same row");
        check(q2[1] > q0[1] && q3[1] > q1[1] && close(q2[1], q3[1]),
                "4-per-page: 3,4 on second row");
        check(q3[0] + q3[2] < W && q3[1] + q3[3] < H,
                "4-per-page cells inside page with margin");
        check(q0[0] + q0[2] < q1[0] && q0[1] + q0[3] < q2[1],
                "4-per-page cells do not overlap");

        // fitRect preserves aspect (no stretching) for all orientations
        int[][] imgs = {{4000, 2000}, {2000, 4000}, {3000, 3000}, {4032, 3024}, {3024, 4032}};
        for (int per : new int[]{2, 4}) {
            double[] cell = LayoutMath.cellRect(W, H, per, 0);
            for (int[] im : imgs) {
                double[] fit = LayoutMath.fitRect(cell, im[0], im[1]);
                double srcRatio = (double) im[0] / im[1];
                double fitRatio = fit[2] / fit[3];
                check(Math.abs(srcRatio - fitRatio) < 0.001,
                        "fit preserves aspect per=" + per + " img=" + im[0] + "x" + im[1]);
                check(fit[0] >= cell[0] - 0.01 && fit[1] >= cell[1] - 0.01
                        && fit[0] + fit[2] <= cell[0] + cell[2] + 0.01
                        && fit[1] + fit[3] <= cell[1] + cell[3] + 0.01,
                        "fit inside cell per=" + per + " img=" + im[0] + "x" + im[1]);
                check(close(fit[2], cell[2]) || close(fit[3], cell[3]),
                        "fit touches cell edge per=" + per + " img=" + im[0] + "x" + im[1]);
            }
        }

        // user rotation swaps dims only at 90/270
        check(Arrays.equals(LayoutMath.effectiveDims(400, 200, 0), new int[]{400, 200}),
                "rotation 0 keeps dims");
        check(Arrays.equals(LayoutMath.effectiveDims(400, 200, 90), new int[]{200, 400}),
                "rotation 90 swaps dims");
        check(Arrays.equals(LayoutMath.effectiveDims(400, 200, 180), new int[]{400, 200}),
                "rotation 180 keeps dims");
        check(Arrays.equals(LayoutMath.effectiveDims(400, 200, 270), new int[]{200, 400}),
                "rotation 270 swaps dims");

        // downsampling: huge photo capped, small photo untouched
        int s = LayoutMath.sampleSize(12000, 9000, 1600, 1600);
        check(12000 / s <= 2400 && 9000 / s <= 2400,
                "sampleSize caps 12000x9000 (sample=" + s + ")");
        check(LayoutMath.sampleSize(800, 600, 1600, 1600) == 1,
                "sampleSize keeps small photo at 1");
        int s2 = LayoutMath.sampleSize(4032, 3024, 900, 900);
        check(4032 / s2 <= 1350, "sampleSize caps 4032 wide for preview (sample=" + s2 + ")");
    }

    // ------------------------------------------------------------ exif

    static void exifTests() {
        int w = 400, h = 200;
        check(Arrays.equals(ExifMath.displayDims(w, h, 1), new int[]{400, 200}),
                "EXIF 1 keeps dims");
        check(Arrays.equals(ExifMath.displayDims(w, h, 3), new int[]{400, 200}),
                "EXIF 3 keeps dims");
        for (int o : new int[]{5, 6, 7, 8}) {
            check(Arrays.equals(ExifMath.displayDims(w, h, o), new int[]{200, 400}),
                    "EXIF " + o + " swaps dims");
        }
        // Orientation 6 = rotate 90 CW: stored top-left corner lands at
        // display top-right; stored top-right lands at bottom-right.
        double[] p = ExifMath.mapPoint(0, 0, w, h, 6);
        check(close(p[0], 200) && close(p[1], 0), "EXIF 6: top-left -> top-right");
        p = ExifMath.mapPoint(w, 0, w, h, 6);
        check(close(p[0], 200) && close(p[1], 400), "EXIF 6: top-right -> bottom-right");
        // Orientation 8 = rotate 270 CW: stored top-left -> bottom-left.
        p = ExifMath.mapPoint(0, 0, w, h, 8);
        check(close(p[0], 0) && close(p[1], 400), "EXIF 8: top-left -> bottom-left");
        // Orientation 3 = rotate 180: stored top-left -> bottom-right.
        p = ExifMath.mapPoint(0, 0, w, h, 3);
        check(close(p[0], 400) && close(p[1], 200), "EXIF 3: top-left -> bottom-right");
        // Orientation 2 = flip horizontal: stored top-left -> top-right.
        p = ExifMath.mapPoint(0, 0, w, h, 2);
        check(close(p[0], 400) && close(p[1], 0), "EXIF 2: top-left -> top-right");
        // Every orientation maps all corners inside display bounds.
        for (int o = 1; o <= 8; o++) {
            int[] d = ExifMath.displayDims(w, h, o);
            boolean inside = true;
            for (double[] c : new double[][]{{0, 0}, {w, 0}, {0, h}, {w, h}}) {
                double[] m = ExifMath.mapPoint(c[0], c[1], w, h, o);
                if (m[0] < -0.01 || m[1] < -0.01 || m[0] > d[0] + 0.01
                        || m[1] > d[1] + 0.01) inside = false;
            }
            check(inside, "EXIF " + o + " corners inside display bounds");
        }
        // Unknown orientation treated as normal.
        check(Arrays.equals(ExifMath.displayDims(w, h, 0), new int[]{400, 200}),
                "EXIF 0 (undefined) treated as normal");
    }

    // ------------------------------------------------------------- pdf

    static byte[] syntheticJpeg(int seed, Color bg) throws Exception {
        BufferedImage img = new BufferedImage(620, 877,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(bg);
        g.fillRect(0, 0, 620, 877);
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, 200));
        g.drawString(String.valueOf(seed), 220, 480);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    static String sha256(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    static void pdfTests() throws Exception {
        // 5 photos at 2 per page -> 3 PDF pages, each page distinct.
        int photoCount = 5, per = 2;
        int pages = LayoutMath.pageCount(photoCount, per);
        check(pages == 3, "PDF scenario: 5 photos / 2 per page = 3 pages");

        Color[] colors = {new Color(220, 38, 38), new Color(37, 99, 235),
                new Color(22, 163, 74)};
        List<PdfWriter.Page> pdfPages = new ArrayList<>();
        List<String> inputHashes = new ArrayList<>();
        for (int i = 0; i < pages; i++) {
            byte[] jpeg = syntheticJpeg(i + 1, colors[i]);
            inputHashes.add(sha256(jpeg));
            pdfPages.add(new PdfWriter.Page(jpeg, 620, 877));
        }
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfWriter.write(pdf, pdfPages);
        byte[] bytes = pdf.toByteArray();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);

        check(text.startsWith("%PDF-1.4"), "PDF header present");
        check(text.contains("/Count 3"), "PDF /Count = 3");
        int pageObjects = 0;
        for (int i = text.indexOf("/Type /Page "); i >= 0;
             i = text.indexOf("/Type /Page ", i + 1)) pageObjects++;
        check(pageObjects == 3, "PDF has 3 page objects");
        check(text.contains("/MediaBox [0 0 595.28 841.89]"),
                "PDF MediaBox is A4");

        // Extract image streams in file order; hashes must match the
        // input order exactly (page 1, page 2, page 3 - no repeats).
        List<String> streamHashes = new ArrayList<>();
        int pos = 0;
        while (true) {
            int s = text.indexOf("/Filter /DCTDecode", pos);
            if (s < 0) break;
            int streamStart = text.indexOf("stream\n", s) + "stream\n".length();
            int streamEnd = text.indexOf("\nendstream", streamStart);
            byte[] stream = Arrays.copyOfRange(bytes, streamStart, streamEnd);
            streamHashes.add(sha256(stream));
            pos = streamEnd;
        }
        check(streamHashes.size() == 3, "PDF has 3 image streams");
        check(streamHashes.equals(inputHashes),
                "PDF page image order matches input order, all distinct");

        // Single page PDF.
        ByteArrayOutputStream one = new ByteArrayOutputStream();
        PdfWriter.write(one, pdfPages.subList(0, 1));
        String oneText = new String(one.toByteArray(),
                StandardCharsets.ISO_8859_1);
        check(oneText.contains("/Count 1"), "PDF single page /Count = 1");

        // Empty page list is rejected instead of writing a broken PDF.
        boolean rejected = false;
        try {
            PdfWriter.write(new ByteArrayOutputStream(),
                    new ArrayList<PdfWriter.Page>());
        } catch (Exception e) {
            rejected = true;
        }
        check(rejected, "PDF writer rejects empty page list");
    }

    // --------------------------------------------------------- corrupt

    static void corruptTests() throws Exception {
        check(!LayoutMath.isValidBounds(-1, -1),
                "corrupt bounds (-1,-1) rejected");
        check(!LayoutMath.isValidBounds(0, 100), "zero width rejected");
        check(LayoutMath.isValidBounds(4032, 3024), "real bounds accepted");
        byte[] garbage = "this is not an image at all".getBytes(
                StandardCharsets.UTF_8);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(garbage));
        check(decoded == null, "garbage bytes do not decode as an image");
        byte[] truncated = Arrays.copyOf(syntheticJpeg(9, Color.GRAY), 40);
        boolean failed;
        try {
            BufferedImage t = ImageIO.read(new ByteArrayInputStream(truncated));
            failed = (t == null);
        } catch (Exception e) {
            failed = true;
        }
        check(failed, "truncated JPEG does not decode cleanly");
    }

    // -------------------------------------------------- preview render

    static BufferedImage syntheticInvoice(int n, boolean landscape,
                                          String amount) {
        int w = landscape ? 900 : 640;
        int h = landscape ? 560 : 860;
        BufferedImage img = new BufferedImage(w, h,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(37, 99, 235));
        g.fillRect(0, 0, w, 64);
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, 34));
        g.drawString("INVOICE " + n, 28, 44);
        g.setColor(new Color(51, 65, 85));
        g.setFont(new Font("SansSerif", Font.PLAIN, 26));
        int y = 130;
        String[] lines = {"Item A .......... 120.00", "Item B ..........  85.50",
                "Item C ..........  42.00", "Tax ................  7.10"};
        for (String line : lines) {
            g.drawString(line, 28, y);
            y += 52;
            if (y > h - 140) break;
        }
        g.setColor(new Color(220, 38, 38));
        g.setFont(new Font("SansSerif", Font.BOLD, 40));
        g.drawString("TOTAL " + amount, 28, h - 48);
        g.setStroke(new java.awt.BasicStroke(6));
        g.drawOval(w - 170, h - 170, 120, 120);
        g.setColor(new Color(203, 213, 225));
        g.setStroke(new java.awt.BasicStroke(3));
        g.drawRect(1, 1, w - 3, h - 3);
        g.dispose();
        return img;
    }

    static void renderPagePng(List<BufferedImage> photos, int per,
                              int pageIndex, File out) throws Exception {
        int W = 1240;
        int H = Math.round((float) (W * LayoutMath.A4_RATIO));
        BufferedImage page = new BufferedImage(W, H,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, W, H);
        int start = pageIndex * per;
        for (int slot = 0; slot < per; slot++) {
            int idx = start + slot;
            if (idx >= photos.size()) break;
            BufferedImage photo = photos.get(idx);
            double[] cell = LayoutMath.cellRect(W, H, per, slot);
            double[] fit = LayoutMath.fitRect(cell,
                    photo.getWidth(), photo.getHeight());
            g.drawImage(photo, (int) fit[0], (int) fit[1],
                    (int) fit[2], (int) fit[3], null);
            g.setColor(new Color(203, 213, 225));
            g.drawRect((int) fit[0], (int) fit[1],
                    (int) fit[2] - 1, (int) fit[3] - 1);
        }
        g.dispose();
        ImageIO.write(page, "png", out);
        System.out.println("WROTE " + out.getPath() + " " + W + "x" + H);
    }

    static void renderPreviews(String outDir) throws Exception {
        List<BufferedImage> photos = Arrays.asList(
                syntheticInvoice(1, false, "254.60"),
                syntheticInvoice(2, true, "98.00"),
                syntheticInvoice(3, false, "1,280.00"),
                syntheticInvoice(4, true, "66.60"),
                syntheticInvoice(5, false, "430.00"));
        // 4 per page: page 1 full (mixed portrait/landscape)
        renderPagePng(photos, 4, 0, new File(outDir, "preview-a4-4per.png"));
        // 2 per page: page 3 has a single photo (odd count)
        renderPagePng(photos, 2, 2, new File(outDir, "preview-a4-2per-odd.png"));
        check(new File(outDir, "preview-a4-4per.png").length() > 0,
                "preview PNG (4 per page) written");
        check(new File(outDir, "preview-a4-2per-odd.png").length() > 0,
                "preview PNG (2 per page, odd) written");
    }
}
