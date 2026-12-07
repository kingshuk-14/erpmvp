package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmConfigKeys;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.crm.internal.service.CrmRules;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CRM over the real services (in-memory stores): scoring, conversion, pipeline and forecast, hand-off to Sales and on to cash, tickets with SLA, campaign response, customer 360. */
class CrmScenarioTest {
    static O2cScenarioTest.Fixture fixture() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        for (Object[] s : new Object[][] {{"PROSPECTING", 1000L}, {"PROPOSAL", 5000L}, {"NEGOTIATION", 7500L}})
            f.e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change((String) s[0], true, Map.of("name", s[0] + " (test)", "sequence", 1L, "probabilityBp", s[1])), f.e.user);
        f.e.refs.create("crm", CrmDocTypes.SLA_POLICY, new ReferenceService.Change("SLA-HIGH", true, Map.of("name", "High (test)", "priority", "HIGH", "responseHours", 4L, "resolveHours", 24L)), f.e.user);
        return f;
    }

    static Doc lead(ErpEnv e, String name, String source, Object... more) {
        Map<String, Object> h = ErpEnv.m("name", name, "source", source, "email", name.toLowerCase().replace(' ', '.') + "@example.test", "phone", "+91 90000 00000", "organisation", name + " Pvt Ltd (demo)");
        for (int i = 0; i < more.length; i += 2) h.put((String) more[i], more[i + 1]);
        return e.create("crm", CrmDocTypes.LEAD, h, null);
    }

    @Test void leadScoreIsAnExplainedPointsTableThatReactsToConfigurationAndActivities() {
        O2cScenarioTest.Fixture f = fixture();
        ErpEnv e = f.e;
        Doc l = lead(e, "Asha Rao", "REFERRAL");
        assertEquals(50L, Data.lng(l.data(), "score"));   // 10 email + 5 phone + 5 organisation + 30 referral
        assertEquals("WARM", l.data().get("scoreBand"));
        assertEquals(4, ((List<?>) l.data().get("scoreReasons")).size());
        assertEquals("COLD", lead(e, "Cold Caller", "COLD", "email", "x@example.test", "phone", null).data().get("scoreBand").equals("COLD") ? "COLD" : "?");
        // estimated value rule is off until a threshold is configured
        assertEquals(50L, Data.lng(lead(e, "Big Spender", "REFERRAL", "estimatedValue", 5_000_000L).data(), "score"));
        e.p.config().values.put(CrmConfigKeys.VALUE_MIN, 1_000_000L);
        Doc big = lead(e, "Big Spender Two", "REFERRAL", "estimatedValue", 5_000_000L);
        assertEquals(70L, Data.lng(big.data(), "score"));
        assertEquals("HOT", big.data().get("scoreBand"));
        // completed activities add points after a rescore (capped)
        for (int i = 0; i < 2; i++) {
            Doc a = e.create("crm", CrmDocTypes.ACTIVITY, ErpEnv.m("type", "CALL", "subject", "Intro call " + i, "relatedKind", "LEAD", "relatedNumber", l.number(), "dueDate", "2026-11-20"), null);
            e.engine.transition("crm", CrmDocTypes.ACTIVITY, a.number(), "complete", Map.of("outcome", "interested"), e.user);
        }
        assertEquals(60L, Data.lng(e.crm.rescore(l.number(), e.user).data(), "score"));
        assertEquals("HOT", e.crm.rescore(l.number(), e.user).data().get("scoreBand"));
        assertThrows(PlatformException.Invalid.class, () -> lead(e, "Bad Mail", "WEB", "email", "not-an-email"));
    }

    @Test void leadConversionCreatesOpportunityAndContactOnce() {
        O2cScenarioTest.Fixture f = fixture();
        ErpEnv e = f.e;
        Doc l = lead(e, "Ravi Iyer", "EVENT");
        e.act("crm", CrmDocTypes.LEAD, l.number(), "qualify", e.user);
        Map<String, Object> r = e.crm.convertLead(new CrmFlows.ConvertRequest(l.number(), f.customer, null, "PROSPECTING", "INR", "2026-12-31"), e.user);
        assertEquals("CONVERTED", e.engine.get("crm", CrmDocTypes.LEAD, l.number(), e.user).status());
        Doc opp = e.engine.get("crm", CrmDocTypes.OPPORTUNITY, (String) r.get("opportunity"), e.user);
        assertEquals(f.customer, opp.partnerId());
        assertEquals(1000L, Data.lng(opp.data(), "probabilityBp"));
        Doc contact = e.engine.get("crm", CrmDocTypes.CONTACT, (String) r.get("contact"), e.user);
        assertEquals("Ravi Iyer", contact.data().get("name"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.crm.convertLead(new CrmFlows.ConvertRequest(l.number(), f.customer, null, "PROSPECTING", "INR", null), e.user)).getMessage().contains("CONVERTED"));
        assertTrue(e.p.links().flow(new DocumentRef("CRM_LEAD", l.number()), 20).stream().anyMatch(x -> x.target().type().equals("CRM_OPPORTUNITY")));
        // an inactive stage is refused
        e.refs.update("crm", CrmDocTypes.PIPELINE_STAGE, "PROPOSAL", new ReferenceService.Change("PROPOSAL", false, Map.of("name", "Proposal (test)", "sequence", 1L, "probabilityBp", 5000L)), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, opp.number(), "set_stage", Map.of("stage", "PROPOSAL"), e.user));
    }

    @Test void pipelineForecastWeightsByStageAndHandoffRunsThroughSalesToCash() {
        O2cScenarioTest.Fixture f = fixture();
        ErpEnv e = f.e;
        Doc opp = e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Widgets for the customer", "customer", f.customer, "stage", "PROSPECTING", "currency", "INR", "expectedClose", "2026-12-15"),
                List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA", "unitPrice", 10_000L)));
        assertEquals(100_000L, opp.amount());
        assertEquals(10_000L, Data.lng(opp.data(), "weightedAmount"));
        Doc moved = e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, opp.number(), "set_stage", Map.of("stage", "NEGOTIATION"), e.user);
        assertEquals(75_000L, Data.lng(moved.data(), "weightedAmount"));
        Doc lost = e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Lost deal", "customer", f.customer, "stage", "PROPOSAL", "currency", "INR", "expectedClose", "2027-01-10"), List.of(ErpEnv.m("material", f.goods, "qty", 1L, "uom", "EA", "unitPrice", 50_000L)));
        Map<String, Object> fc = e.crm.forecast(e.user);
        assertEquals(2, ((List<?>) fc.get("byStage")).size());
        long weighted = ((List<?>) fc.get("byStage")).stream().mapToLong(x -> Data.lng((Map<String, Object>) x, "weighted")).sum();
        assertEquals(75_000L + 25_000L, weighted);
        e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, lost.number(), "lose", Map.of("reason", "price"), e.user);
        assertEquals(75_000L, ((List<?>) e.crm.forecast(e.user).get("byStage")).stream().mapToLong(x -> Data.lng((Map<String, Object>) x, "weighted")).sum());
        // a quotation from the open opportunity, priced by the Sales conditions (customer discount 10%)
        assertThrows(PlatformException.Conflict.class, () -> e.crm.handoff(new CrmFlows.HandoffRequest(opp.number(), "ORDER", "1000", "1010", "0001", "INR", null), e.user));
        Map<String, Object> q = e.crm.handoff(new CrmFlows.HandoffRequest(opp.number(), "QUOTATION", "1000", "1010", null, "INR", null), e.user);
        Doc quote = e.engine.get("sd", SdDocTypes.QUOTATION, (String) q.get("number"), e.user);
        assertEquals(90_000L, quote.amount());
        assertEquals(opp.number(), quote.data().get("opportunity"));
        e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, opp.number(), "win", Map.of(), e.user);
        Map<String, Object> o = e.crm.handoff(new CrmFlows.HandoffRequest(opp.number(), "ORDER", "1000", "1010", "0001", "INR", true), e.user);
        Doc order = e.engine.get("sd", SdDocTypes.ORDER, (String) o.get("number"), e.user);
        assertEquals(100_000L, order.amount(), "the opportunity's own prices were asked for");
        assertEquals(List.of(q.get("number"), o.get("number")), e.engine.get("crm", CrmDocTypes.OPPORTUNITY, opp.number(), e.user).data().get("salesDocuments"));
        assertTrue(e.p.links().flow(new DocumentRef("CRM_OPPORTUNITY", opp.number()), 20).stream().anyMatch(x -> x.target().type().equals("SD_ORDER")));
        // lead-to-cash: confirm, deliver, bill; the customer 360 shows it all
        e.act("sd", SdDocTypes.ORDER, order.number(), "confirm", e.user);
        Doc billed = f.billed(f.delivered(e.engine.get("sd", SdDocTypes.ORDER, order.number(), e.user)), null);
        Map<String, Object> c360 = e.crm.customer360(f.customer, "1000", e.user);
        assertEquals(100_000L, ((Number) c360.get("receivableBalance")).longValue());
        assertEquals(1, ((List<?>) ((Map<?, ?>) c360.get("sales")).get("billing")).size());
        assertEquals(2, ((List<?>) c360.get("opportunities")).size());
        assertEquals(billed.amount(), 100_000L);
        // an opportunity without a customer cannot be won
        Doc nocust = e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Unknown buyer", "stage", "PROSPECTING", "currency", "INR"), null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, nocust.number(), "win", Map.of(), e.user)).getMessage().contains("customer account"));
    }

    @Test void ticketsGetSlaDeadlinesFromThePolicyAndTheOverviewShowsRiskAndBreach() {
        O2cScenarioTest.Fixture f = fixture();
        ErpEnv e = f.e;
        Doc t = e.create("crm", CrmDocTypes.TICKET, ErpEnv.m("subject", "Delivery is late", "customer", f.customer, "priority", "HIGH"), null);
        assertEquals("SLA-HIGH", t.data().get("slaPolicy"));
        assertEquals("2026-11-19T13:30:00Z", String.valueOf(t.data().get("respondBy")).replaceAll("\\.\\d+Z$", "Z"));
        assertEquals("2026-11-20T09:30:00Z", String.valueOf(t.data().get("resolveBy")).replaceAll("\\.\\d+Z$", "Z"));
        Clock base = e.p.clock();
        Map<String, Object> now = e.crm.slaOverview(e.user).get(0);
        assertEquals("OK", now.get("response")); assertEquals("OK", now.get("resolution"));
        CrmRules later = new CrmRules(e.p.records(), e.p.config(), Clock.offset(base, Duration.ofHours(4).plusMinutes(5)));
        assertEquals("BREACHED", later.slaState(t).get("response"));
        assertEquals("OK", later.slaState(t).get("resolution"));
        assertEquals("AT_RISK", new CrmRules(e.p.records(), e.p.config(), Clock.offset(base, Duration.ofHours(20))).slaState(t).get("resolution"));
        assertEquals("BREACHED", new CrmRules(e.p.records(), e.p.config(), Clock.offset(base, Duration.ofHours(25))).slaState(t).get("resolution"));
        Doc started = e.act("crm", CrmDocTypes.TICKET, t.number(), "start", e.user);
        assertEquals("DONE", later.slaState(started).get("response"));
        Doc resolved = e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resolve", Map.of("resolution", "Re-dispatched"), e.user);
        assertEquals(true, resolved.data().get("responseSlaMet"));
        assertEquals(true, resolved.data().get("resolveSlaMet"));
        assertEquals("CLOSED", e.act("crm", CrmDocTypes.TICKET, t.number(), "close", e.user).status());
        assertTrue(e.crm.slaOverview(e.user).isEmpty(), "closed tickets leave the overview");
    }

    @Test void campaignResponseCountsLeadsAndWonValue() {
        O2cScenarioTest.Fixture f = fixture();
        ErpEnv e = f.e;
        Doc c = e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Trade fair (demo)", "channel", "EVENT", "startDate", "2026-11-01", "endDate", "2026-11-30", "budget", 90_000L), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("crm", CrmDocTypes.CAMPAIGN, ErpEnv.m("name", "Backwards", "startDate", "2026-11-30", "endDate", "2026-11-01"), null));
        Doc a = lead(e, "Lead A", "CAMPAIGN", "campaign", c.number());
        lead(e, "Lead B", "CAMPAIGN", "campaign", c.number());
        Map<String, Object> conv = e.crm.convertLead(new CrmFlows.ConvertRequest(a.number(), f.customer, null, "PROSPECTING", "INR", null), e.user);
        e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, (String) conv.get("opportunity"), "win", Map.of(), e.user);
        Map<String, Object> r = e.crm.campaignResponse(c.number(), e.user);
        assertEquals(2L, r.get("leads"));
        assertEquals(1L, r.get("opportunitiesWon"));
        assertEquals(45_000L, r.get("costPerLead"));
        assertFalse(((Map<?, ?>) r.get("leadsByStatus")).isEmpty());
    }
}
