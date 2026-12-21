package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The invoice PDF of a posted billing document (WP-10, A-17). Prints what the document holds: the tax split is the one TYPED on the document (INTRA central + state, INTER integrated,
 * NONE not split), nothing is calculated here. Export supplies print the configured LUT sentence with the LUT reference. There is no IRN and no QR code: those need the GST portal (spec section 9).
 * The same document always gives the same bytes (no print date).
 */
@Component
public class InvoicePdfService {
    /** A-785: printed in the footer of every invoice page, whatever the configuration says: the GSTIN check proves a string is well formed, never that a registration exists. */
    public static final String GSTIN_DISCLAIMER = "GSTIN checked for format only; not verified against the GST portal.";
    private final MasterDataDirectory md;
    private final ConfigApi config;

    public InvoicePdfService(MasterDataDirectory md, ConfigApi config) {
        this.md = md;
        this.config = config;
    }

    public boolean enabled(String company) { return config.bool(SdInvoiceConfigKeys.ENABLED, company); }

    /** A warning (never a refusal) when the entered layout does not fit the entered place of supply and the supplier's state; null when it fits or cannot be told. */
    public String layoutWarning(Doc b) {
        String exp = InvoiceTaxLayout.expected(config.string(SdInvoiceConfigKeys.SUPPLIER_STATE, b.companyCode()), Data.str(b.data(), "placeOfSupply"));
        String got = Data.str(b.data(), "taxLayout");
        return exp == null || got == null || got.isBlank() || InvoiceTaxLayout.NONE.equals(got) || exp.equals(got) ? null
                : "The place of supply points to " + (exp.equals(InvoiceTaxLayout.INTRA) ? "central + state tax" : "integrated tax") + " but the layout entered is " + got + ".";
    }

    public byte[] render(Doc b) {
        String co = b.companyCode();
        if (!enabled(co)) throw new PlatformException.Invalid(List.of("Invoice print is switched off for company code " + co + " (setting " + SdInvoiceConfigKeys.ENABLED + ")."));
        if (!"POSTED".equals(b.status())) throw new PlatformException.Invalid(List.of("Billing document " + b.number() + " is " + b.status() + "; only a posted invoice can be printed."));
        // GST determination (A-1303): a document the engine determined is laid out by GstInvoiceLayout; every other document keeps the layout below, unchanged.
        if (b.data().get("gst") instanceof Map<?, ?> && config.bool("tax.gst.enabled", co)) return GstInvoiceLayout.render(b, md, config, GSTIN_DISCLAIMER);
        String cur = b.currency() == null ? "" : b.currency();
        int dec = md.currencyMinorUnits(cur).orElse(2);
        String layout = Data.str(b.data(), "taxLayout") == null ? "" : Data.str(b.data(), "taxLayout");
        boolean intra = InvoiceTaxLayout.INTRA.equals(layout), inter = InvoiceTaxLayout.INTER.equals(layout);
        String extra = config.string(SdInvoiceConfigKeys.FOOTER, co);
        String footer = extra == null || extra.isBlank() ? GSTIN_DISCLAIMER : GSTIN_DISCLAIMER + " " + extra.trim();
        PdfBuilder p = new PdfBuilder(footer);
        double x = PdfBuilder.MARGIN, w = p.usable();

        // supplier letterhead
        String sName = config.string(SdInvoiceConfigKeys.SUPPLIER_NAME, co);
        p.text(sName, x, w, 15, true, Align.LEFT).advance(21);
        p.paragraph(config.string(SdInvoiceConfigKeys.SUPPLIER_ADDRESS, co), x, w, 9, false);
        String gstin = config.string(SdInvoiceConfigKeys.SUPPLIER_GSTIN, co);
        if (!gstin.isBlank()) p.paragraph("GSTIN: " + gstin, x, w, 9, false);
        p.advance(6).rule().advance(8);
        String title = config.string(SdInvoiceConfigKeys.TITLE, co);
        p.text(title.isBlank() ? "Invoice" : title, x, w, 13, true, Align.CENTER).advance(22);

        // bill-to and document data side by side
        MasterDataDirectory.PartnerCard c = md.partnerCard(b.partnerId()).orElse(null);
        StringBuilder to = new StringBuilder("Bill to\n");
        if (c != null) {
            to.append(c.name());
            if (c.address() != null) to.append('\n').append(c.address());
            if (c.city() != null) to.append('\n').append(c.city());
            if (c.country() != null) to.append(' ').append(c.country());
            if (c.taxId() != null) to.append("\nGSTIN/PAN: ").append(c.taxId());
        } else to.append(b.partnerId() == null ? "" : b.partnerId());
        StringBuilder meta = new StringBuilder("Invoice no: ").append(b.number()).append("\nInvoice date: ").append(b.docDate());
        if (Data.str(b.data(), "reference") != null) meta.append("\nReference: ").append(Data.str(b.data(), "reference"));
        if (Data.str(b.data(), "salesOrder") != null) meta.append("\nSales order: ").append(Data.str(b.data(), "salesOrder"));
        if (Data.str(b.data(), "placeOfSupply") != null) meta.append("\nPlace of supply: ").append(Data.str(b.data(), "placeOfSupply"));
        meta.append("\nCurrency: ").append(cur);
        double hl = p.block(to.toString(), x, w / 2 - 10, 9, false), hr = p.block(meta.toString(), x + w / 2, w / 2, 9, false);
        p.advance(Math.max(hl, hr) + 10);

        // lines
        List<Col> cols = new ArrayList<>(List.of(new Col("#", 22, Align.LEFT), new Col("Description", intra ? 150 : inter ? 185 : 205, Align.LEFT), new Col("HSN/SAC", 52, Align.LEFT),
                new Col("Qty", 42, Align.RIGHT), new Col("Rate", 58, Align.RIGHT), new Col("Taxable value", 68, Align.RIGHT)));
        if (intra) { cols.add(new Col("CGST", 62, Align.RIGHT)); cols.add(new Col("SGST", 61, Align.RIGHT)); }
        else if (inter) cols.add(new Col("IGST", 88, Align.RIGHT));
        else cols.add(new Col("Tax", 68, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        long net = 0, tax = 0, cg = 0, sg = 0, ig = 0;
        int i = 0;
        for (Map<String, Object> l : Data.lines(b.data())) {
            i++;
            long v = Data.lng(l, "netAmount"), t = l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount"), a = l.get("cgstAmount") == null ? 0 : Data.lng(l, "cgstAmount"),
                    s = l.get("sgstAmount") == null ? 0 : Data.lng(l, "sgstAmount"), g = l.get("igstAmount") == null ? 0 : Data.lng(l, "igstAmount");
            net += v; tax += t; cg += a; sg += s; ig += g;
            String mat = Data.str(l, "material");
            String desc = md.materialDescription(mat).map(d -> mat + " " + d).orElse(mat == null ? "" : mat);
            List<String> r = new ArrayList<>(List.of(String.valueOf(i), desc, Data.str(l, "sac") == null ? "" : Data.str(l, "sac"), Qty.text(Data.lng(l, "qtyMilli")) + " " + (Data.str(l, "uom") == null ? "" : Data.str(l, "uom")),
                    IndianMoney.group(Data.lng(l, "unitPrice"), dec), IndianMoney.group(v, dec)));
            if (intra) { r.add(IndianMoney.group(a, dec)); r.add(IndianMoney.group(s, dec)); }
            else if (inter) r.add(IndianMoney.group(g, dec));
            else r.add(IndianMoney.group(t, dec));
            rows.add(r);
        }
        p.table(cols, rows, 8.5);

        // totals
        p.advance(8).ensure(90);
        double lx = x + w - 230;
        totalLine(p, lx, 230, "Taxable value", IndianMoney.group(net, dec), false);
        if (intra) { totalLine(p, lx, 230, "CGST", IndianMoney.group(cg, dec), false); totalLine(p, lx, 230, "SGST", IndianMoney.group(sg, dec), false); }
        else if (inter) totalLine(p, lx, 230, "IGST", IndianMoney.group(ig, dec), false);
        else totalLine(p, lx, 230, "Tax", IndianMoney.group(tax, dec), false);
        totalLine(p, lx, 230, "Invoice total (" + cur + ")", IndianMoney.group(net + tax, dec), true);
        p.advance(6);
        p.paragraph("Amount in words: " + IndianMoney.inWords(net + tax, cur, dec), x, w, 9, true);

        // export / reverse charge / terms
        if (Data.bool(b.data(), "exportSupply")) {
            p.advance(6);
            String lut = Data.str(b.data(), "lutRef");
            p.paragraph(config.string(SdInvoiceConfigKeys.EXPORT_TEXT, co) + " LUT reference: " + (lut == null ? "not entered" : lut), x, w, 9, false);
        }
        if (Data.bool(b.data(), "reverseCharge")) { p.advance(4); p.paragraph(config.string(SdInvoiceConfigKeys.REVERSE_TEXT, co), x, w, 9, false); }
        String terms = config.string(SdInvoiceConfigKeys.TERMS, co);
        if (!terms.isBlank()) { p.advance(8); p.paragraph("Terms and conditions", x, w, 9, true); p.paragraph(terms, x, w, 8.5, false); }

        // signature
        p.advance(10).ensure(70);
        String sig = config.string(SdInvoiceConfigKeys.SIGNATORY, co);
        p.advance(40);
        p.rule(x + w - 200, x + w, 0.5).advance(3);
        p.text(sig.isBlank() ? "Authorised signatory" : sig, x + w - 200, 200, 9, false, Align.RIGHT);
        return p.build();
    }

    private static void totalLine(PdfBuilder p, double x, double w, String label, String amount, boolean bold) {
        p.ensure(16);
        p.text(label, x, w, 9.5, bold, Align.LEFT).text(amount, x, w, 9.5, bold, Align.RIGHT).advance(15);
    }
}
