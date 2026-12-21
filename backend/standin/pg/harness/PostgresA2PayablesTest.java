package harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.AssetEnv;
import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiA2Pay;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.fi.internal.service.FxConverter;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.PostingService;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Wave A2 payables (A-1302, fi V25 and V26) on a REAL PostgreSQL: the five new posting events and their lines, posting each through the real stores (vendor payable open item, advance, employee payable and
 * reimbursement), the hash chain, and every new constraint and unique index refusing a bad row in the database itself.
 */
class PostgresA2PayablesTest {
    int steps = 0;
    PgBackend pg;

    void step(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { System.out.println("FAIL  " + name + " :: " + t); throw t; }
        steps++;
        System.out.println("PASS  " + name);
    }

    <T> T tx(Supplier<T> s) {
        pg.begin();
        try { T v = s.get(); pg.commit(); return v; } catch (RuntimeException e) { pg.rollback(); throw e; }
    }

    void tx(Runnable r) { tx(() -> { r.run(); return null; }); }

    void refused(String why, String sql) {
        try { pg.run(sql); } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("violates check constraint") || m.contains("violates unique constraint") || m.contains("duplicate key")) return;
            throw new AssertionError("Refused for the wrong reason (" + why + "): " + m);
        }
        throw new AssertionError("PostgreSQL accepted: " + why);
    }

    static String ins(String kind, String number, String status, String company, String partner, String json) {
        return "INSERT INTO fi.record (kind, number, status, company_code, partner_id, data, created_by, created_at, updated_by, updated_at) VALUES ('" + kind + "', '" + number + "', '" + status + "', "
                + (company == null ? "NULL" : "'" + company + "'") + ", " + (partner == null ? "NULL" : "'" + partner + "'") + ", '" + json.replace("'", "''") + "'::jsonb, 't', now(), 't', now())";
    }

    @Test void payablesWorkAgainstRealPostgres() throws Exception {
        String db = System.getenv("AV_PG_DB");
        if (db == null) throw new IllegalStateException("AV_PG_DB is not set; run db-tests/pg-stores.sh");
        pg = new PgBackend(db);
        JdbcTemplate.BACKEND = pg;
        try { scenario(); } finally { JdbcTemplate.BACKEND = null; pg.close(); }
        System.out.println(steps + " payables checks against real PostgreSQL");
    }

    void scenario() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate();
        Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00Z"), ZoneOffset.UTC);
        RecordingAudit audit = new RecordingAudit();
        var mdStore = (com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.masterdata.internal.JdbcMasterDataStore", jdbc);
        var numStore = (com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.numbering.internal.JdbcNumberRangeStore", jdbc);
        var linkStore = (com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkStore) PostgresP2PTest.<Object>make("com.alphaxine.alphavyne.platform.documents.internal.JdbcDocumentLinkStore", jdbc);
        NumberingService numbering = new NumberingService(numStore, audit);
        MasterDataService md = new MasterDataService(mdStore, numbering, audit, clock);
        DocumentLinkService links = new DocumentLinkService(linkStore, clock);
        JdbcLedgerStore store = new JdbcLedgerStore(jdbc);
        JdbcSubledgerStore subStore = new JdbcSubledgerStore(jdbc);
        JdbcDeterminationStore detStore = new JdbcDeterminationStore(jdbc);
        FiEnv.FakeOrg org = new FiEnv.FakeOrg();
        LedgerService ledger = new LedgerService(store, subStore, new FxConverter(md, md), md, clock);
        CompanyService companies = new CompanyService(store, ledger, org, md);
        DeterminationService det = new DeterminationService(detStore, store, audit, clock);
        PostingService posting = new PostingService(detStore, det, ledger, store, links, clock);
        tx(() -> ledger.bootstrapIfEmpty());
        tx(() -> det.seedDefaultsIfEmpty("system"));
        org.companies.put("1000", "INR");
        tx(() -> companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "test"));
        String vendor = tx(() -> md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Co", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number());

        step("V25 created the five events with their lines", () -> {
            assertEquals("5", pg.one("SELECT count(*) FROM fi.posting_event WHERE code IN ('AP_NONPO_INVOICE', 'AP_NONPO_CREDIT', 'VENDOR_ADVANCE', 'EXPENSE_CLAIM_BOOK', 'EXPENSE_REIMBURSEMENT')"));
            assertEquals("12", pg.one("SELECT count(*) FROM fi.posting_event_line WHERE event_code IN ('AP_NONPO_INVOICE', 'AP_NONPO_CREDIT', 'VENDOR_ADVANCE', 'EXPENSE_CLAIM_BOOK', 'EXPENSE_REIMBURSEMENT')"));
        });

        step("a non-PO invoice, a credit memo, an advance and a payment post through the real stores and leave the vendor items", () -> {
            var inv = tx(() -> posting.post(new PostingRequest(FiA2Pay.EV_NONPO_INVOICE, "1000", LocalDate.parse("2026-11-01"), "INR", "fi", FiA2Pay.SRC_NONPO, "NP-1", vendor, null, "R-1", Map.of("materialGroup", "RENT"),
                    List.of(new PostingRequest.Item("NET", 100_000), new PostingRequest.Item("TAX", 18_000), new PostingRequest.Item("GROSS", 118_000)), List.of(), "test")));
            assertEquals(3, inv.lines().size());
            tx(() -> posting.post(new PostingRequest(FiA2Pay.EV_NONPO_CREDIT, "1000", LocalDate.parse("2026-11-02"), "INR", "fi", FiA2Pay.SRC_MEMO, "VM-1", vendor, null, "CN-1", Map.of(),
                    List.of(new PostingRequest.Item("NET", 10_000), new PostingRequest.Item("GROSS", 10_000)), List.of(), "test")));
            tx(() -> posting.post(new PostingRequest(FiA2Pay.EV_VENDOR_ADVANCE, "1000", LocalDate.parse("2026-11-03"), "INR", "fi", FiA2Pay.SRC_PAY, "VP-1", vendor, null, null, Map.of(),
                    List.of(new PostingRequest.Item("AMOUNT", 5_000)), List.of(), "test")));
            assertEquals("3", pg.one("SELECT count(*) FROM fi.open_item WHERE partner_id = '" + vendor + "' AND status = 'OPEN'"));
            assertEquals("103000", pg.one("SELECT sum(residual_txn) FROM fi.open_item WHERE partner_id = '" + vendor + "' AND status = 'OPEN'"));
            assertTrue(tx(() -> ledger.verifyChain("1000")).ok());
        });

        step("an expense claim is booked to the employee payable and reimbursed to nil", () -> {
            tx(() -> posting.post(new PostingRequest(FiA2Pay.EV_CLAIM_BOOK, "1000", LocalDate.parse("2026-11-05"), "INR", "fi", FiA2Pay.SRC_CLAIM, "EC-1", null, null, "EC-1", Map.of(),
                    List.of(new PostingRequest.Item("NET", 7_000), new PostingRequest.Item("NET", 3_000), new PostingRequest.Item("GROSS", 10_000)), List.of(), "test")));
            tx(() -> posting.post(new PostingRequest(FiA2Pay.EV_REIMBURSEMENT, "1000", LocalDate.parse("2026-11-06"), "INR", "fi", FiA2Pay.SRC_CLAIM_PAY, "EC-1", null, null, "NEFT-1", Map.of(),
                    List.of(new PostingRequest.Item("AMOUNT", 10_000)), List.of(), "test")));
            assertEquals("0", pg.one("SELECT coalesce(sum(debit) - sum(credit), 0) FROM fi.journal_line WHERE account_code = '230500'"));
            assertEquals("10000", pg.one("SELECT sum(debit) FROM fi.journal_line WHERE account_code = '550500'"));
            assertTrue(tx(() -> ledger.verifyChain("1000")).ok());
        });

        step("V26: a vendor bank record needs an account holder, a plausible number and is unique per active vendor account", () -> {
            pg.run(ins("ref.VENDOR_BANK", "B1", "ACTIVE", null, null, "{\"vendor\":\"V1\",\"accountName\":\"X\",\"accountNumber\":\"12345678\"}"));
            refused("short account number", ins("ref.VENDOR_BANK", "B2", "ACTIVE", null, null, "{\"vendor\":\"V1\",\"accountName\":\"X\",\"accountNumber\":\"12\"}"));
            refused("no holder", ins("ref.VENDOR_BANK", "B3", "ACTIVE", null, null, "{\"vendor\":\"V1\",\"accountNumber\":\"12345678\"}"));
            refused("same active account twice", ins("ref.VENDOR_BANK", "B4", "ACTIVE", null, null, "{\"vendor\":\"V1\",\"accountName\":\"Y\",\"accountNumber\":\"12345678\"}"));
            pg.run(ins("ref.VENDOR_BANK", "B5", "INACTIVE", null, null, "{\"vendor\":\"V1\",\"accountName\":\"Y\",\"accountNumber\":\"12345678\"}"));
        });

        step("V26: a vendor's invoice number is used once while the document lives, and statuses are restricted", () -> {
            pg.run(ins("NONPO_INVOICE", "NP-A", "POSTED", "1000", "V1", "{\"vendorInvoiceNo\":\"INV-9\"}"));
            refused("duplicate invoice number", ins("NONPO_INVOICE", "NP-B", "DRAFT", "1000", "V1", "{\"vendorInvoiceNo\":\"INV-9\"}"));
            pg.run(ins("NONPO_INVOICE", "NP-C", "DRAFT", "1000", "V2", "{\"vendorInvoiceNo\":\"INV-9\"}"));
            pg.run(ins("NONPO_INVOICE", "NP-D", "CANCELLED", "1000", "V1", "{\"vendorInvoiceNo\":\"INV-9\"}"));
            refused("unknown status", ins("NONPO_INVOICE", "NP-E", "SHIPPED", "1000", "V3", "{\"vendorInvoiceNo\":\"X\"}"));
            refused("claim status", ins("EXPENSE_CLAIM", "EC-X", "DONE", "1000", null, "{}"));
            pg.run(ins("EXPENSE_CLAIM", "EC-Y", "PAID", "1000", null, "{}"));
            refused("bank change status", ins("VENDOR_BANK_CHANGE", "VB-X", "DONE", null, null, "{}"));
            refused("memo status", ins("VENDOR_MEMO", "VM-X", "PAID", "1000", null, "{}"));
            refused("payment status", ins("VENDOR_PAY", "VP-X", "PAID", "1000", null, "{}"));
        });
    }
}
