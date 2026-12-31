package com.liu0615j.invoiceprint;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Minimal hand-written PDF writer: each A4 page is one full-page JPEG
 * image (DCTDecode). No Android imports, so desktop tests can verify
 * page count and page order byte for byte. Pages are written in list
 * order, one PDF page per list entry.
 */
public final class PdfWriter {

    /** A4 size in PDF points. */
    public static final double A4_W_PT = 595.28;
    public static final double A4_H_PT = 841.89;

    public static final class Page {
        public final byte[] jpeg;
        public final int width;
        public final int height;

        public Page(byte[] jpeg, int width, int height) {
            this.jpeg = jpeg;
            this.width = width;
            this.height = height;
        }
    }

    private PdfWriter() { }

    public static void write(OutputStream out, List<Page> pages)
            throws IOException {
        if (pages == null || pages.isEmpty())
            throw new IOException("no pages");
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int n = pages.size();
        // Object layout: 1=Catalog, 2=Pages, then per page i:
        // 3+3i=Page, 4+3i=Contents, 5+3i=Image.
        int totalObjects = 2 + n * 3;
        long[] offsets = new long[totalObjects + 1];

        writeAscii(buf, "%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");

        offsets[1] = buf.size();
        writeAscii(buf, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        offsets[2] = buf.size();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) kids.append(' ');
            kids.append(3 + i * 3).append(" 0 R");
        }
        writeAscii(buf, "2 0 obj\n<< /Type /Pages /Kids [" + kids
                + "] /Count " + n + " >>\nendobj\n");

        for (int i = 0; i < n; i++) {
            Page p = pages.get(i);
            int pageObj = 3 + i * 3;
            int contentObj = 4 + i * 3;
            int imageObj = 5 + i * 3;

            offsets[pageObj] = buf.size();
            writeAscii(buf, pageObj + " 0 obj\n<< /Type /Page /Parent 2 0 R"
                    + " /MediaBox [0 0 " + A4_W_PT + " " + A4_H_PT + "]"
                    + " /Resources << /XObject << /Im" + i + " " + imageObj
                    + " 0 R >> >> /Contents " + contentObj + " 0 R >>\nendobj\n");

            String content = "q " + A4_W_PT + " 0 0 " + A4_H_PT
                    + " 0 0 cm /Im" + i + " Do Q\n";
            offsets[contentObj] = buf.size();
            writeAscii(buf, contentObj + " 0 obj\n<< /Length "
                    + content.length() + " >>\nstream\n" + content
                    + "endstream\nendobj\n");

            offsets[imageObj] = buf.size();
            writeAscii(buf, imageObj + " 0 obj\n<< /Type /XObject"
                    + " /Subtype /Image /Width " + p.width
                    + " /Height " + p.height
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8"
                    + " /Filter /DCTDecode /Length " + p.jpeg.length
                    + " >>\nstream\n");
            buf.write(p.jpeg);
            writeAscii(buf, "\nendstream\nendobj\n");
        }

        long xrefPos = buf.size();
        StringBuilder xref = new StringBuilder();
        xref.append("xref\n0 ").append(totalObjects + 1).append('\n');
        xref.append("0000000000 65535 f \n");
        for (int i = 1; i <= totalObjects; i++) {
            xref.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        xref.append("trailer\n<< /Size ").append(totalObjects + 1)
                .append(" /Root 1 0 R >>\nstartxref\n").append(xrefPos)
                .append("\n%%EOF\n");
        writeAscii(buf, xref.toString());

        out.write(buf.toByteArray());
        out.flush();
    }

    private static void writeAscii(ByteArrayOutputStream buf, String s)
            throws IOException {
        // Header comment bytes above 127 are written as single bytes.
        for (int i = 0; i < s.length(); i++) {
            buf.write(s.charAt(i) & 0xFF);
        }
    }
}
