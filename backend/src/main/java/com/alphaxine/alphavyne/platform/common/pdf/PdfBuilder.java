package com.alphaxine.alphavyne.platform.common.pdf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hand-written PDF 1.4 writer for business documents (purchase order, invoice): A4, the standard fonts Helvetica and Helvetica-Bold (nothing embedded), flowing layout with
 * word wrap by real font widths, tables whose header repeats on every page, a footer with "Page n of m". No images, no signature, no dependency. It extends the approach of the
 * offer-letter writer (hcm PdfText, which other modules cannot import because it sits in an internal package); characters outside Latin-1 are printed as '?'.
 *
 * <p>Output is deterministic: no creation date, no random ids, so the same input gives the same bytes (a reprint is byte-stable).
 * Coordinates are PDF points, origin at the bottom left; the layout cursor {@link #y()} is the top of the next line and moves down the page.
 */
public final class PdfBuilder {
    public static final double W = 595, H = 842, MARGIN = 40, FOOTER = 28;

    public enum Align { LEFT, RIGHT, CENTER }

    /** A table column: header text, width in points and alignment of its cells. */
    public record Col(String title, double width, Align align) {}

    // Helvetica and Helvetica-Bold widths of the ASCII characters 32..126 (units of 1/1000 em, from the Adobe core-14 font metrics)
    private static final int[] REG = {278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};
    private static final int[] BOLD = {278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
            975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
            333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611, 611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584};

    private final List<StringBuilder> pages = new ArrayList<>();
    private final String footerText;
    private double y;
    private List<Col> repeatCols;
    private double repeatSize;
    private String watermark;

    /** @param footerText printed at the bottom left of every page next to "Page n of m"; may be blank */
    public PdfBuilder(String footerText) {
        this.footerText = footerText == null ? "" : footerText;
        newPage();
    }

    /** A large pale diagonal text under the content of every page (for example "NOT A TAX INVOICE"); blank or null = none. */
    public PdfBuilder watermark(String text) { this.watermark = text == null || text.isBlank() ? null : text; return this; }

    public double y() { return y; }
    public double usable() { return W - 2 * MARGIN; }
    public int pageCount() { return pages.size(); }

    // ---- measuring -----------------------------------------------------------------------------------------------------------------------

    public static double width(String s, double size, boolean bold) {
        int[] t = bold ? BOLD : REG;
        double w = 0;
        for (char c : s.toCharArray()) w += (c >= 32 && c <= 126 ? t[c - 32] : c == 160 ? 278 : 556);
        return w * size / 1000.0;
    }

    /** Splits {@code text} (newlines kept) into lines no wider than {@code width} points; a word longer than a line is cut. */
    public static List<String> wrap(String text, double width, double size, boolean bold) {
        List<String> out = new ArrayList<>();
        for (String para : (text == null ? "" : text).split("\\R", -1)) {
            if (para.isBlank()) { out.add(""); continue; }
            StringBuilder line = new StringBuilder();
            for (String word : para.trim().split("\\s+")) {
                while (width(word, size, bold) > width && word.length() > 1) {   // cut an over-long word
                    int cut = word.length();
                    while (cut > 1 && width(word.substring(0, cut), size, bold) > width) cut--;
                    if (line.length() > 0) { out.add(line.toString()); line.setLength(0); }
                    out.add(word.substring(0, cut));
                    word = word.substring(cut);
                }
                if (line.length() > 0 && width(line + " " + word, size, bold) > width) { out.add(line.toString()); line.setLength(0); }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            out.add(line.toString());
        }
        return out;
    }

    // ---- drawing -------------------------------------------------------------------------------------------------------------------------

    private StringBuilder page() { return pages.get(pages.size() - 1); }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') b.append('\\').append(c);
            else if (c < 32 || c > 255) b.append('?');
            else b.append(c);
        }
        return b.toString();
    }

    private static String num(double d) { return String.format(Locale.ROOT, "%.2f", d).replaceAll("\\.?0+$", ""); }

    public PdfBuilder newPage() {
        pages.add(new StringBuilder());
        y = H - MARGIN;
        return this;
    }

    /** Starts a new page when fewer than {@code h} points are left (the table header, if a table is running, is repeated by the table itself). */
    public PdfBuilder ensure(double h) {
        if (y - h < MARGIN + FOOTER) newPage();
        return this;
    }

    public PdfBuilder advance(double h) { y -= h; return this; }

    /** One line of text at the cursor inside the box starting at {@code x} with {@code boxWidth}; the cursor does not move. */
    public PdfBuilder text(String s, double x, double boxWidth, double size, boolean bold, Align align) {
        if (s == null || s.isEmpty()) return this;
        double w = width(s, size, bold);
        double px = align == Align.RIGHT ? x + boxWidth - w : align == Align.CENTER ? x + (boxWidth - w) / 2 : x;
        page().append("BT /").append(bold ? "F2 " : "F1 ").append(num(size)).append(" Tf ").append(num(px)).append(' ').append(num(y - size)).append(" Td (").append(esc(s)).append(") Tj ET\n");
        return this;
    }

    /** Wrapped paragraph in a box; moves the cursor below it and breaks pages as needed. Returns the number of lines. */
    public int paragraph(String s, double x, double boxWidth, double size, boolean bold) {
        List<String> lines = wrap(s, boxWidth, size, bold);
        double lh = size * 1.3;
        for (String l : lines) { ensure(lh); text(l, x, boxWidth, size, bold, Align.LEFT); y -= lh; }
        return lines.size();
    }

    /** Draws wrapped text in a box without moving the cursor; returns the height used. Used for side-by-side blocks. */
    public double block(String s, double x, double boxWidth, double size, boolean bold) {
        double top = y;
        List<String> lines = wrap(s, boxWidth, size, bold);
        double lh = size * 1.3;
        for (String l : lines) { text(l, x, boxWidth, size, bold, Align.LEFT); y -= lh; }
        double used = top - y;
        y = top;
        return used;
    }

    public PdfBuilder rule() { return rule(MARGIN, W - MARGIN, 0.6); }

    public PdfBuilder rule(double x1, double x2, double lineWidth) {
        page().append(num(lineWidth)).append(" w ").append(num(x1)).append(' ').append(num(y)).append(" m ").append(num(x2)).append(' ').append(num(y)).append(" l S\n");
        return this;
    }

    private void fill(double x, double top, double w, double h, double grey) {
        page().append(num(grey)).append(" g ").append(num(x)).append(' ').append(num(top - h)).append(' ').append(num(w)).append(' ').append(num(h)).append(" re f 0 g\n");
    }

    /** A table: shaded header row, wrapped cells, a rule under each row; the header is repeated on every following page. Rows are lists of cell strings, one per column. */
    public PdfBuilder table(List<Col> cols, List<List<String>> rows, double size) {
        repeatCols = cols; repeatSize = size;
        header(cols, size);
        double lh = size * 1.3, pad = 3;
        for (List<String> row : rows) {
            List<List<String>> cells = new ArrayList<>();
            int max = 1;
            for (int i = 0; i < cols.size(); i++) { List<String> w = wrap(i < row.size() ? row.get(i) : "", cols.get(i).width() - 2 * pad, size, false); cells.add(w); max = Math.max(max, w.size()); }
            double h = max * lh + 2 * pad;
            if (y - h < MARGIN + FOOTER) { newPage(); header(cols, size); }
            double top = y, x = MARGIN;
            for (int i = 0; i < cols.size(); i++) {
                y = top - pad;
                for (String l : cells.get(i)) { text(l, x + pad, cols.get(i).width() - 2 * pad, size, false, cols.get(i).align()); y -= lh; }
                x += cols.get(i).width();
            }
            y = top - h;
            rule(MARGIN, MARGIN + cols.stream().mapToDouble(Col::width).sum(), 0.3);
        }
        repeatCols = null;
        return this;
    }

    private void header(List<Col> cols, double size) {
        double lh = size * 1.3, pad = 3, h = lh + 2 * pad, total = cols.stream().mapToDouble(Col::width).sum();
        fill(MARGIN, y, total, h, 0.9);
        double top = y, x = MARGIN;
        y = top - pad;
        for (Col c : cols) { text(c.title(), x + pad, c.width() - 2 * pad, size, true, c.align()); x += c.width(); }
        y = top - h;
        rule(MARGIN, MARGIN + total, 0.6);
    }

    // ---- output ----------------------------------------------------------------------------------------------------------------------------

    private static byte[] b(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    public byte[] build() {
        int n = pages.size();
        List<byte[]> objs = new ArrayList<>();
        objs.add(b("<< /Type /Catalog /Pages 2 0 R >>"));
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < n; i++) kids.append(5 + 2 * i).append(" 0 R ");
        objs.add(b("<< /Type /Pages /Kids [" + kids + "] /Count " + n + " >>"));
        objs.add(b("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"));
        objs.add(b("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"));
        for (int i = 0; i < n; i++) {
            StringBuilder c = new StringBuilder();
            if (watermark != null) {
                double size = Math.min(60, 440 / Math.max(1, width(watermark, 1, true)) ), tw = width(watermark, size, true);
                // rotated 45 degrees about the page centre, drawn first so the content stays readable on top of it
                c.append("q 0.88 g 0.7071 0.7071 -0.7071 0.7071 ").append(num(W / 2)).append(' ').append(num(H / 2)).append(" cm BT /F2 ").append(num(size)).append(" Tf ")
                        .append(num(-tw / 2)).append(" 0 Td (").append(esc(watermark)).append(") Tj ET Q\n0 g\n");
            }
            c.append(pages.get(i));
            double saved = y;
            c.append("BT /F1 8 Tf ").append(num(MARGIN)).append(' ').append(num(MARGIN - 4)).append(" Td (").append(esc(footerText)).append(") Tj ET\n");
            String pn = "Page " + (i + 1) + " of " + n;
            c.append("BT /F1 8 Tf ").append(num(W - MARGIN - width(pn, 8, false))).append(' ').append(num(MARGIN - 4)).append(" Td (").append(pn).append(") Tj ET\n");
            y = saved;
            byte[] content = b(c.toString());
            objs.add(b("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents " + (6 + 2 * i) + " 0 R >>"));
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            s.writeBytes(b("<< /Length " + content.length + " >>\nstream\n"));
            s.writeBytes(content);
            s.writeBytes(b("\nendstream"));
            objs.add(s.toByteArray());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(b("%PDF-1.4\n"));
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objs.size(); i++) {
            offsets.add(out.size());
            out.writeBytes(b((i + 1) + " 0 obj\n"));
            out.writeBytes(objs.get(i));
            out.writeBytes(b("\nendobj\n"));
        }
        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (int o : offsets) x.append(String.format(Locale.ROOT, "%010d 00000 n \n", o));
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        out.writeBytes(b(x.toString()));
        return out.toByteArray();
    }

    /** The text shown by a PDF produced by this class (every {@code (...) Tj} of every page, one per line): for tests and for checking what a document says. */
    public static String textOf(byte[] pdf) {
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        StringBuilder out = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(((?:[^()\\\\]|\\\\.)*)\\) Tj").matcher(s);
        while (m.find()) out.append(m.group(1).replaceAll("\\\\(.)", "$1")).append('\n');
        return out.toString();
    }
}
