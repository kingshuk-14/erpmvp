package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B2 CRM over the real hooks (in-memory stores): win/loss (CRM-019), team and credit (CRM-018), ticket classification (CRM-035), satisfaction (CRM-040), record visibility (CRM-047), field history (CRM-051). */
class B2CrmTest {
    static final class Fix {
        final B2Env e = B2Env.inMemory();
        final String mat = e.material("Consulting", "EA");
        final String cust = e.partner("CUSTOMER");

        Fix() { ref(CrmDocTypes.PIPELINE_STAGE, "PROPOSAL", Map.of("name", "Proposal (test)", "sequence", 3L, "probabilityBp", 5000L)); }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("crm", kind, new Change(code, true, data), e.user); }

        Doc opp(Map<String, Object> extra) {
            Map<String, Object> h = m("name", "Managed service", "stage", "PROPOSAL", "currency", "INR", "estimatedValue", 1_000_000L, "customer", cust);
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.OPPORTUNITY, h, List.of(m("material", mat, "qty", 1L, "uom", "EA", "unitPrice", 1_000_000L)));
        }

        Doc ticket(Map<String, Object> extra) {
            Map<String, Object> h = m("subject", "Line down", "priority", "HIGH", "customer", cust);
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.TICKET, h, null);
        }

        Doc act(String kind, String number, String action, Map<String, Object> p) { return e.engine.transition("crm", kind, number, action, p, e.user); }
    }

    private static final LocalDate FROM = LocalDate.of(2026, 1, 1), TO = LocalDate.of(2026, 12, 31);

    @Test void winLossNeedsAReasonOnlyWhenSwitchedOnAndIsAnalysedByReasonAndCompetitor() {
        Fix f = new Fix();
        f.ref(CrmB2.LOSS_REASON, "PRICE", Map.of("name", "Price too high", "reasonGroup", "PRICE"));
        f.ref(CrmB2.COMPETITOR, "ACME", Map.of("name", "Acme Systems"));
        Doc free = f.opp(Map.of());
        assertEquals("LOST", f.act(CrmDocTypes.OPPORTUNITY, free.number(), "lose", Map.of("reason", "budget")).status(), "switch off: no reason code needed");
        f.cfg(CrmB2.CFG_WINLOSS, true);
        Doc o = f.opp(Map.of());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(CrmDocTypes.OPPORTUNITY, o.number(), "lose", Map.of("reason", "budget"))).getMessage().contains("lossReasonCode"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(CrmDocTypes.OPPORTUNITY, o.number(), "lose", Map.of("reason", "x", "lossReasonCode", "NOPE")));
        Doc lost = f.act(CrmDocTypes.OPPORTUNITY, o.number(), "lose", Map.of("reason", "x", "lossReasonCode", "PRICE", "competitor", "ACME"));
        assertEquals("PRICE", lost.data().get("lossReasonCode"));
        assertEquals("ACME", lost.data().get("competitor"));
        Map<String, Object> r = f.e.crmB2.winLoss(FROM, TO, f.e.user);
        assertEquals(2L, r.get("lost"));
        assertEquals(1L, r.get("lossesWithoutReasonCode"), "the one lost before the switch");
        assertEquals(1, ((List<?>) r.get("byCompetitor")).size());
    }

    @Test void teamSharesCapAtTenThousandAndTheOwnerKeepsTheRest() {
        Fix f = new Fix();
        Doc o = f.opp(Map.of("owner", "owner.one"));
        Map<String, Object> m1 = m("opportunity", o.number(), "user", "eng.a", "role", "SALES_ENGINEER", "splitBp", 2000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.OPP_TEAM, m1, null)).getMessage().contains("not switched on"));
        f.cfg(CrmB2.CFG_TEAM, true);
        f.e.create("crm", CrmB2.OPP_TEAM, m1, null);
        f.e.create("crm", CrmB2.OPP_TEAM, m("opportunity", o.number(), "user", "eng.b", "role", "PRE_SALES", "splitBp", 1000L), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.OPP_TEAM, m("opportunity", o.number(), "user", "eng.a", "role", "OTHER", "splitBp", 100L), null), "already on the team");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.OPP_TEAM, m("opportunity", o.number(), "user", "eng.c", "role", "OTHER", "splitBp", 8000L), null), "total over 10000");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.OPP_TEAM, m("opportunity", o.number(), "user", "owner.one", "role", "OTHER", "splitBp", 100L), null), "the owner is not a member");
        f.act(CrmDocTypes.OPPORTUNITY, o.number(), "win", Map.of());
        Map<String, Object> c = f.e.crmB2.salesCredit(FROM, TO, f.e.user);
        assertEquals(true, c.get("balanced"));
        assertEquals(1_000_000L, c.get("creditedTotal"));
        List<?> rows = (List<?>) c.get("rows");
        assertEquals(3, rows.size());
        assertTrue(rows.stream().anyMatch(x -> "owner.one".equals(((Map<?, ?>) x).get("user")) && Long.valueOf(700_000L).equals(((Map<?, ?>) x).get("credit"))), "owner keeps 70%");
    }

    @Test void ticketsMustBeClassifiedToResolveWhenSwitchedOnAndAnalysisCountsThem() {
        Fix f = new Fix();
        f.ref(CrmB2.TICKET_CATEGORY, "NETWORK", Map.of("name", "Network"));
        f.ref(CrmB2.TICKET_CATEGORY, "VPN", Map.of("name", "VPN", "parent", "NETWORK"));
        f.ref(CrmB2.TICKET_CATEGORY, "BILLING", Map.of("name", "Billing"));
        Doc t0 = f.ticket(Map.of());
        f.act(CrmDocTypes.TICKET, t0.number(), "start", Map.of());
        assertEquals("RESOLVED", f.act(CrmDocTypes.TICKET, t0.number(), "resolve", Map.of("resolution", "ok")).status(), "switch off: unclassified is fine");
        f.cfg(CrmB2.CFG_CLASSIFY, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.ticket(Map.of("category", "BILLING", "subCategory", "VPN"))).getMessage().contains("does not belong"));
        Doc t = f.ticket(Map.of());
        f.act(CrmDocTypes.TICKET, t.number(), "start", Map.of());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(CrmDocTypes.TICKET, t.number(), "resolve", Map.of("resolution", "ok"))).getMessage().contains("Classify"));
        Doc ok = f.ticket(Map.of("category", "NETWORK", "subCategory", "VPN", "ticketKind", "INCIDENT", "rootCause", "licence"));
        f.act(CrmDocTypes.TICKET, ok.number(), "start", Map.of());
        assertEquals("RESOLVED", f.act(CrmDocTypes.TICKET, ok.number(), "resolve", Map.of("resolution", "renewed")).status());
        Map<String, Object> a = f.e.crmB2.ticketAnalysis(FROM, TO, f.e.user);
        assertEquals(3L, a.get("tickets"));
        assertEquals(2L, a.get("unclassified"));
    }

    @Test void oneSatisfactionResultPerResolvedTicketAndTheAverageIsReported() {
        Fix f = new Fix();
        Doc t = f.ticket(Map.of());
        Map<String, Object> s = m("ticket", t.number(), "score", 4L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.CSAT, s, null), "switched off");
        f.cfg(CrmB2.CFG_CSAT, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.CSAT, s, null)).getMessage().contains("resolved or closed"));
        f.act(CrmDocTypes.TICKET, t.number(), "start", Map.of());
        f.act(CrmDocTypes.TICKET, t.number(), "resolve", Map.of("resolution", "ok"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.CSAT, m("ticket", t.number(), "score", 6L), null));
        f.e.create("crm", CrmB2.CSAT, s, null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.CSAT, m("ticket", t.number(), "score", 2L), null), "one per ticket");
        Map<String, Object> r = f.e.crmB2.csat(FROM, TO, f.e.user);
        assertEquals(1L, r.get("surveys"));
        assertEquals(400L, r.get("averageHundredths"));
        assertEquals(10_000L, r.get("satisfiedBp"));
    }

    @Test void recordLevelVisibilityHidesOthersRecordsOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        Doc o = f.opp(Map.of("owner", "owner.one"));
        Principal other = new Principal("u-2", "other.user", "Other", Set.of("crm.opportunity.read"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        assertEquals(o.number(), f.e.engine.get("crm", CrmDocTypes.OPPORTUNITY, o.number(), other).number(), "switch off: everyone sees it");
        f.cfg(CrmB2.CFG_RECORD_ACCESS, true);
        assertFalse(f.e.engine.list("crm", CrmDocTypes.OPPORTUNITY, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(100), other).stream().anyMatch(d -> d.number().equals(o.number())));
        assertTrue(f.e.engine.list("crm", CrmDocTypes.OPPORTUNITY, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(100), f.e.user).stream().anyMatch(d -> d.number().equals(o.number())), "the creator still sees it");
        f.cfg(CrmB2.CFG_TEAM, true);
        f.e.create("crm", CrmB2.OPP_TEAM, m("opportunity", o.number(), "user", "other.user", "role", "PRE_SALES", "splitBp", 0L), null);
        assertTrue(f.e.engine.list("crm", CrmDocTypes.OPPORTUNITY, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).limit(100), other).stream().anyMatch(d -> d.number().equals(o.number())), "a team member sees it");
    }

    @Test void fieldHistoryKeepsWhoChangedWhatOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        Doc o = f.opp(Map.of());
        f.e.engine.update("crm", CrmDocTypes.OPPORTUNITY, o.number(), m("name", "Renamed deal", "stage", "PROPOSAL", "currency", "INR", "estimatedValue", 1_000_000L, "customer", f.cust), null, null, f.e.user);
        assertTrue(f.e.crmB2.history(CrmDocTypes.OPPORTUNITY, o.number(), f.e.user).get("rows") instanceof List<?> l && l.isEmpty(), "switch off: nothing kept");
        f.cfg(CrmB2.CFG_HISTORY, true);
        f.e.engine.update("crm", CrmDocTypes.OPPORTUNITY, o.number(), m("name", "Renamed again", "stage", "PROPOSAL", "currency", "INR", "estimatedValue", 1_000_000L, "customer", f.cust), null, null, f.e.user);
        f.act(CrmDocTypes.OPPORTUNITY, o.number(), "win", Map.of());
        List<?> rows = (List<?>) f.e.crmB2.history(CrmDocTypes.OPPORTUNITY, o.number(), f.e.user).get("rows");
        assertEquals(2, rows.size(), String.valueOf(rows));
        Map<?, ?> first = (Map<?, ?>) rows.get(0);
        assertEquals("transition", first.get("field"));
        assertEquals("OPEN", first.get("from"));
        assertEquals("win", first.get("to"));
        assertEquals("sales.user", first.get("by"));
        assertEquals("name", ((Map<?, ?>) rows.get(1)).get("field"));
    }
}
