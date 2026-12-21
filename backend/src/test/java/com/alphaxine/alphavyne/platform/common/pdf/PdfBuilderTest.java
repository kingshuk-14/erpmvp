package com.alphaxine.alphavyne.platform.common.pdf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The shared PDF writer (WP-10, reused by WP-09): structure, page breaks with a repeated table header, byte-stable output, Indian grouping and amounts in words at the lakh and crore boundaries. */
class PdfBuilderTest {
    static byte[] sample(int rows) {
        PdfBuilder p = new PdfBuilder("Footer text");
        p.text("Heading", PdfBuilder.MARGIN, p.usable(), 14, true, Align.LEFT).advance(24);
        List<List<String>> r = new ArrayList<>();
        for (int i = 1; i <= rows; i++) r.add(List.of(String.valueOf(i), "Line item number " + i + " with a description that is long enough to wrap onto a second line in the narrow column", IndianMoney.group(i * 123_456L, 2)));
        p.table(List.of(new Col("#", 30, Align.LEFT), new Col("Description", 200, Align.LEFT), new Col("Amount", 100, Align.RIGHT)), r, 9);
        return p.build();
    }

    @Test void theDocumentIsAPdfWithXrefAndTrailer() {
        String s = new String(sample(3), StandardCharsets.ISO_8859_1);
        assertTrue(s.startsWith("%PDF-1.4"));
        assertTrue(s.contains("/BaseFont /Helvetica ") && s.contains("/BaseFont /Helvetica-Bold"));
        assertTrue(s.contains("startxref") && s.trim().endsWith("%%EOF"));
        int xref = Integer.parseInt(s.substring(s.lastIndexOf("startxref") + 10).trim().split("\\s")[0]);
        assertEquals("xref", s.substring(xref, xref + 4), "the xref offset points at the xref table");
    }

    @Test void theSameInputGivesTheSameBytes() { assertArrayEquals(sample(60), sample(60)); }

    @Test void fortyLinesOverflowOntoSeveralPagesAndTheTableHeaderRepeats() {
        byte[] pdf = sample(40);
        String s = new String(pdf, StandardCharsets.ISO_8859_1);
        int pages = Integer.parseInt(s.replaceAll("(?s).*/Count (\\d+).*", "$1"));
        assertTrue(pages >= 2, "40 wrapped rows need more than one page: " + pages);
        String text = PdfBuilder.textOf(pdf);
        assertEquals(pages, text.split("Description", -1).length - 1, "the header is repeated on every page");
        assertTrue(text.contains("Page 1 of " + pages) && text.contains("Page " + pages + " of " + pages));
        assertTrue(text.contains("Line item number 40"));
    }

    @Test void wrapUsesTheFontWidths() {
        List<String> l = PdfBuilder.wrap("alpha beta gamma delta epsilon", 60, 10, false);
        assertTrue(l.size() > 1);
        for (String x : l) assertTrue(PdfBuilder.width(x, 10, false) <= 60.01, x);
        assertTrue(PdfBuilder.width("WWW", 10, false) > PdfBuilder.width("iii", 10, false));
        assertEquals(List.of("abc", "def"), PdfBuilder.wrap("abc\ndef", 200, 10, false));
    }

    @Test void indianGrouping() {
        assertEquals("0.00", IndianMoney.group(0, 2));
        assertEquals("999.99", IndianMoney.group(99_999, 2));
        assertEquals("1,000.00", IndianMoney.group(100_000, 2));
        assertEquals("1,00,000.00", IndianMoney.group(10_000_000, 2));
        assertEquals("12,34,567.50", IndianMoney.group(123_456_750, 2));
        assertEquals("1,00,00,000.00", IndianMoney.group(1_000_000_000L, 2));
        assertEquals("-12,345.05", IndianMoney.group(-1_234_505, 2));
        assertEquals("1,234", IndianMoney.group(1234, 0));
    }

    @Test void amountInWordsAtTheLakhAndCroreBoundaries() {
        assertEquals("Rupees Zero Only", IndianMoney.inWords(0, "INR", 2));
        assertEquals("Rupees One Only", IndianMoney.inWords(100, "INR", 2));
        assertEquals("Rupees Ninety Nine Thousand Nine Hundred Ninety Nine and Ninety Nine Paise Only", IndianMoney.inWords(9_999_999, "INR", 2));
        assertEquals("Rupees One Lakh Only", IndianMoney.inWords(10_000_000, "INR", 2));
        assertEquals("Rupees One Lakh Twenty Three Thousand Four Hundred Fifty Six and Fifty Paise Only", IndianMoney.inWords(12_345_650, "INR", 2));
        assertEquals("Rupees Ninety Nine Lakh Ninety Nine Thousand Nine Hundred Ninety Nine Only", IndianMoney.inWords(999_999_900L, "INR", 2));
        assertEquals("Rupees One Crore Only", IndianMoney.inWords(1_000_000_000L, "INR", 2));
        assertEquals("Rupees One Crore One Lakh One Thousand One Hundred One and One Paise Only", IndianMoney.inWords(1_010_110_101L, "INR", 2));
        assertEquals("Rupees One Hundred Crore Only", IndianMoney.inWords(100L * 1_000_000_000L, "INR", 2));
        assertEquals("Rupees Twelve Crore Thirty Four Lakh Fifty Six Thousand Seven Hundred Eighty Nine and Twelve Paise Only", IndianMoney.inWords(12_345_678_912L, "INR", 2));
        assertEquals("USD One Thousand and 50/100 Only", IndianMoney.inWords(100_050, "USD", 2));
    }
}
