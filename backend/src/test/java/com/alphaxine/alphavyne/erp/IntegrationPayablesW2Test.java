package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.PayablesApi;
import com.alphaxine.alphavyne.fi.internal.service.PayablesService;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.mm.internal.service.FiSupplierPaymentsAdapter;
import com.alphaxine.alphavyne.mm.internal.service.FiVendorPayablesAdapter;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Integration of wave 2 (w57 Finance with w58 Materials and Sourcing): Finance's vendor sub-ledger read through {@code fi.api.PayablesApi} feeds the MSME overdue report (MM-084) and the supplier portal payment status
 * (SRC-047) through adapters in Materials. Real services over in-memory stores; invoices come from real purchase orders, receipts and vendor invoices, and the payment from a real payment run.
 */
class IntegrationPayablesW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final String msme = e.partner("VENDOR"), other = e.partner("VENDOR"), goods = e.material("Widget", "EA");
        final PayablesService payables = new PayablesService(e.p.subledger(), e.fiEnv.companies, e.termsService, e.p.config());
        final FiVendorPayablesAdapter msmeSource = new FiVendorPayablesAdapter(payables, e.p.config());
        final FiSupplierPaymentsAdapter paySource = new FiSupplierPaymentsAdapter(payables, e.p.config());

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            e.refs.create("mm", MmW1.VENDOR_TAX, new Change(msme, true, Map.of("msmeRegistered", true)), e.user);
            e.mmW2.setPayables(List.of(new com.alphaxine.alphavyne.mm.internal.service.UnavailableVendorPayables(), msmeSource));
            e.srcW2.setPayments(List.of(new com.alphaxine.alphavyne.src.internal.service.UnavailableSupplierPayments(), paySource));
            e.srcW2.setPortal(new PortalService(e.srcKit, e.engine, new com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService(e.p.records())));
        }

        /** A real order, receipt and posted vendor invoice for qty pieces at 1,000 each, dated date. */
        Doc invoice(String vendor, String no, long qty, String date) {
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", date, "currency", "INR"), List.of(m("material", goods, "qty", qty, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", date), List.of(m("poLine", 1L, "qty", qty)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            Doc iv = e.create("mm", MmDocTypes.IV, m("companyCode", "1000", "po", po.number(), "vendor", vendor, "invoiceNumber", no, "invoiceDate", date, "docDate", date, "currency", "INR", "grossAmount", qty * 1_000L), List.of(m("poLine", 1L, "qty", qty, "unitPrice", 1_000L)));
            return e.act("mm", MmDocTypes.IV, iv.number(), "post", e.user);
        }

        Principal portalLogin(String login, String vendor) {
            Doc a = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", login, "displayName", "Contact " + login, "email", login + "@example.test", "vendor", vendor), null, e.user);
            e.engine.transition("src", SrcDocTypes.PORTALACCT, a.number(), "provision", Map.of("initialPassword", "Sup-Portal-Pw-12345"), e.user);
            return new Principal("u-" + login, login, "Contact " + login, Set.of("src.portal.access", "src.portal.payments"), Map.of());
        }
    }

    @Test void theFinanceReadSideReturnsInvoicesWithOpenAmountsAndAnUnknownCompanyOrVendorGivesNothingInvented() {
        Fix f = new Fix();
        f.invoice(f.msme, "INV-A", 10, "2026-08-01");
        f.invoice(f.other, "INV-C", 6, "2026-08-01");
        List<PayablesApi.VendorInvoice> all = f.payables.invoices(null, null, false);
        assertEquals(2, all.size());
        List<PayablesApi.VendorInvoice> mine = f.payables.invoices("1000", f.msme, true);
        assertEquals(1, mine.size());
        PayablesApi.VendorInvoice i = mine.get(0);
        assertEquals("INV-A", i.reference());
        assertEquals(10_000L, i.amount());
        assertEquals(10_000L, i.open());
        assertEquals(LocalDate.parse("2026-08-01"), i.invoiceDate());
        assertEquals(LocalDate.parse("2026-08-31"), i.dueDate(), "30 payment term days");
        assertEquals(null, i.paidOn());
        assertEquals(List.of(), f.payables.invoices(null, "NO-SUCH-VENDOR", true));
    }

    @Test void theMsmeReportFailsClosedUntilBothSwitchesAreSetAndThenReturnsRealOpenInvoices() {
        Fix f = new Fix();
        f.invoice(f.msme, "INV-A", 10, "2026-08-01");   // 110 days old on 2026-11-19
        f.invoice(f.msme, "INV-B", 4, "2026-11-10");    // 9 days old
        f.invoice(f.other, "INV-C", 6, "2026-08-01");   // old, but the vendor is not MSME-flagged
        LocalDate asOf = LocalDate.parse("2026-11-19");
        assertFalse(f.msmeSource.available());
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.msmeOverdue("1000", asOf), "switch off");
        f.e.p.config().values.put(MmW2.CFG_MSME, true);
        assertFalse(f.msmeSource.available(), "no day count yet");
        assertThrows(PlatformException.Conflict.class, () -> f.e.mmW2.msmeOverdue("1000", asOf), "mm.msme.days not set");
        assertThrows(IllegalStateException.class, () -> f.msmeSource.openItems("1000"), "the adapter itself never answers while unconfigured");
        f.e.p.config().values.put(MmW2.CFG_MSME_DAYS, 45L);
        assertTrue(f.msmeSource.available());
        Map<String, Object> r = f.e.mmW2.msmeOverdue("1000", asOf);
        assertEquals(1, r.get("count"));
        assertEquals(10_000L, r.get("open"));
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) r.get("rows")).get(0);
        assertEquals(f.msme, row.get("vendor"));
        assertEquals("INV-A", row.get("invoice"));
        assertEquals(110L, row.get("ageDays"));
        assertEquals(65L, row.get("daysOver"));
        // a short limit makes the younger invoice overdue as well, the non-MSME vendor never appears
        f.e.p.config().values.put(MmW2.CFG_MSME_DAYS, 5L);
        assertEquals(2, f.e.mmW2.msmeOverdue("1000", asOf).get("count"));
    }

    @Test void thePortalSupplierSeesOpenAndPaidInvoicesOfItsOwnAndAPaymentRunMovesThemToPaid() {
        Fix f = new Fix();
        f.invoice(f.msme, "INV-A", 10, "2026-08-01");
        f.invoice(f.msme, "INV-B", 4, "2026-11-10");
        f.invoice(f.other, "INV-C", 6, "2026-08-01");
        Principal sup = f.portalLogin("sup1", f.msme);
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.myPayments(sup), "switched off");
        f.e.p.config().values.put(SrcW2.CFG_PORTAL_PAYMENTS, true);
        assertTrue(f.paySource.available());
        Map<String, Object> before = f.e.srcW2.myPayments(sup);
        assertEquals(f.msme, before.get("vendor"));
        assertEquals(2, before.get("count"), "the other vendor's invoice is never shown");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) before.get("rows");
        assertTrue(rows.stream().allMatch(r -> "OPEN".equals(r.get("status"))));
        assertEquals(Set.of("INV-A", "INV-B"), Set.of(String.valueOf(rows.get(0).get("invoice")), String.valueOf(rows.get(1).get("invoice"))));
        // pay everything that is due, then the status moves to PAID with the payment date and reference
        Doc run = f.e.create("fi", FiDocTypes.PAYRUN, m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-11-19"), null);
        f.e.act("fi", FiDocTypes.PAYRUN, run.number(), "propose", f.e.user);
        f.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", f.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> after = (List<Map<String, Object>>) f.e.srcW2.myPayments(sup).get("rows");
        assertEquals(2, after.size());
        for (Map<String, Object> r : after) {
            assertEquals("PAID", r.get("status"), String.valueOf(r));
            assertEquals(0L, r.get("open"));
            assertEquals("2026-11-19", r.get("paidOn"));
            assertNotNull(r.get("paymentRef"));
            assertFalse("null".equals(String.valueOf(r.get("paymentRef"))));
        }
        // paid invoices drop out of the MSME overdue list
        f.e.p.config().values.put(MmW2.CFG_MSME, true);
        f.e.p.config().values.put(MmW2.CFG_MSME_DAYS, 45L);
        assertEquals(0, f.e.mmW2.msmeOverdue("1000", LocalDate.parse("2026-11-19")).get("count"));
        // switching the portal feature off closes it again
        f.e.p.config().values.put(SrcW2.CFG_PORTAL_PAYMENTS, false);
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.myPayments(sup));
        assertThrows(IllegalStateException.class, () -> f.paySource.forVendor(f.msme));
    }
}
