package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** End-to-end against a real PostgreSQL 16 (Testcontainers). Skipped automatically when Docker is unavailable. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {"alphavyne.demo-data=true", "alphavyne.initial-fiscal-year=2026"})
class LedgerPostgresTest {
    static final String C = "1000";   // demo company code, set up by fi StartupLoader when alphavyne.demo-data=true

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired LedgerService ledger;
    @Autowired ReportService reports;
    @Autowired LedgerStore store;
    @Autowired JdbcTemplate jdbc;

    @Test
    void demoDataRoundTripsAndChainVerifiesAfterReadingBackFromPostgres() {
        assertTrue(ledger.verifyChain(C).ok());
        assertTrue(store.entries(C).size() >= 11);   // other tests may add entries
        for (Ledger l : Ledger.values()) {
            assertTrue(reports.trialBalance(C, l, null, null, false).balanced());
            assertEquals(0L, reports.balanceSheet(C, l, LocalDate.parse("2027-03-31")).difference());
        }
        long ind = reports.incomeStatement(C, Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
        long gaap = reports.incomeStatement(C, Ledger.US_GAAP, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
        assertEquals(50_000_000L, ind - gaap);
    }

    @Test
    void databaseItselfRefusesEditsAndUnbalancedInserts() {
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE fi.journal_entry SET narration = 'x'"));
        assertThrows(DataAccessException.class, () -> jdbc.update("DELETE FROM fi.journal_line"));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "INSERT INTO fi.journal_line (company_code, entry_number, line_no, account_code, debit, credit, txn_currency, txn_debit, txn_credit, rate, group_debit, group_credit) "
                        + "SELECT company_code, number, 99, '160200', 1, 0, 'INR', 1, 0, 1, 1, 0 FROM fi.journal_entry LIMIT 1"));
    }

    @Test
    void concurrentPostingsStayGaplessAndChained() throws Exception {
        int threads = 8;
        int perThread = 5;
        long before = store.entries(C).stream().filter(e -> e.type() == EntryType.STANDARD).count();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Callable<Integer> task = () -> {
                for (int i = 0; i < perThread; i++) {
                    ledger.post(new Draft(C, LocalDate.parse("2026-11-12"), EntryType.STANDARD, EntryScope.ALL, "concurrent", "",
                            List.of(new Draft.DraftLine("160200", 100L, 0L, ""), new Draft.DraftLine("310100", 0L, 100L, "")), null),
                            "load.test");
                }
                return perThread;
            };
            futures.add(pool.submit(task));
        }
        for (Future<Integer> f : futures) f.get();
        pool.shutdown();

        List<JournalEntry> all = store.entries(C);
        assertEquals(before + threads * perThread, all.stream().filter(e -> e.type() == EntryType.STANDARD).count());
        for (int i = 0; i < all.size(); i++) assertEquals(i + 1L, all.get(i).seq());   // no gaps in seq
        assertTrue(ledger.verifyChain(C).ok());                                           // no forks
    }
}
