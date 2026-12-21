package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.service.InvoicePdfService;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A-1303, A-17: with tax.gst.enabled off (the default) the pilot invoices are IDENTICAL to what the build before the GST work produced. The digest below was taken from the unchanged
 * baseline commit 11684f3 (billing document data, vendor invoice data, the ledger chain and the invoice PDF bytes of a typed-tax scenario); this test uses only APIs that existed then.
 */
class A2GstFlagOffTest {
    static final String BASELINE_DIGEST = "b2d9afc9e93c996204b3ebfaada95b9b337ff80b978100291c38643e87701df9";

    static String scenarioDigest() throws Exception {
        SalesExtFixture f = new SalesExtFixture();
        var c = f.e.p.config();
        c.values.put(SdInvoiceConfigKeys.ENABLED, true);
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_NAME, "Alphaxine Demo Pvt Ltd");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_ADDRESS, "Unit 3A, Imagine Tech Park\nKolkata 700091");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_GSTIN, "19AAPFU0939F1ZV");
        c.values.put(SdInvoiceConfigKeys.SUPPLIER_STATE, "19");
        c.values.put(SdInvoiceConfigKeys.TITLE, "Tax Invoice");
        c.values.put(SdInvoiceConfigKeys.FOOTER, "Demo footer");
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(f.customer, null, 10L, null).number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Doc b = f.e.create("sd", SdDocTypes.BILLING, ErpEnv.m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-20", "taxLayout", "INTRA", "placeOfSupply", "19"),
                List.of(ErpEnv.m("dlLine", 1L, "qty", 10L, "taxAmount", 18_000L, "cgstAmount", 9_000L, "sgstAmount", 9_000L, "sac", "998313")));
        Doc posted = f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user);
        byte[] pdf = new InvoicePdfService(f.e.p.md(), c).render(posted);
        Doc po = f.e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", f.vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", f.goods, "qty", 5L, "uom", "EA", "unitPrice", 4_000L)));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Doc gr = f.e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 5L)));
        f.e.act("mm", MmDocTypes.GR, gr.number(), "post", f.e.user);
        Doc iv = f.e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po.number(), "vendor", f.vendor, "invoiceNumber", "V-77", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 23_600L),
                List.of(ErpEnv.m("poLine", 1L, "qty", 5L, "unitPrice", 4_000L, "taxAmount", 3_600L)));
        Doc ivPosted = f.e.act("mm", MmDocTypes.IV, iv.number(), "post", f.e.user);
        StringBuilder sb = new StringBuilder();
        sb.append(new java.util.TreeMap<>(posted.data())).append('\n').append(new java.util.TreeMap<>(ivPosted.data())).append('\n');
        f.e.fiEnv.store.entries("1000").forEach(x -> sb.append(x.number()).append('|').append(x.hash()).append('|').append(x.totalDebit()).append('\n'));
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        md.update(pdf);
        return HexFormat.of().formatHex(md.digest());
    }

    @Test void withTheSwitchOffTheTypedTaxPilotInvoiceAndLedgerAreByteIdenticalToTheBaseline() throws Exception {
        assertEquals(BASELINE_DIGEST, scenarioDigest());
    }
}
