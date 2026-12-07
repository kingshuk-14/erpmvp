package harness;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.AuditRecord;
import com.alphaxine.alphavyne.fi.internal.domain.Clearing;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalYearClose;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.domain.PostingRef;
import com.alphaxine.alphavyne.fi.internal.store.JdbcDeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.JdbcSubledgerStore;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalPeriod;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.store.JdbcLedgerStore;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Collects the SQL the Jdbc* repositories would run, without a database: the Q_* constants of the platform stores
 * (reflection) and every statement issued by JdbcLedgerStore (executed against the recording JdbcTemplate stand-in).
 * Output: one statement per line, "label<TAB>sql", for scripts to PREPARE against a real PostgreSQL.
 */
public final class SqlCapture {
    public static void main(String[] a) throws Exception {
        Path classes = Path.of(a[0]);
        Set<String> out = new LinkedHashSet<>();
        try (Stream<Path> s = Files.walk(classes.resolve("com"))) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class") && f.getFileName().toString().startsWith("Jdbc") && !f.toString().contains("$")).sorted()::iterator) {
                Class<?> c = Class.forName(classes.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", ""));
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) && f.getName().startsWith("Q_") && f.getType() == String.class) {
                        f.setAccessible(true);
                        out.add(c.getSimpleName() + "." + f.getName() + "\t" + f.get(null));
                    }
                }
            }
        }
        JdbcTemplate.LOG.clear();
        JdbcLedgerStore st = new JdbcLedgerStore(new JdbcTemplate());
        LocalDate d = LocalDate.parse("2026-11-01");
        String co = "1000";
        st.companies(); st.company(co); st.insertCompany(new Company(co, "INR", "INR", 4, "320200")); st.updateRetainedEarnings(co, "320200");
        st.accounts(); st.insertAccount(new Account("160200", "Bank", AccountType.ASSET, false, "160000", true, "OTHER_BANK", "G_OTHER_CA", null));
        st.assignedAccounts(co); st.assignAccount(co, "160200");
        st.periods(co); st.updatePeriodStatus(co, "2026-11", PeriodStatus.CLOSED); st.insertPeriods(co, List.of(new FiscalPeriod("2026-11", 2026, PeriodStatus.OPEN)));
        st.lockHead(co); st.updateHead(co, 1, "h"); st.nextCounter(co, "JV/26-27");
        JournalEntry e = new JournalEntry(co, 1, "JV/26-27/000001", d, "2026-11", 2026, EntryType.STANDARD, EntryScope.values()[0], "n", "r", "INR", "INR",
                List.of(JournalLine.local("160200", 1, 0, "m", "INR"), new JournalLine("310100", 0, 1, "m", "USD", 0, 1, new java.math.BigDecimal("83.5"), 0, 1, "BP1")),
                "u", Instant.now(), null, "p", "h", 2);
        st.insertEntry(e); st.findEntry(co, "x"); st.entries(co); st.reversals(co);
        for (Ledger l : Ledger.values()) {
            for (LedgerStore.Basis b : LedgerStore.Basis.values()) { st.balances(co, l, d, d, b, true); st.balances(co, l, null, null, b, false); }
            st.openingNet(co, l, "160200", d); st.ledgerLines(co, l, "160200", d, d); st.ledgerLines(co, l, "160200", null, null); st.carryForward(co, 2026, l);
        }
        for (EntryScope sc : EntryScope.values()) { st.scopeBalances(co, sc, d, d); st.scopeBalances(co, sc, null, null); }
        st.closes(co);
        st.insertFiscalYearClose(new FiscalYearClose(co, 2026, Instant.now(), "u", "320200", "YE/26-27/000001"), List.of(new LedgerStore.CarryRow("IND_AS", "160200", 1, 0)));
        st.addAudit(new AuditRecord(Instant.now(), "u", "A", "d")); st.audit();

        JdbcSubledgerStore sub = new JdbcSubledgerStore(new JdbcTemplate());
        sub.insertOpenItem(new OpenItem(0, co, "AR", "BP1", "JV/26-27/000001", 1, "150100", d, "USD", 100, 8350, 100, 8350, "OPEN", null));
        sub.items(co, "AR", "BP1", true); sub.items(co, "AP", null, false); sub.itemsOfEntry(co, "JV/26-27/000001"); sub.lockItems(co, List.of(1L, 2L));
        sub.insertClearing(new Clearing(0, co, "AR", "BP1", "MANUAL", "n", Instant.now(), "u")); sub.updateItem(1, 0, 0, "CLEARED", 1L); sub.updateItem(1, 5, 5, "OPEN", null);

        JdbcDeterminationStore det = new JdbcDeterminationStore(new JdbcTemplate());
        det.events(); det.event("GR_FOR_PO"); det.rules(null); det.rules("GR_FOR_PO"); det.rule(1);
        DeterminationRule rule = new DeterminationRule(0, "GR_FOR_PO", "INVENTORY", "*", "RAW", "*", "*", "*", "160200", "d", true, Instant.now(), "u");
        det.insertRule(rule); det.updateRule(1, "160200", "d", false); det.ruleKeyExists(rule);
        PostingRef ref = new PostingRef(co, "mm", "MM_GR", "5000001", "GR_FOR_PO", "JV/26-27/000001", "u", Instant.now(), "trace");
        det.insertPostingRef(ref); det.postingRef(co, "mm", "MM_GR", "5000001", "GR_FOR_PO"); det.postingRefOfEntry(co, "JV/26-27/000001");
        var recs = new com.alphaxine.alphavyne.platform.records.internal.JdbcRecordStores(new JdbcTemplate()).of("mm");
        var dd = new com.alphaxine.alphavyne.platform.common.records.Doc(0, "PO", "N1", co, "DRAFT", "BP1", d, "INR", 5, java.util.Map.of("a", 1L), "u", Instant.now(), "u", Instant.now(), 0);
        try { recs.insert(dd); } catch (RuntimeException ignored) { } recs.update(dd); recs.find("PO", "N1"); recs.findForUpdate("PO", "N1"); try { recs.getOrCreateForUpdate(dd); } catch (RuntimeException ignored) { }
        recs.list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("PO").company(co).status("DRAFT").partner("BP1").text("x").data("k", "v"));
        recs.list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("PO"));
        int i = 0;
        for (String sql : new LinkedHashSet<>(JdbcTemplate.LOG)) out.add("FiStores#" + (++i) + "\t" + sql);
        for (String line : out) System.out.println(line.replace("\n", " "));
    }
}
