package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.records.XlsxOut;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/** PLATFORM-059 (Excel): the file is a valid zip with the parts Excel needs, numbers stay numbers, text is escaped and never a formula. */
class W1XlsxTest {
    @Test void writesAReadableWorkbook() throws Exception {
        byte[] b = XlsxOut.write(List.of("number", "amount", "note"), List.of(List.<Object>of("PO-1", 12345L, "=SUM(A1:A9) & <b>"), List.<Object>of("PO-2", 1.5, "")));
        java.util.Map<String, String> parts = new java.util.LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b))) {
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) parts.put(e.getName(), new String(z.readAllBytes(), StandardCharsets.UTF_8));
        }
        for (String p : List.of("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml")) assertTrue(parts.containsKey(p), p);
        String s = parts.get("xl/worksheets/sheet1.xml");
        assertTrue(s.contains("<c r=\"B2\"><v>12345</v></c>"), s);
        assertTrue(s.contains("<c r=\"B3\"><v>1.5</v></c>"));
        assertTrue(s.contains("=SUM(A1:A9) &amp; &lt;b&gt;"), "escaped");
        assertFalse(s.contains("<f>"), "no formula element");
        assertTrue(s.contains("t=\"inlineStr\" s=\"1\""), "header is bold");
        assertEquals("AA", columnName(26));
    }

    private static String columnName(int i) { try { var m = XlsxOut.class.getDeclaredMethod("col", int.class); m.setAccessible(true); return (String) m.invoke(null, i); } catch (Exception e) { throw new RuntimeException(e); } }
}
