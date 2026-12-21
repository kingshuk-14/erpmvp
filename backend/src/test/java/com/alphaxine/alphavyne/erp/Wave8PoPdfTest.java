package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.PoTransmission;
import com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.NoopPoTransmission;
import com.alphaxine.alphavyne.mm.internal.service.PoPdfService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-09: the purchase order PDF. Golden file, lakh/crore words, 40-line overflow, release stamp of the approver, flag off, send hook (no-op and real), byte-stable reprint. */
class Wave8PoPdfTest {
    final SalesExtFixture f = new SalesExtFixture();
    final List<PoTransmission> channels = new ArrayList<>(List.of(new NoopPoTransmission()));
    final PoPdfService pdf = new PoPdfService(f.e.p.records(), f.e.p.md(), f.e.p.config(), f.e.p.audit(), f.e.p.clock(), channels);
    final String vendor = f.e.p.md().createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Bharat Components Pvt Ltd", "19AAPFU0939F1ZV", "IN", "orders@bharat.example", null, "Howrah", "12 Foundry Road", List.of("VENDOR"), null, null), "test").number();

    private void configure() {
        var c = f.e.p.config();
        c.values.put(MmPoPdfConfigKeys.ENABLED, true);
        c.values.put(MmPoPdfConfigKeys.NAME, "Alphaxine Demo Pvt Ltd");
        c.values.put(MmPoPdfConfigKeys.ADDRESS, "Unit 3A, Imagine Tech Park\nKolkata 700091");
        c.values.put(MmPoPdfConfigKeys.GSTIN, "19AAPFU0939F1ZV");
        c.values.put(MmPoPdfConfigKeys.TITLE, "Purchase Order");
        c.values.put(MmPoPdfConfigKeys.TERMS, "1. Goods must match the specification.\n2. Payment as per the payment terms above.");
        c.values.put(MmPoPdfConfigKeys.SIGNATORY, "For Alphaxine Demo Pvt Ltd");
        c.values.put(MmPoPdfConfigKeys.FOOTER, "Demo footer");
    }

    private Doc po(int lines, long unitPrice) {
        List<Map<String, Object>> ls = new ArrayList<>();
        for (int i = 1; i <= lines; i++) ls.add(ErpEnv.m("material", i % 2 == 0 ? f.spare : f.goods, "qty", 10L, "uom", "EA", "unitPrice", unitPrice, "deliveryDate", "2026-12-15", "hsnSac", "8481", "taxAmount", unitPrice * 10 / 100 * 18));
        return f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR", "paymentTerms", "30 days net", "note", "Deliver to gate 2"), ls);
    }

    private Doc released(Doc d) { return f.e.engine.transition("mm", MmDocTypes.PO, d.number(), "release", Map.of(), f.e.approver); }

    private static String flat(byte[] pdf) { return PdfBuilder.textOf(pdf).replace('\n', ' '); }

    @Test void offByDefaultAndOnlyAReleasedOrderIsPrinted() {
        Doc d = po(1, 5_000L);
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(d));
        configure();
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(d), "a draft cannot leave the building");
        assertEquals(false, pdf.status(d).get("printable"));
        Doc r = released(d);
        assertEquals(true, pdf.status(r).get("printable"));
        assertTrue(pdf.render(r).length > 500);
        f.e.p.config().values.put(MmPoPdfConfigKeys.ENABLED, false);
        assertThrows(PlatformException.Invalid.class, () -> pdf.render(r));
    }

    @Test void theDocumentShowsLetterheadVendorHsnTaxAsEnteredWordsTermsAndTheReleasingApprover() {
        configure();
        Doc r = released(po(2, 5_000L));
        assertEquals("Approver", r.data().get("releasedBy"));
        assertEquals("approver", r.data().get("releasedByUser"));
        String t = flat(pdf.render(r));
        assertTrue(t.contains("Alphaxine Demo Pvt Ltd") && t.contains("GSTIN: 19AAPFU0939F1ZV") && t.contains("Purchase Order"), t);
        assertTrue(t.contains("Bharat Components Pvt Ltd") && t.contains("12 Foundry Road") && t.contains("GSTIN/PAN: 19AAPFU0939F1ZV") && t.contains("Payment terms: 30 days net"), t);
        assertTrue(t.contains("8481") && t.contains("Tax (as entered)") && t.contains("2026-12-15"), t);
        // two lines of 10 x 50.00 = 1,000.00 net; tax as entered 2 x 90.00 = 180.00; total 1,180.00
        assertTrue(t.contains("1,000.00") && t.contains("180.00") && t.contains("1,180.00"), t);
        assertTrue(t.contains("Total in words: Rupees One Thousand One Hundred Eighty Only"), t);
        assertTrue(t.contains("1. Goods must match the specification."), t);
        assertTrue(t.contains("Released by: Approver") && t.contains("Released at: 2026-11-19 "), t);
        assertFalse(t.contains("NOT A TAX INVOICE"));
        f.e.p.config().values.put(MmPoPdfConfigKeys.WATERMARK, true);
        assertTrue(flat(pdf.render(r)).contains("NOT A TAX INVOICE"));
    }

    @Test void totalInWordsAtTheLakhAndCroreBoundaries() {
        configure();
        // unit price 10,000.00 x 10 = 1,00,000.00 (one lakh) with no tax; 1,00,00,000.00 (one crore) with a second order
        Doc lakh = released(f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA", "unitPrice", 1_000_000L))));
        assertTrue(flat(pdf.render(lakh)).contains("Rupees One Lakh Only"));
        Doc crore = released(f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA", "unitPrice", 100_000_000L))));
        String t = flat(pdf.render(crore));
        assertTrue(t.contains("Rupees One Crore Only") && t.contains("1,00,00,000.00"), t);
    }

    @Test void fortyLinesOverflowOntoSeveralPagesWithTheHeaderRepeatedAndPageNumbers() {
        configure();
        byte[] b = pdf.render(released(po(40, 5_000L)));
        String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        int pages = Integer.parseInt(s.replaceAll("(?s).*/Count (\\d+).*", "$1"));
        assertTrue(pages >= 2, "pages: " + pages);
        String t = PdfBuilder.textOf(b);
        assertEquals(pages, t.split("HSN/SAC", -1).length - 1, "the table header is on every page");
        assertTrue(t.contains("Page 1 of " + pages) && t.contains("Page " + pages + " of " + pages));
        assertTrue(t.contains("Released by: Approver"), "the signature block is on the last page");
    }

    @Test void aReprintIsByteForByteTheSameAndMatchesTheGoldenFile() throws Exception {
        configure();
        Doc r = released(po(3, 12_345L));
        byte[] one = pdf.render(r);
        assertArrayEquals(one, pdf.render(r));
        // the golden file holds the exact bytes of the fixture order (numbers and the release time come from the fixed test clock)
        Path golden = Path.of("src/test/resources/wave8/po-golden.pdf");
        if (System.getenv("GOLDEN_UPDATE") != null) Files.write(golden, one);
        assertTrue(java.util.Arrays.equals(Files.readAllBytes(golden), one), "the printed order changed; if intended, regenerate with GOLDEN_UPDATE=1");
    }

    @Test void sendWithNoChannelDoesNothingAndDoesNotMarkTheOrder() {
        configure();
        Doc r = released(po(1, 5_000L));
        PoPdfService.SendResult res = pdf.send(r, "buyer");
        assertFalse(res.sent());
        assertTrue(res.detail().contains("No e-mail channel"));
        assertNull(f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow().data().get("transmittedAt"));
        assertEquals(false, pdf.status(r).get("channelAvailable"));
    }

    @Test void sendThroughARealChannelMarksTheOrderTransmittedAndAuditsIt() {
        configure();
        List<PoTransmission.Message> sent = new ArrayList<>();
        channels.add(new PoTransmission() {
            @Override public boolean available() { return true; }
            @Override public Outcome send(Message m) { sent.add(m); return new Outcome(true, "MSG-1", "Queued."); }
        });
        Doc r = released(po(1, 5_000L));
        PoPdfService.SendResult res = pdf.send(r, "buyer");
        assertTrue(res.sent());
        assertEquals("orders@bharat.example", res.to());
        assertEquals(1, sent.size());
        assertEquals("purchase-order-" + r.number() + ".pdf", sent.get(0).filename());
        assertTrue(new String(sent.get(0).pdf(), java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
        Doc after = f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow();
        assertEquals("orders@bharat.example", after.data().get("transmittedTo"));
        assertEquals("MSG-1", after.data().get("transmittedRef"));
        assertTrue(after.data().containsKey("transmittedAt"));
        assertTrue(((com.alphaxine.alphavyne.platform.testsupport.RecordingAudit) f.e.p.audit()).events.stream().anyMatch(e -> e.action().equals("PO_TRANSMITTED") && e.objectId().equals(r.number())));
        assertEquals("RELEASED", after.status());
    }

    @Test void aChannelThatRefusesLeavesTheOrderUnmarkedAndAVendorWithoutAddressIsRefused() {
        configure();
        channels.add(new PoTransmission() {
            @Override public boolean available() { return true; }
            @Override public Outcome send(Message m) { return new Outcome(false, null, "Daily cap reached."); }
        });
        Doc r = released(po(1, 5_000L));
        PoPdfService.SendResult res = pdf.send(r, "buyer");
        assertFalse(res.sent());
        assertEquals("Daily cap reached.", res.detail());
        assertNull(f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow().data().get("transmittedAt"));
        Doc noMail = released(f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 1L, "uom", "EA", "unitPrice", 100L))));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> pdf.send(noMail, "buyer")).getMessage().contains("no e-mail address"));
    }

    @Test void theShippedTermsAreTheApprovedOutlineAndTheFlagNameIsConfirmed() {
        String t = MmPoPdfConfigKeys.TERMS_DEFAULT;
        for (String must : new String[] {"acceptance of the order and these terms", "price and taxes are as stated", "Delivery, risk and acceptance", "12 months from acceptance", "Confidentiality and data protection", "vests in us on payment",
                "30 days' written notice", "Anti-bribery and no-gift", "law of India", "courts at Kolkata", "arbitration at Kolkata", "prevail over any terms of the vendor", "capped at 100% of the order value"})
            assertTrue(t.contains(must), must);
        assertFalse(t.toLowerCase().contains("consequential"), "no consequential-loss clause");
        var byKey = new java.util.HashMap<String, Object>();
        for (var k : new MmPoPdfConfigKeys().keys()) byKey.put(k.key(), k.defaultValue());
        assertEquals(t, byKey.get("mm.po_pdf.terms"));
        assertEquals(false, byKey.get("mm.po_pdf_enabled"), "the PO PDF stays off until Legal has reviewed the final wording");
    }

    @Test void aResendIsAllowedAndAuditedWithWhoWhenToWhomAndThatItIsAResend() {
        configure();
        List<PoTransmission.Message> sent = new ArrayList<>();
        channels.add(new PoTransmission() {
            @Override public boolean available() { return true; }
            @Override public Outcome send(Message m) { sent.add(m); return new Outcome(true, "MSG-" + sent.size(), "Queued."); }
        });
        Doc r = released(po(1, 5_000L));
        assertTrue(pdf.send(r, "buyer").sent());
        assertTrue(pdf.send(f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow(), "approver").sent());
        assertEquals(2, sent.size());
        var events = ((com.alphaxine.alphavyne.platform.testsupport.RecordingAudit) f.e.p.audit()).events;
        var first = events.stream().filter(e -> e.action().equals("PO_TRANSMITTED") && e.objectId().equals(r.number())).toList();
        var again = events.stream().filter(e -> e.action().equals("PO_RESENT") && e.objectId().equals(r.number())).toList();
        assertEquals(1, first.size());
        assertEquals(1, again.size());
        assertEquals("approver", again.get(0).actor());
        assertTrue(again.get(0).detail().contains("RE-SEND") && again.get(0).detail().contains("orders@bharat.example"), again.get(0).detail());
        assertEquals(true, again.get(0).after().get("resend"));
        Doc after = f.e.p.records().of("mm").find(MmDocTypes.PO, r.number()).orElseThrow();
        assertEquals(1L, ((Number) after.data().get("resendCount")).longValue());
        assertNotNull(after.data().get("firstTransmittedAt"));
    }

    @Test void thereIsNoOverrideForAVendorWithoutAnEmailAddress() {
        configure();
        channels.add(new PoTransmission() {
            @Override public boolean available() { return true; }
            @Override public Outcome send(Message m) { throw new AssertionError("nothing may be sent to a vendor without an address"); }
        });
        Doc noMail = released(f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", f.goods, "qty", 1L, "uom", "EA", "unitPrice", 100L))));
        assertThrows(PlatformException.Invalid.class, () -> pdf.send(noMail, "buyer"));
        assertThrows(PlatformException.Invalid.class, () -> pdf.send(noMail, "approver"), "a second attempt by another person is refused the same way");
    }
}
