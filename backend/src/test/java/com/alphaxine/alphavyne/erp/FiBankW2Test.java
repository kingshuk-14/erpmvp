package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.internal.service.BankStatementParser;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 2 bank statements: FI-093 MT940 and CAMT.053 files, FI-094 posting of bank charges and interest from the statement. */
class FiBankW2Test {
    static final String MT940 = "{1:F01BANKINBBAXXX0000000000}{4:\n:20:STMT1\n:25:123456789\n:28C:1/1\n:60F:C260710INR1000,00\n"
            + ":61:2607100710D250,00NCHGNONREF//BK1\n:86:Bank charges for June\n"
            + ":61:2607110711C40,50NINTNONREF//BK2\n:86:Interest on savings\n:62F:C260711INR790,50\n-}";
    static final String CAMT = "<?xml version=\"1.0\"?><Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.053.001.02\"><BkToCstmrStmt><Stmt><Acct><Id><IBAN>IN00123</IBAN></Id><Ccy>INR</Ccy></Acct>"
            + "<Bal><Tp><CdOrPrtry><Cd>OPBD</Cd></CdOrPrtry></Tp><Amt Ccy=\"INR\">1000.00</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal>"
            + "<Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp><Amt Ccy=\"INR\">790.50</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal>"
            + "<Ntry><Amt Ccy=\"INR\">250.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><BookgDt><Dt>2026-07-10</Dt></BookgDt><AcctSvcrRef>BK1</AcctSvcrRef><AddtlNtryInf>Bank charges for June</AddtlNtryInf></Ntry>"
            + "<Ntry><Amt Ccy=\"INR\">40.50</Amt><CdtDbtInd>CRDT</CdtDbtInd><BookgDt><Dt>2026-07-11</Dt></BookgDt><AcctSvcrRef>BK2</AcctSvcrRef><AddtlNtryInf>Interest on savings</AddtlNtryInf></Ntry></Stmt></BkToCstmrStmt></Document>";

    static Doc stmt(FinCoW2Env e, String text, long opening, long closing) {
        return e.create("fi", FiDocTypes.BANKSTMT, m("companyCode", "1000", "bankAccount", "160200", "statementDate", "2026-07-11", "currency", "INR", "openingBalance", opening, "closingBalance", closing, "statementText", text), null);
    }

    static Doc act(FinCoW2Env e, Doc s, String a) { return e.engine.transition("fi", FiDocTypes.BANKSTMT, s.number(), a, Map.of(), e.user); }

    @Test void theParserReadsMt940AndCamtIntoTheSameLines() {
        for (BankStatementParser.Statement s : List.of(BankStatementParser.parse(MT940), BankStatementParser.parse(CAMT))) {
            assertEquals(2, s.lines().size());
            assertEquals(-25_000L, s.lines().get(0).amount());
            assertEquals(4_050L, s.lines().get(1).amount());
            assertEquals(100_000L, s.opening()); assertEquals(79_050L, s.closing());
            assertTrue(s.csv().startsWith("2026-07-10,BK1,Bank charges for June,-250.00\n2026-07-11,BK2,Interest on savings,40.50"), s.csv());
        }
        assertThrows(PlatformException.Invalid.class, () -> BankStatementParser.parse("<!DOCTYPE x [<!ENTITY a SYSTEM \"file:///etc/passwd\">]><Document/>"), "entities and doctype are refused");
        assertThrows(PlatformException.Invalid.class, () -> BankStatementParser.parse(":20:X\n:61:260710D1,234,5NCHG//A\n"));
    }

    @Test void structuredImportNeedsTheFlagAndMatchingBalances() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        Doc off = stmt(e, MT940, 100_000L, 79_050L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> act(e, off, "import")).getMessage().contains("MT940"), "off: the pilot refusal stands");
        e.p.config().values.put(FiW2.CFG_STRUCTURED_IMPORT, true);
        Doc wrong = stmt(e, MT940, 100_000L, 79_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> act(e, wrong, "import")).getMessage().contains("closing balance"));
        Doc ok = act(e, stmt(e, MT940, 100_000L, 79_050L), "import");
        assertEquals("MT940", ok.data().get("sourceFormat"));
        assertEquals(2L, ok.data().get("lineCount"));
        Doc camt = act(e, e.create("fi", FiDocTypes.BANKSTMT, m("companyCode", "1000", "bankAccount", "160200", "statementDate", "2026-08-11", "currency", "INR", "openingBalance", 79_050L, "closingBalance", 79_050L - 25_000L + 4_050L, "statementText", CAMT.replace("1000.00", "790.50").replace("790.50</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal><Ntry>", "581.00</Amt><CdtDbtInd>CRDT</CdtDbtInd></Bal><Ntry>").replace("2026-07-1", "2026-08-1")), null), "import");
        assertEquals("CAMT.053", camt.data().get("sourceFormat"));
    }

    @Test @SuppressWarnings("unchecked") void postingRulesPostChargesAndInterestAndMarkTheLinesMatched() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        e.p.config().values.put(FiW2.CFG_STRUCTURED_IMPORT, true);
        Doc s = act(e, stmt(e, MT940, 100_000L, 79_050L), "import");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> act(e, s, "post_rules")).getMessage().contains("off"));
        e.p.config().values.put(FiW2.CFG_POSTING_RULES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> act(e, s, "post_rules")).getMessage().contains("no active"));
        assertThrows(PlatformException.class, () -> e.refs.create("fi", FiW2.BANK_POSTING_RULE, new Change("R0", true, m("phrase", "x", "direction", "OUT", "counterAccount", "150100")), e.user), "a reconciliation account");
        assertThrows(PlatformException.class, () -> e.refs.create("fi", FiW2.BANK_POSTING_RULE, new Change("R0", true, m("phrase", "x", "direction", "OUT", "counterAccount", "999999")), e.user), "unknown account");
        e.refs.create("fi", FiW2.BANK_POSTING_RULE, new Change("R1", true, m("phrase", "BANK CHARGES", "direction", "OUT", "counterAccount", "550400")), e.user);
        e.refs.create("fi", FiW2.BANK_POSTING_RULE, new Change("R2", true, m("phrase", "interest", "direction", "IN", "counterAccount", "410100")), e.user);
        long before = e.ledgerBalance.applyAsLong("160200");
        Doc posted = act(e, s, "post_rules");
        List<Map<String, Object>> ls = (List<Map<String, Object>>) posted.data().get("stmtLines");
        assertEquals("MATCHED", ls.get(0).get("status")); assertEquals("POSTING_RULE", ls.get(0).get("rule")); assertEquals("R1", ls.get(0).get("postingRule"));
        assertTrue(String.valueOf(ls.get(1).get("item")).startsWith("GL:"));
        assertEquals(before - 25_000L + 4_050L, e.ledgerBalance.applyAsLong("160200"));
        assertEquals(25_000L, e.ledgerBalance.applyAsLong("550400"));
        assertEquals(-4_050L, e.ledgerBalance.applyAsLong("410100"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> act(e, posted, "post_rules")).getMessage().contains("nothing was posted"), "idempotent: matched lines are not posted again");
        assertEquals(before - 25_000L + 4_050L, e.ledgerBalance.applyAsLong("160200"));
    }
}
