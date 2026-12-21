package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource.Fact;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource.Kind;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-051: operating concern, characteristics, value fields, derivation, transfer and report. */
class CoPaW3Test {
    static CoPsW3Env env() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.refs.create("co", CoPa.CONCERN, new Change("OC", true, m("name", "Services", "currency", "INR", "basis", "COSTING")), e.user);
        for (String[] c : new String[][] {{"CUSTOMER", "CUSTOMER"}, {"PROJECT", "PROJECT"}, {"INDUSTRY", "DERIVED"}, {"REGION", "DERIVED"}})
            e.refs.create("co", CoPa.CHARACTERISTIC, new Change(c[0], true, m("concern", "OC", "name", c[0], "source", c[1])), e.user);
        e.refs.create("co", CoPa.VALUE_FIELD, new Change("REV", true, m("concern", "OC", "name", "Revenue", "sign", "PLUS", "fact", "REVENUE")), e.user);
        e.refs.create("co", CoPa.VALUE_FIELD, new Change("PCOST", true, m("concern", "OC", "name", "Project cost", "sign", "MINUS", "fact", "PROJECT_COST")), e.user);
        e.refs.create("co", CoPa.DERIVATION, new Change("D1", true, m("concern", "OC", "target", "INDUSTRY", "sourceChar", "CUSTOMER", "sourceValue", "BANK*", "targetValue", "FINANCE", "priority", 10L)), e.user);
        e.refs.create("co", CoPa.DERIVATION, new Change("D2", true, m("concern", "OC", "target", "REGION", "sourceChar", "INDUSTRY", "sourceValue", "FINANCE", "targetValue", "WEST", "priority", 20L)), e.user);
        return e;
    }

    static Fact f(Kind k, String ref, String cust, String prj, long amt, String cur) { return new Fact("T", k, ref, LocalDate.parse("2026-11-10"), cur, null, cust, "PROJECT", prj, amt); }

    @Test void nothingIsCreatedWhileTheSwitchIsOffAndConfigurationMustMakeSense() {
        CoPsW3Env e = env();
        e.facts.add(f(Kind.REVENUE, "R1", "BANK1", "P1", 1000, "INR"));
        PlatformException x = assertThrows(PlatformException.class, () -> e.pa.transfer("OC", "1000", null, null, "u"));
        assertTrue(x.getMessage().contains("switched off"));
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoPa.VALUE_FIELD, new Change("BAD", true, m("concern", "OC", "name", "x", "sign", "PLUS", "fact", "ACTUAL")), e.user), "ACTUAL belongs to an account-based concern");
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoPa.DERIVATION, new Change("BAD", true, m("concern", "OC", "target", "NOPE", "sourceChar", "CUSTOMER", "sourceValue", "A", "targetValue", "B", "priority", 1L)), e.user));
        assertThrows(PlatformException.class, () -> e.create("co", CoPa.LINE, m("concern", "OC", "companyCode", "1000", "postingDate", "2026-11-10", "currency", "INR", "source", "x"), null), "lines are not typed by hand");
    }

    @Test @SuppressWarnings("unchecked") void theTransferDerivesCharacteristicsIsIdempotentAndSkipsOtherCurrencies() {
        CoPsW3Env e = env();
        e.p.config().values.put(CoPa.CFG_ENABLED, true);
        e.facts.add(f(Kind.REVENUE, "R1", "BANK1", "P1", 1000, "INR"));
        e.facts.add(f(Kind.REVENUE, "R2", "RETAIL1", "P2", 400, "INR"));
        e.facts.add(f(Kind.PROJECT_COST, "C1", "BANK1", "P1", 300, "INR"));
        e.facts.add(f(Kind.REVENUE, "R3", "BANK1", "P1", 5, "USD"));
        e.facts.add(f(Kind.COGS, "G1", "BANK1", "P1", 5, "INR"));
        Map<String, Object> r = e.pa.transfer("OC", "1000", null, null, "u");
        assertEquals(3L, r.get("created"));
        assertEquals(1L, r.get("skippedOtherCurrency"));
        assertEquals(1L, r.get("skippedNoValueField"));
        assertEquals(0L, e.pa.transfer("OC", "1000", null, null, "u").get("created"), "each fact once");
        Map<String, Object> rep = e.pa.report("OC", "1000", "REGION,CUSTOMER", null, null, null, null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) rep.get("rows");
        assertEquals(2, rows.size());
        Map<String, Object> bank = rows.stream().filter(x -> "BANK1".equals(x.get("CUSTOMER"))).findFirst().orElseThrow();
        assertEquals("WEST", bank.get("REGION"), "BANK* gave FINANCE, FINANCE gave WEST (two steps)");
        assertEquals(700L, bank.get("margin"));
        assertEquals(700L + 400L, rep.get("totalMargin"));
        Map<String, Object> filtered = e.pa.report("OC", "1000", "PROJECT", "REGION", "CUSTOMER=BANK1", null, null);
        assertEquals(1, ((List<?>) filtered.get("rows")).size());
        assertEquals(1, ((List<?>) filtered.get("cells")).size());
        assertTrue(e.pa.reportCsv(rep).contains("MARGIN"));
        assertEquals(3, e.pa.reverseTransfer("OC", "u"));
        assertEquals(0L, e.pa.report("OC", "1000", "CUSTOMER", null, null, null, null).get("lines"));
        assertEquals(3L, e.pa.transfer("OC", "1000", null, null, "u").get("created"), "after a reversal the facts transfer again");
    }

    @Test @SuppressWarnings("unchecked") void anAccountBasedConcernTransfersCostCentreActualsByElementRangeAndDerivesTheSegment() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.p.config().values.put(CoPa.CFG_ENABLED, true);
        e.refs.create("co", CoPa.CONCERN, new Change("AC", true, m("name", "Accounts", "currency", "INR", "basis", "ACCOUNT")), e.user);
        e.refs.create("co", CoPa.CHARACTERISTIC, new Change("PC", true, m("concern", "AC", "name", "Profit centre", "source", "PROFIT_CENTRE", "required", "YES")), e.user);
        e.refs.create("co", CoPa.CHARACTERISTIC, new Change("SEG", true, m("concern", "AC", "name", "Segment", "source", "SEGMENT")), e.user);
        e.refs.create("co", CoPa.VALUE_FIELD, new Change("PEOPLE", true, m("concern", "AC", "name", "People cost", "sign", "MINUS", "fact", "ACTUAL", "elementFrom", "5000", "elementTo", "5099")), e.user);
        e.refs.create("co", CoA1.PC_SEGMENT, new Change("SEG-IT", true, m("name", "IT services")), e.user);
        e.refs.create("co", CoA1.PC_ATTR, new Change("PC-1", true, m("name", "Delivery", "segment", "SEG-IT", "validFrom", "2026-04-01")), e.user);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-X", true, Map.of("name", "X", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-X", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "5010", "amount", 900L, "currency", "INR"), null);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-X", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "6000", "amount", 50L, "currency", "INR"), null);
        Map<String, Object> r = e.pa.transfer("AC", "1000", null, null, "u");
        assertEquals(1L, r.get("created"));
        assertEquals(1L, r.get("skippedNoValueField"), "element 6000 is in no range");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) e.pa.report("AC", "1000", "SEG", null, null, null, null).get("rows");
        assertEquals("SEG-IT", rows.get(0).get("SEG"));
        assertEquals(-900L, rows.get(0).get("margin"));
    }
}
