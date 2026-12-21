package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.internal.migration.GstHsnImporter;
import com.alphaxine.alphavyne.fi.internal.migration.GstStateImporter;
import com.alphaxine.alphavyne.fi.internal.migration.TaxCodeImporter;
import com.alphaxine.alphavyne.fi.internal.migration.TaxRuleImporter;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.internal.config.SdGstInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.config.SdInvoiceConfigKeys;
import com.alphaxine.alphavyne.sd.internal.service.InvoicePdfService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** A-1303: the GST invoice layout, and the CSV importers of the GST master data. Test values only. */
class A2GstLayoutTest {
    private static void configurePrint(A2GstTest.Fx f) {
        var c = f.t.cfg.values;
        c.put(SdInvoiceConfigKeys.ENABLED, true);
        c.put(SdInvoiceConfigKeys.TITLE, "Tax Invoice");
        c.put(SdInvoiceConfigKeys.SIGNATORY, "For Test Supplier - Authorised signatory");
        c.put(SdGstInvoiceConfigKeys.HEADER, "Registered office: 1 Test Road");
        c.put(SdGstInvoiceConfigKeys.FOOTER, "Test footer line");
        c.put(SdGstInvoiceConfigKeys.BANK, "Test Bank, A/c 000111222, Test Branch, IFSC TEST0000001");
        c.put(SdGstInvoiceConfigKeys.DECLARATION, "Test declaration wording");
    }

    @Test void aDeterminedInvoicePrintsGstinsPlaceOfSupplyHsnTaxBreakupWordsBankDetailsHeaderAndFooter() {
        A2GstTest.Fx f = new A2GstTest.Fx();
        f.load();
        f.sign();
        configurePrint(f);
        Doc b = f.post(f.bill(f.t.customer));
        String t = PdfBuilder.textOf(new InvoicePdfService(f.e.p.md(), f.t.cfg).render(b));
        assertTrue(t.contains("Test Supplier Pvt Ltd") && t.contains("GSTIN: " + A2GstTest.gstin("11")), t);
        assertTrue(t.contains("Place of supply: 11") && t.contains("Reverse charge: No") && t.contains("State code: 11"), t);
        assertTrue(t.contains("H1") && t.contains("CompA") && t.contains("CompB") && !t.contains("CompC"), t);
        assertTrue(t.contains("2.5%") && t.contains("25.00"), t);
        assertTrue(t.contains("Tax summary by HSN/SAC and rate"), t);
        assertTrue(t.contains("Rupees One Thousand Fifty Only"), t);
        assertTrue(t.contains("Test Bank") && t.contains("Registered office: 1 Test Road") && t.contains("Test footer line") && t.contains("Test declaration wording"), t);
        assertTrue(t.contains(InvoicePdfService.GSTIN_DISCLAIMER), "the fixed disclaimer is always printed");
        assertFalse(t.contains("IRN") || t.contains("QR"), "no e-invoice content: Phase 2");
        // inter-state invoice to an unregistered buyer
        String u = PdfBuilder.textOf(new InvoicePdfService(f.e.p.md(), f.t.cfg).render(f.post(f.bill(f.unreg))));
        assertTrue(u.contains("CompC") && !u.contains("CompA") && u.contains("unregistered / not given") && u.contains("Place of supply: 22"), u);
    }

    @Test void aDocumentWithoutTheDeterminationKeepsTheExistingLayoutEvenWhenTheEngineIsOn() {
        A2GstTest.Fx f = new A2GstTest.Fx();
        configurePrint(f);
        f.t.cfg.values.put(SdInvoiceConfigKeys.SUPPLIER_NAME, "Existing Layout Co");
        Doc b = f.post(f.t.deliveredBillingDraft(null, 777L));
        f.t.cfg.values.put(FiGst.CFG_ENABLED, true);
        String t = PdfBuilder.textOf(new InvoicePdfService(f.e.p.md(), f.t.cfg).render(b));
        assertTrue(t.contains("Existing Layout Co") && !t.contains("Tax summary by HSN/SAC"), t);
    }

    @Test void theGstImportersAddReferenceDataThroughTheSameChecksAndRefuseDuplicates() {
        A2GstTest.Fx f = new A2GstTest.Fx();
        ImportContext cx = new ImportContext() {
            @Override public Principal user() { return f.e.user; }
            @Override public long batchId() { return 1; }
            @Override public boolean dryRun() { return false; }
            @Override public Optional<String> resolve(String importer, String key) { return Optional.empty(); }
        };
        GstStateImporter states = new GstStateImporter(f.e.refs);
        List<ImportRow> rows = List.of(new ImportRow(1, Map.of("code", "33", "name", "Imported state")), new ImportRow(2, Map.of("code", "33", "name", "Again")));
        states.validate(cx, rows);
        assertTrue(rows.get(0).ok());
        assertFalse(rows.get(1).ok(), "the same code twice in a file");
        states.commit(cx, List.of(rows.get(0)));
        assertEquals("ACTIVE", f.e.refs.list("fi", FiGst.GST_STATE, f.e.user).get(0).status());
        ImportRow again = new ImportRow(1, Map.of("code", "33", "name", "x"));
        states.validate(cx, List.of(again));
        assertFalse(again.ok(), "an existing code is rejected: changes go through the audited Admin Console");
        assertEquals("FI_GST_STATE", states.code());
        ImportRow hsn = new ImportRow(1, Map.of("code", "9999", "description", "Imported HSN"));
        new GstHsnImporter(f.e.refs).validate(cx, List.of(hsn));
        assertTrue(hsn.ok());
        ImportRow code = new ImportRow(1, Map.of("code", "TC9", "name", "Imported tax code", "direction", "OUTPUT"));
        ImportRow rule = new ImportRow(1, Map.of("code", "TR9", "taxCode", "TC9", "component", "X", "rateBp", "123", "validFrom", "2026-01-01", "appliesTo", "INTRA"));
        new TaxCodeImporter(f.e.refs).commit(cx, List.of(code));
        new TaxRuleImporter(f.e.refs).validate(cx, List.of(rule));
        assertTrue(rule.ok(), String.join(";", rule.errors()));
    }
}
