package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CRM-002 account hierarchies, CRM-006 churn and renewal risk, CRM-005 touches, multi-touch attribution, programmes and channels (in-memory real services, hand-computed). */
class CrmCommercialTest {
    private static SalesExtFixture fixture() {
        SalesExtFixture f = new SalesExtFixture();
        for (Object[] s : new Object[][] {{"PROSPECTING", 1000L}, {"PROPOSAL", 5000L}})
            f.e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change((String) s[0], true, Map.of("name", s[0] + " (test)", "sequence", 1L, "probabilityBp", s[1])), f.e.user);
        f.e.refs.create("crm", CrmDocTypes.SLA_POLICY, new ReferenceService.Change("SLA-HIGH", true, Map.of("name", "High (test)", "priority", "HIGH", "responseHours", 4L, "resolveHours", 24L)), f.e.user);
        return f;
    }

    private static Doc link(SalesExtFixture f, String parent, String child) {
        return f.e.create("crm", CrmDocTypes.ACCOUNT_LINK, ErpEnv.m("parent", parent, "child", child, "relation", "SUBSIDIARY"), null);
    }

    private static Doc opp(SalesExtFixture f, String customer, long value) {
        return f.e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Deal " + value, "customer", customer, "stage", "PROPOSAL", "currency", "INR", "estimatedValue", value), null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void hierarchyRefusesCyclesAndSecondParentsAndTheGroupViewAddsUpTheTree() {
        SalesExtFixture f = fixture();
        String a = f.customer, b = f.other, c = f.e.partner("CUSTOMER"), d = f.e.partner("CUSTOMER");
        link(f, a, b); link(f, a, c); link(f, b, d);
        assertThrows(PlatformException.Invalid.class, () -> link(f, d, a), "d is below a: a cycle");
        assertThrows(PlatformException.Invalid.class, () -> link(f, a, a), "own parent");
        PlatformException.Invalid second = assertThrows(PlatformException.Invalid.class, () -> link(f, c, d));
        assertTrue(second.getMessage().contains("already has the parent " + b), second.getMessage());
        assertEquals(List.of(b, a), f.e.crmAccounts.group(d, null, f.e.user).get("ancestors"));
        opp(f, b, 50_000L); opp(f, d, 30_000L); opp(f, c, 7_000L);
        Map<String, Object> g = f.e.crmAccounts.group(b, null, f.e.user);
        assertEquals(2, ((List<Object>) g.get("accounts")).size(), "b and d; not a or c");
        Map<String, Object> totals = (Map<String, Object>) g.get("totals");
        assertEquals(80_000L, Data.lng(((List<Map<String, Object>>) totals.get("openPipelineByCurrency")).get(0), "amount"));
        assertEquals(a, g.get("topAccount"));
        Doc first = f.e.engine.list("crm", CrmDocTypes.ACCOUNT_LINK, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.ACCOUNT_LINK), f.e.user).get(0);
        f.e.engine.transition("crm", CrmDocTypes.ACCOUNT_LINK, first.number(), "end", Map.of(), f.e.user);
        assertEquals(List.of(), f.e.crmAccounts.group(Data.str(first.data(), "child"), null, f.e.user).get("ancestors"), "an ended relationship leaves the tree");
        link(f, c, Data.str(first.data(), "child"));   // the child may now have a new parent
    }

    @Test
    @SuppressWarnings("unchecked")
    void churnRiskIsAnExplainedPointsTable() {
        SalesExtFixture f = fixture();
        Map<String, Object> r = f.e.crmAccounts.churnRisk(f.customer, null, f.e.user);
        assertEquals(20L, Data.lng(r, "score"), "only the quiet-account rule fires");
        assertEquals("LOW", r.get("band"));
        f.e.create("crm", CrmDocTypes.TICKET, ErpEnv.m("subject", "Line down", "customer", f.customer, "priority", "HIGH"), null);
        r = f.e.crmAccounts.churnRisk(f.customer, null, f.e.user);
        assertEquals(40L, Data.lng(r, "score")); assertEquals("MEDIUM", r.get("band"));
        Doc p = f.e.create("sd", SdExt.SUBSCRIPTION, ErpEnv.m("companyCode", "1000", "customer", f.customer, "currency", "INR", "startDate", "2026-04-01", "endDate", "2026-12-31", "frequency", "MONTHLY"), List.of(ErpEnv.m("description", "Support", "qty", 1L, "unitPrice", 1_000L)));
        f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "activate", Map.of(), f.e.user);
        r = f.e.crmAccounts.churnRisk(f.customer, null, f.e.user);
        assertEquals(70L, Data.lng(r, "score"), "20 quiet + 20 ticket + 30 renewal");
        assertEquals("HIGH", r.get("band"));
        assertEquals(3, ((List<Object>) r.get("reasons")).size());
        // the thresholds and weights are configuration
        f.e.p.config().values.put("crm.churn.points_renewal", 0L);
        assertEquals(40L, Data.lng(f.e.crmAccounts.churnRisk(f.customer, null, f.e.user), "score"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void touchesAttributeWonValueByModelAndRollUpProgrammesAndChannels() {
        SalesExtFixture f = fixture();
        Doc c1 = f.e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Spring programme", "channel", "EMAIL", "budget", 10_000L), null);
        Doc c2 = f.e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Trade show", "channel", "EVENT", "budget", 20_000L), null);
        Doc c3 = f.e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Follow-up mails", "channel", "EMAIL", "budget", 5_000L, "parentCampaign", c1.number()), null);
        for (Object[] t : new Object[][] {{c1, "2026-10-01"}, {c2, "2026-10-15"}, {c3, "2026-11-10"}, {c2, "2026-12-01"}})
            f.e.create("crm", CrmDocTypes.TOUCH, ErpEnv.m("campaign", ((Doc) t[0]).number(), "customer", f.customer, "touchDate", t[1], "type", "EMAIL"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmDocTypes.TOUCH, ErpEnv.m("campaign", c1.number(), "touchDate", "2026-10-01", "type", "CALL"), null), "a touch needs a customer or a lead");
        Doc won = opp(f, f.customer, 100_000L);
        f.e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, won.number(), "win", Map.of(), f.e.user);
        Doc cold = opp(f, f.other, 20_000L);
        f.e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, cold.number(), "win", Map.of(), f.e.user);

        Map<String, Object> linear = f.e.attribution.campaign(c2.number(), "LINEAR", f.e.user);
        assertEquals(33_333L, Data.lng(((List<Map<String, Object>>) linear.get("attribution")).get(0), "attributedWonValue"), "100,000 over three touches before the win: the 2026-12-01 touch is after it; the remainder 1 goes to the earliest touch");
        assertEquals(20_000L, Data.lng(((List<Map<String, Object>>) linear.get("unattributedWon")).get(0), "wonValue"));
        Map<String, Object> programme = f.e.attribution.campaign(c1.number(), "LINEAR", f.e.user);
        assertEquals(List.of(c1.number(), c3.number()), programme.get("campaigns"));
        assertEquals(66_667L, Data.lng(((List<Map<String, Object>>) programme.get("attribution")).get(0), "attributedWonValue"), "33,334 + 33,333");
        assertEquals(15_000L, Data.lng(programme, "budget"));
        assertEquals(100_000L, Data.lng(((List<Map<String, Object>>) f.e.attribution.campaign(c1.number(), "FIRST", f.e.user).get("attribution")).get(0), "attributedWonValue"));
        assertEquals(100_000L, Data.lng(((List<Map<String, Object>>) f.e.attribution.campaign(c3.number(), "LAST", f.e.user).get("attribution")).get(0), "attributedWonValue"));
        List<Map<String, Object>> ch = (List<Map<String, Object>>) f.e.attribution.channels("LINEAR", f.e.user).get("channels");
        Map<String, Object> email = ch.stream().filter(x -> "EMAIL".equals(x.get("channel"))).findFirst().orElseThrow();
        assertEquals(2L, Data.lng(email, "campaigns"));
        assertEquals(66_667L, Data.lng(((List<Map<String, Object>>) email.get("attribution")).get(0), "attributedWonValue"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.attribution.campaign(c1.number(), "MAGIC", f.e.user));
    }
}
