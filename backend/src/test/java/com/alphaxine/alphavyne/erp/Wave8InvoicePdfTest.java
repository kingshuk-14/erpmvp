package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.service.InvoicePdfService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-10: the invoice PDF. Typed tax split, place of supply drives the layout, amount in words, export/LUT text, no IRN/QR, byte-stable, off by default. */
class Wave8InvoicePdfTest {
    final SalesExtFixture f = new SalesExtFixture();
    final InvoicePdfService pdf = new InvoicePdfService(f.e.p.md(), f.e.p.config());

    private Doc delivery() {
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(f.customer, null, 10L, null).number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        return f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
    }

    private Doc billing(Doc dl, Map<String, Object> header, Map<String, Object> line) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-20");
        h.putAll(header);
        Map<String, Object> l = ErpEnv.m("dlLine", 1L, "qty", 10L);
        l.putAll(line);
        return f.e.create("sd", SdDocTypes.BILLING, h, List.of(l));
    }

    private void configure() {
        var c = f.e.p.config();
        c.values.put(SdInvoiceConfigKeys.ENABLED, true);
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_NAME, "Alphaxine Demo Pvt Ltd");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_ADDRESS, "Unit 3A, Imagine Tech Park\nKolkata 700091");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_GSTIN, "19AAPFU0939F1ZV");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_STATE, "19");
        c.values.put(SdInvoiceConfigKeys.TITLE, "Tax Invoice");
        for (var k : new SdInvoiceConfigKeys().keys()) if (k.key().equals(SdInvoiceConfigKeys.EXPORT_TEXT) || k.key().equals(SdInvoiceConfigKeys.REVERSE_TEXT)) c.values.put(k.key(), k.defaultValue());   // the shipped (approved) wording
        c.values.put(SdInvoiceConfigKeys.FOOTER, "Demo footer");
    }

    private Doc post(Doc b) { return f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user); }

    @Test void offByDefaultAndOnlyAPostedInvoiceIsPrinted() {
        Doc b = billing(delivery(), Map.of(), Map.of("taxAmount", 18_000L));
        assertFalse(pdf.enabled("1000"));
        Doc posted = post(b);
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(posted));
        configure();
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(b), "a draft is not an invoice");
        assertTrue(pdf.render(posted).length > 500);
    }

    @Test void intraStateShowsCentralAndStateTaxAsTyped() {
        configure();
        Doc b = post(billing(delivery(), Map.of("taxLayout", "INTRA", "placeOfSupply", "19"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L, "sac", "998313")));
        String t = PdfBuilder.textOf(pdf.render(b));
        assertTrue(t.contains("CGST") && t.contains("SGST") && !t.contains("IGST"), t);
        assertTrue(t.contains("90.00") && t.contains("998313") && t.contains("Place of supply: 19"));
        assertTrue(t.contains("Alphaxine Demo Pvt Ltd") && t.contains("GSTIN: 19AAPFU0939F1ZV") && t.contains("Tax Invoice") && t.contains("Demo footer"));
        assertNull(pdf.layoutWarning(b), "same state as the supplier: INTRA fits");
        assertTrue(t.contains("Rupees One Thousand One Hundred Eighty Only"), t);
    }

    /** A-785: writes docs/wave9/sample_invoice.pdf (demo data) when -Dav.samplePdf=<path> or AV_SAMPLE_PDF is set; otherwise only checks it renders. */
    @Test void sampleInvoiceForTheOwnersFinalRead() throws Exception {
        configure();
        Doc b = post(billing(delivery(), Map.of("taxLayout", "INTRA", "placeOfSupply", "19"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L, "sac", "998313")));
        byte[] bytes = pdf.render(b);
        assertTrue(bytes.length > 500);
        String out = System.getProperty("av.samplePdf", System.getenv("AV_SAMPLE_PDF"));
        if (out != null && !out.isBlank()) java.nio.file.Files.write(java.nio.file.Path.of(out), bytes);
    }

    @Test void interStateShowsIntegratedTaxAndWarnsWhenTheLayoutDoesNotFitThePlace() {
        configure();
        Doc b = post(billing(delivery(), Map.of("taxLayout", "INTER", "placeOfSupply", "27"), Map.of("taxAmount", 18_000L, "igstAmount", 18_000L)));
        String t = PdfBuilder.textOf(pdf.render(b));
        assertTrue(t.contains("IGST") && !t.contains("CGST"));
        assertNull(pdf.layoutWarning(b));
        Doc wrong = post(billing(delivery(), Map.of("taxLayout", "INTRA", "placeOfSupply", "27"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L)));
        assertNotNull(pdf.layoutWarning(wrong));
        assertTrue(pdf.layoutWarning(wrong).contains("integrated tax"));
    }

    @Test void aTypedSplitThatDoesNotAddUpIsRefusedAndNothingIsCalculated() {
        Doc dl = delivery();
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("taxLayout", "INTRA"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 8_000L)));
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("taxLayout", "INTER"), Map.of("taxAmount", 18_000L, "cgstAmount", 18_000L)));
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of(), Map.of("taxAmount", 18_000L, "igstAmount", 18_000L)), "a split needs a layout");
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("taxLayout", "NONE"), Map.of("taxAmount", 0L, "igstAmount", 5L)));
        assertEquals("DRAFT", billing(dl, Map.of("taxLayout", "NONE"), Map.of("taxAmount", 0L)).status());
    }

    @Test void exportSupplyPrintsTheLutSentenceAndReferenceAndNeverIrnOrQr() {
        configure();
        Doc b = post(billing(delivery(), Map.of("exportSupply", true, "lutRef", "AD1234567890", "taxLayout", "NONE", "reverseCharge", true), Map.of("taxAmount", 0L)));
        String t = PdfBuilder.textOf(pdf.render(b)).replace('\n', ' ');
        assertTrue(t.contains("Supply meant for export under LUT - not for payment of IGST LUT reference: AD1234567890"), "LUT: " + t);
        assertTrue(t.contains("Tax is payable on reverse charge basis by the recipient"));
        for (String banned : new String[] {"IRN", "QR", "Acknowledgement No", "e-invoice"}) assertFalse(t.contains(banned), banned + " in " + t);
        assertFalse(PdfBuilder.textOf(pdf.render(post(billing(delivery(), Map.of(), Map.of("taxAmount", 0L))))).contains("LUT"), "a domestic invoice prints nothing about LUT");
    }

    @Test void aReprintIsByteForByteTheSame() {
        configure();
        Doc b = post(billing(delivery(), Map.of("taxLayout", "INTRA", "placeOfSupply", "19"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L)));
        assertTrue(java.util.Arrays.equals(pdf.render(b), pdf.render(b)));
    }

    @Test void shippedWordingIsTheApprovedWording() {
        var byKey = new java.util.HashMap<String, Object>();
        for (var k : new SdInvoiceConfigKeys().keys()) byKey.put(k.key(), k.defaultValue());
        assertEquals("Tax Invoice", byKey.get(SdInvoiceConfigKeys.TITLE));
        assertEquals("Supply meant for export under LUT - not for payment of IGST", byKey.get(SdInvoiceConfigKeys.EXPORT_TEXT));
        assertEquals("Tax is payable on reverse charge basis by the recipient", byKey.get(SdInvoiceConfigKeys.REVERSE_TEXT));
        assertEquals(false, byKey.get(SdInvoiceConfigKeys.ENABLED), "the invoice PDF stays off until the owner has read the sample");
    }

    @Test void everyInvoiceCarriesTheGstinDisclaimerInTheFooterEvenWithoutAConfiguredFooter() {
        configure();
        f.e.p.config().values.put(SdInvoiceConfigKeys.FOOTER, "");
        Doc dom = post(billing(delivery(), Map.of("taxLayout", "INTRA", "placeOfSupply", "19"), Map.of("taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L)));
        Doc exp = post(billing(delivery(), Map.of("exportSupply", true, "lutRef", "AD1"), Map.of("taxAmount", 0L)));
        for (Doc d : List.of(dom, exp)) assertTrue(PdfBuilder.textOf(pdf.render(d)).contains("GSTIN checked for format only; not verified against the GST portal."));
        f.e.p.config().values.put(SdInvoiceConfigKeys.FOOTER, "Demo footer");
        String t = PdfBuilder.textOf(pdf.render(dom));
        assertTrue(t.contains("not verified against the GST portal. Demo footer"), t);
    }

    @Test void exportUnderLutRefusesTaxAndRequiresTheLutReference() {
        Doc dl = delivery();
        for (Map<String, Object> taxed : List.of(Map.<String, Object>of("taxAmount", 18_000L), Map.<String, Object>of("taxAmount", 0L, "igstAmount", 1L)))
            assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("exportSupply", true, "lutRef", "AD1", "taxLayout", "INTER"), taxed), "tax on an LUT export is refused");
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("exportSupply", true), Map.of("taxAmount", 0L)), "a missing LUT reference is a hard stop");
        assertThrows(PlatformException.Invalid.class, () -> billing(dl, Map.of("exportSupply", true, "lutRef", "  "), Map.of("taxAmount", 0L)));
        assertEquals("DRAFT", billing(dl, Map.of("exportSupply", true, "lutRef", "AD1", "taxLayout", "NONE"), Map.of("taxAmount", 0L)).status());
        assertEquals("DRAFT", billing(dl, Map.of("exportSupply", true, "lutRef", "expired-2019"), Map.of("taxAmount", 0L)).status(), "validity dates are not checked");
        assertEquals("DRAFT", billing(dl, Map.of("taxLayout", "INTER"), Map.of("taxAmount", 18_000L, "igstAmount", 18_000L)).status(), "a domestic invoice is unchanged");
    }

    @Test void theHeaderCheckIsTheSameRuleAtPosting() {
        var errs = com.alphaxine.alphavyne.sd.internal.service.BillingService.exportSupplyErrors(Map.of("exportSupply", true, "tax", 5L, "lines", List.of(), "lutRef", "X"));
        assertEquals(1, errs.size(), errs.toString());
        assertTrue(com.alphaxine.alphavyne.sd.internal.service.BillingService.exportSupplyErrors(Map.of("tax", 5L, "lines", List.of())).isEmpty());
    }
}
