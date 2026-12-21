package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.sd.internal.config.SdGstInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The invoice layout for a document the GST engine determined (A-1303): supplier and recipient GSTIN and state, place of supply, reverse charge, HSN/SAC per line, the tax per component
 * (names, rates and amounts are the loaded ones: nothing is hard-coded), a tax summary by HSN/SAC, amount in words, bank details, configurable header, footer and declaration. It prints
 * what the document holds. There is no IRN and no QR code: e-invoicing is Phase 2. Used by {@link InvoicePdfService} only when the document carries the determination header.
 */
final class GstInvoiceLayout {
    private GstInvoiceLayout() {}

    private static String rate(long bp) { return bp % 100 == 0 ? (bp / 100) + "%" : (bp / 100) + "." + String.format("%02d", bp % 100).replaceAll("0$", "") + "%"; }

    private static String s(String v) { return v == null ? "" : v; }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> comps(Map<String, Object> line) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (line.get("taxComponents") instanceof List<?> l) for (Object o : l) out.add((Map<String, Object>) o);
        return out;
    }

    static byte[] render(Doc b, MasterDataDirectory md, ConfigApi config, String disclaimer) {
        String co = b.companyCode(), cur = s(b.currency());
        int dec = md.currencyMinorUnits(cur).orElse(2);
        @SuppressWarnings("unchecked") Map<String, Object> g = (Map<String, Object>) b.data().get("gst");
        List<Map<String, Object>> lines = Data.lines(b.data());
        // component columns, in order of first appearance
        List<String> names = new ArrayList<>();
        for (Map<String, Object> l : lines) for (Map<String, Object> c : comps(l)) if (!names.contains(Data.str(c, "component"))) names.add(Data.str(c, "component"));
        boolean split = !names.isEmpty() && names.size() <= 4;
        String extra = config.string(SdGstInvoiceConfigKeys.FOOTER, co);
        PdfBuilder p = new PdfBuilder(extra == null || extra.isBlank() ? disclaimer : disclaimer + " " + extra.trim());
        double x = PdfBuilder.MARGIN, w = p.usable();

        String header = config.string(SdGstInvoiceConfigKeys.HEADER, co);
        if (header != null && !header.isBlank()) p.paragraph(header, x, w, 8.5, false);
        String name = Data.str(g, "supplierName") != null ? Data.str(g, "supplierName") : config.string(SdInvoiceConfigKeys.SUPPLIER_NAME, co);
        String addr = Data.str(g, "supplierAddress") != null ? Data.str(g, "supplierAddress") : config.string(SdInvoiceConfigKeys.SUPPLIER_ADDRESS, co);
        p.text(s(name), x, w, 15, true, Align.LEFT).advance(21);
        p.paragraph(addr, x, w, 9, false);
        p.paragraph("GSTIN: " + s(Data.str(g, "supplierGstin")) + "    State code: " + s(Data.str(g, "supplierState")), x, w, 9, false);
        p.advance(6).rule().advance(8);
        String title = config.string(SdInvoiceConfigKeys.TITLE, co);
        p.text(title == null || title.isBlank() ? "Tax Invoice" : title, x, w, 13, true, Align.CENTER).advance(22);

        MasterDataDirectory.PartnerCard c = md.partnerCard(b.partnerId()).orElse(null);
        StringBuilder to = new StringBuilder("Bill to\n");
        to.append(Data.str(g, "recipientName") != null ? Data.str(g, "recipientName") : c != null ? c.name() : s(b.partnerId()));
        if (c != null) { if (c.address() != null) to.append('\n').append(c.address()); if (c.city() != null) to.append('\n').append(c.city()); }
        to.append("\nGSTIN: ").append(Data.str(g, "recipientGstin") == null ? "unregistered / not given" : Data.str(g, "recipientGstin")).append("\nState code: ").append(s(Data.str(g, "recipientState")));
        boolean rcm = Data.bool(g, "reverseCharge");
        StringBuilder meta = new StringBuilder("Invoice no: ").append(b.number()).append("\nInvoice date: ").append(b.docDate()).append("\nPlace of supply: ").append(s(Data.str(g, "placeOfSupply")))
                .append("\nSupply type: ").append(s(Data.str(g, "scope"))).append("\nReverse charge: ").append(rcm ? "Yes" : "No");
        if (Data.str(b.data(), "reference") != null) meta.append("\nReference: ").append(Data.str(b.data(), "reference"));
        if (Data.str(b.data(), "salesOrder") != null) meta.append("\nSales order: ").append(Data.str(b.data(), "salesOrder"));
        meta.append("\nCurrency: ").append(cur);
        double hl = p.block(to.toString(), x, w / 2 - 10, 9, false), hr = p.block(meta.toString(), x + w / 2, w / 2, 9, false);
        p.advance(Math.max(hl, hr) + 10);

        double compW = 62, fixed = 20 + 50 + 44 + 52 + 66, tail = split ? compW * names.size() : 64;
        List<Col> cols = new ArrayList<>(List.of(new Col("#", 20, Align.LEFT), new Col("Description", w - fixed - tail, Align.LEFT), new Col("HSN/SAC", 50, Align.LEFT), new Col("Qty", 44, Align.RIGHT),
                new Col("Rate", 52, Align.RIGHT), new Col("Taxable value", 66, Align.RIGHT)));
        if (split) for (String n : names) cols.add(new Col(n, compW, Align.RIGHT)); else cols.add(new Col("Tax", 64, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        long net = 0, tax = 0;
        Map<String, long[]> byName = new LinkedHashMap<>();
        Map<String, long[]> byHsn = new LinkedHashMap<>();
        Map<String, String> hsnLabel = new LinkedHashMap<>();
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            long v = Data.lng(l, "netAmount"), t = l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
            net += v; tax += t;
            String mat = Data.str(l, "material");
            String desc = md.materialDescription(mat).map(d -> mat + " " + d).orElse(s(mat));
            String hsn = Data.str(l, "hsn") != null ? Data.str(l, "hsn") : s(Data.str(l, "sac"));
            List<String> r = new ArrayList<>(List.of(String.valueOf(i), desc, hsn, Qty.text(Data.lng(l, "qtyMilli")) + " " + s(Data.str(l, "uom")), IndianMoney.group(Data.lng(l, "unitPrice"), dec), IndianMoney.group(v, dec)));
            Map<String, Map<String, Object>> byC = new LinkedHashMap<>();
            for (Map<String, Object> cc : comps(l)) byC.put(Data.str(cc, "component"), cc);
            if (split) for (String n : names) { Map<String, Object> cc = byC.get(n); r.add(cc == null ? "-" : rate(Data.lng(cc, "rateBp")) + " " + IndianMoney.group(Data.lng(cc, "taxMinor"), dec)); }
            else r.add(IndianMoney.group(t, dec));
            rows.add(r);
            for (Map<String, Object> cc : byC.values()) byName.computeIfAbsent(Data.str(cc, "component"), k -> new long[1])[0] += Data.lng(cc, "taxMinor");
            StringBuilder rk = new StringBuilder(hsn);
            for (Map<String, Object> cc : byC.values()) rk.append('|').append(Data.str(cc, "component")).append(' ').append(rate(Data.lng(cc, "rateBp")));
            String key = rk.toString();
            long[] a = byHsn.computeIfAbsent(key, k -> new long[2 + names.size()]);
            hsnLabel.put(key, hsn + (byC.isEmpty() ? "" : "  " + String.join(", ", byC.values().stream().map(cc -> Data.str(cc, "component") + " " + rate(Data.lng(cc, "rateBp"))).toList())));
            a[0] += v; a[1] += t;
        }
        p.table(cols, rows, 8);

        p.advance(8).ensure(110);
        double lx = x + w - 230;
        total(p, lx, "Taxable value", IndianMoney.group(net, dec), false);
        if (split) for (String n : names) total(p, lx, n, IndianMoney.group(byName.get(n)[0], dec), false); else total(p, lx, "Tax", IndianMoney.group(tax, dec), false);
        total(p, lx, "Invoice total (" + cur + ")", IndianMoney.group(net + tax, dec), true);
        p.advance(6);
        p.paragraph("Amount in words: " + IndianMoney.inWords(net + tax, cur, dec), x, w, 9, true);

        // tax summary by HSN/SAC and rate
        p.advance(8).ensure(60);
        p.paragraph("Tax summary by HSN/SAC and rate", x, w, 9, true);
        List<List<String>> sum = new ArrayList<>();
        byHsn.forEach((k, a) -> sum.add(List.of(hsnLabel.get(k), IndianMoney.group(a[0], dec), IndianMoney.group(a[1], dec))));
        p.table(List.of(new Col("HSN/SAC and rate", w - 190, Align.LEFT), new Col("Taxable value", 95, Align.RIGHT), new Col("Tax", 95, Align.RIGHT)), sum, 8);

        if (rcm) {
            p.advance(6);
            String t = config.string(SdGstInvoiceConfigKeys.REVERSE_YES, co);
            p.paragraph(t == null || t.isBlank() ? config.string(SdInvoiceConfigKeys.REVERSE_TEXT, co) : t, x, w, 9, false);
        }
        if (Data.bool(b.data(), "exportSupply")) { p.advance(6); String lut = Data.str(b.data(), "lutRef"); p.paragraph(config.string(SdInvoiceConfigKeys.EXPORT_TEXT, co) + " LUT reference: " + (lut == null ? "not entered" : lut), x, w, 9, false); }
        String bank = config.string(SdGstInvoiceConfigKeys.BANK, co);
        if (bank != null && !bank.isBlank()) { p.advance(8).ensure(50); p.paragraph("Bank details", x, w, 9, true); p.paragraph(bank, x, w, 8.5, false); }
        String terms = config.string(SdInvoiceConfigKeys.TERMS, co);
        if (terms != null && !terms.isBlank()) { p.advance(8); p.paragraph("Terms and conditions", x, w, 9, true); p.paragraph(terms, x, w, 8.5, false); }
        String decl = config.string(SdGstInvoiceConfigKeys.DECLARATION, co);
        if (decl != null && !decl.isBlank()) { p.advance(8); p.paragraph("Declaration", x, w, 9, true); p.paragraph(decl, x, w, 8.5, false); }
        p.advance(10).ensure(70);
        String sig = config.string(SdInvoiceConfigKeys.SIGNATORY, co);
        p.advance(40);
        p.rule(x + w - 200, x + w, 0.5).advance(3);
        p.text(sig == null || sig.isBlank() ? "Authorised signatory" : sig, x + w - 200, 200, 9, false, Align.RIGHT);
        return p.build();
    }

    private static void total(PdfBuilder p, double x, String label, String amount, boolean bold) {
        p.ensure(16);
        p.text(label, x, 230, 9.5, bold, Align.LEFT).text(amount, x, 230, 9.5, bold, Align.RIGHT).advance(15);
    }
}
