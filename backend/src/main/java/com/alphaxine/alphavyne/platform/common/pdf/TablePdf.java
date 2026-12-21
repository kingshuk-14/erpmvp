package com.alphaxine.alphavyne.platform.common.pdf;

import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import java.util.ArrayList;
import java.util.List;

/**
 * A plain report as PDF (wave B2): a title, optional subtitle and notes, and one or more tables whose columns share the usable width by their weights. Used by the printable cost,
 * project and finance reports so each does not lay out its own page. Layout only: the caller supplies the figures already formatted.
 */
public final class TablePdf {
    private final PdfBuilder pdf;
    private final double w;

    public TablePdf(String letterheadName, String title, String subtitle, String footer) {
        pdf = new PdfBuilder(footer == null ? "" : footer);
        w = pdf.usable();
        if (letterheadName != null && !letterheadName.isBlank()) pdf.text(letterheadName, PdfBuilder.MARGIN, w, 14, true, Align.LEFT).advance(20);
        pdf.text(title, PdfBuilder.MARGIN, w, 12, true, Align.LEFT).advance(17);
        if (subtitle != null && !subtitle.isBlank()) { pdf.paragraph(subtitle, PdfBuilder.MARGIN, w, 9, false); pdf.advance(6); }
        pdf.rule().advance(8);
    }

    public TablePdf heading(String text) { pdf.ensure(40).text(text, PdfBuilder.MARGIN, w, 10, true, Align.LEFT).advance(14); return this; }

    public TablePdf note(String text) { if (text != null && !text.isBlank()) { pdf.ensure(24).paragraph(text, PdfBuilder.MARGIN, w, 8.5, false); pdf.advance(6); } return this; }

    /** @param weights relative column widths; numeric columns (right aligned) are those named in {@code right} by index */
    public TablePdf table(List<String> headers, double[] weights, boolean[] right, List<List<String>> rows) {
        double sum = 0;
        for (double x : weights) sum += x;
        List<Col> cols = new ArrayList<>();
        for (int i = 0; i < headers.size(); i++) cols.add(new Col(headers.get(i), w * weights[i] / sum, right != null && right[i] ? Align.RIGHT : Align.LEFT));
        pdf.table(cols, rows, 8);
        pdf.advance(10);
        return this;
    }

    public byte[] build() { return pdf.build(); }
}
