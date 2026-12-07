package com.alphaxine.alphavyne.hcm.internal.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Minimal PDF 1.4 writer for plain letters: A4, Helvetica, word-wrapped text, any number of pages. No images, no signature, no fonts embedded (characters outside Latin-1 become '?'). */
public final class PdfText {
    private static final int W = 595, H = 842, MARGIN = 56, LEADING = 15, MAX_CHARS = 88;

    private PdfText() {}

    static List<String> wrap(String text) {
        List<String> out = new ArrayList<>();
        for (String para : text.split("\\R", -1)) {
            if (para.isBlank()) { out.add(""); continue; }
            StringBuilder line = new StringBuilder();
            for (String word : para.trim().split("\\s+")) {
                while (word.length() > MAX_CHARS) { if (line.length() > 0) { out.add(line.toString()); line.setLength(0); } out.add(word.substring(0, MAX_CHARS)); word = word.substring(MAX_CHARS); }
                if (line.length() > 0 && line.length() + 1 + word.length() > MAX_CHARS) { out.add(line.toString()); line.setLength(0); }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            out.add(line.toString());
        }
        return out;
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '(' || c == ')' || c == '\\') b.append('\\').append(c);
            else if (c < 32 || c > 255) b.append('?');
            else b.append(c);
        }
        return b.toString();
    }

    /** @param title bold-less first line of every page header; may be blank. */
    public static byte[] render(String title, String body) {
        List<String> lines = wrap(body);
        int perPage = (H - 2 * MARGIN) / LEADING - 2;
        List<List<String>> pages = new ArrayList<>();
        for (int i = 0; i < Math.max(1, lines.size()); i += perPage) pages.add(lines.subList(i, Math.min(lines.size(), i + perPage)));
        List<byte[]> objs = new ArrayList<>();
        int n = pages.size();
        objs.add("<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.ISO_8859_1));
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < n; i++) kids.append(4 + 2 * i).append(" 0 R ");
        objs.add(("<< /Type /Pages /Kids [" + kids + "] /Count " + n + " >>").getBytes(StandardCharsets.ISO_8859_1));
        objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>".getBytes(StandardCharsets.ISO_8859_1));
        for (int i = 0; i < n; i++) {
            StringBuilder c = new StringBuilder("BT /F1 11 Tf " + LEADING + " TL " + MARGIN + " " + (H - MARGIN) + " Td\n");
            if (title != null && !title.isBlank()) c.append("(").append(esc(title)).append(") Tj T*\nT*\n");
            for (String l : pages.get(i)) c.append("(").append(esc(l)).append(") Tj T*\n");
            c.append("ET");
            byte[] content = c.toString().getBytes(StandardCharsets.ISO_8859_1);
            objs.add(("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + W + " " + H + "] /Resources << /Font << /F1 3 0 R >> >> /Contents " + (5 + 2 * i) + " 0 R >>").getBytes(StandardCharsets.ISO_8859_1));
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            s.writeBytes(("<< /Length " + content.length + " >>\nstream\n").getBytes(StandardCharsets.ISO_8859_1));
            s.writeBytes(content);
            s.writeBytes("\nendstream".getBytes(StandardCharsets.ISO_8859_1));
            objs.add(s.toByteArray());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("%PDF-1.4\n".getBytes(StandardCharsets.ISO_8859_1));
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < objs.size(); i++) {
            offsets.add(out.size());
            out.writeBytes(((i + 1) + " 0 obj\n").getBytes(StandardCharsets.ISO_8859_1));
            out.writeBytes(objs.get(i));
            out.writeBytes("\nendobj\n".getBytes(StandardCharsets.ISO_8859_1));
        }
        int xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
        for (int o : offsets) x.append(String.format("%010d 00000 n \n", o));
        x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        out.writeBytes(x.toString().getBytes(StandardCharsets.ISO_8859_1));
        return out.toByteArray();
    }
}
