package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.internal.config.CrmA1Config;
import com.alphaxine.alphavyne.crm.internal.service.BusinessTime;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 CRM over the real services (in-memory stores): owners, teams, accounts, entitlements, business-hours SLA with pause, queues, quotes, renewals, mass update and export. */
class CrmA1Test {
    private final TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));   // a Thursday
    private final ErpEnv e = ErpEnv.inMemory(clock);
    private final com.alphaxine.alphavyne.crm.internal.service.AccountPromotion promo = new com.alphaxine.alphavyne.crm.internal.service.AccountPromotion(e.p.records(), e.p.config(), clock, e.p.audit());

    private void stage() { e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change("PROPOSAL", true, Map.of("name", "Proposal (test)", "sequence", 1L, "probabilityBp", 5000L)), e.user); }

    private void ref(String kind, String code, Map<String, Object> data) { e.refs.create("crm", kind, new ReferenceService.Change(code, true, data), e.user); }

    private Doc ticket(String customer, Map<String, Object> extra) {
        Map<String, Object> h = ErpEnv.m("subject", "Line down", "customer", customer, "priority", "HIGH");
        h.putAll(extra);
        return e.create("crm", CrmDocTypes.TICKET, h, null);
    }

    @Test
    void businessTimeSkipsNightsWeekendsAndHolidays() {
        BusinessTime bt = BusinessTime.parse("MON,TUE,WED,THU,FRI", "09:00", "17:00", "UTC", "2026-11-20");
        assertEquals(Instant.parse("2026-11-19T14:00:00Z"), bt.add(Instant.parse("2026-11-19T10:00:00Z"), 240));
        assertEquals(Instant.parse("2026-11-24T10:00:00Z"), bt.add(Instant.parse("2026-11-19T10:00:00Z"), 960), "Friday is a holiday, then the weekend");
        assertEquals(360, bt.between(Instant.parse("2026-11-19T12:00:00Z"), Instant.parse("2026-11-23T10:00:00Z")));
        assertThrows(IllegalArgumentException.class, () -> BusinessTime.parse("MON", "17:00", "09:00", "UTC", null));
    }

    @Test
    void ownerDefaultsReassignKeepsTheStatusAndLeavesAHistory() {
        stage();
        Doc lead = e.create("crm", CrmDocTypes.LEAD, ErpEnv.m("name", "A. Sharma (demo)", "source", "WEB"), null);
        assertEquals("sales.user", Data.str(lead.data(), "owner"));
        e.engine.transition("crm", CrmDocTypes.LEAD, lead.number(), "qualify", Map.of(), e.user);
        Doc r = e.engine.transition("crm", CrmDocTypes.LEAD, lead.number(), "reassign", Map.of("owner", "other.rep", "reason", "territory"), e.user);
        assertEquals("QUALIFIED", r.status(), "reassign does not move the lead back");
        assertEquals("other.rep", Data.str(r.data(), "owner"));
        assertEquals(1, ((List<?>) r.data().get("ownerHistory")).size());
        e.p.config().values.put(CrmA1Config.OWNER_DEFAULT, false);
        assertEquals(null, Data.str(e.create("crm", CrmDocTypes.LEAD, ErpEnv.m("name", "B (demo)", "source", "WEB"), null).data(), "owner"));
    }

    @Test
    void teamRefusesDuplicatesAndASecondOwner() {
        String c = e.partner("CUSTOMER");
        e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", c, "user", "rep.one", "role", "OWNER"), null);
        assertThrows(PlatformException.Conflict.class, () -> e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", c, "user", "rep.two", "role", "OWNER"), null));
        e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", c, "user", "rep.two", "role", "SUPPORT"), null);
        assertThrows(PlatformException.Conflict.class, () -> e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", c, "user", "rep.two", "role", "SUPPORT"), null));
    }

    @Test
    void accountLifecycleAndAutomaticPromotionIsOffByDefault() {
        String c = e.partner("CUSTOMER");
        Doc a = e.create("crm", CrmA1Types.ACCOUNT, ErpEnv.m("customer", c), null);
        assertEquals("PROSPECT", a.status());
        assertThrows(PlatformException.Conflict.class, () -> e.create("crm", CrmA1Types.ACCOUNT, ErpEnv.m("customer", c), null));
        promo.onOrderConfirmed(c);
        assertEquals("PROSPECT", e.engine.get("crm", CrmA1Types.ACCOUNT, a.number(), e.user).status(), "flag off: no change");
        e.p.config().values.put(CrmA1Config.ACCOUNT_AUTO, true);
        promo.onOrderConfirmed(c);
        Doc after = e.engine.get("crm", CrmA1Types.ACCOUNT, a.number(), e.user);
        assertEquals("CUSTOMER", after.status());
        assertEquals("2026-11-19", Data.str(after.data(), "firstOrderOn"));
    }

    @Test
    void entitlementGivesThePolicyAndChargesItsBucket() {
        ref(CrmDocTypes.SLA_POLICY, "GOLD", Map.of("name", "Gold (test)", "priority", "LOW", "responseHours", 1L, "resolveHours", 2L));
        String c = e.partner("CUSTOMER");
        e.p.config().values.put(CrmA1Config.ENT_REQUIRED, true);
        assertThrows(PlatformException.Invalid.class, () -> ticket(c, Map.of()), "required but none");
        e.create("crm", CrmA1Types.ENTITLEMENT, ErpEnv.m("customer", c, "slaPolicy", "GOLD", "validFrom", "2026-01-01", "validTo", "2026-12-31", "hoursBucketMinutes", 60L), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("crm", CrmA1Types.ENTITLEMENT, ErpEnv.m("customer", c, "validFrom", "2026-05-01", "validTo", "2026-04-01"), null));
        Doc t = ticket(c, Map.of());
        assertEquals("GOLD", Data.str(t.data(), "slaPolicy"));
        assertNotNull(Data.str(t.data(), "entitlement"));
        e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "start", Map.of(), e.user);
        Doc t2 = ticket(c, Map.of());
        e.p.config().values.put(CrmA1Config.ENT_BLOCK, true);
        e.engine.transition("crm", CrmDocTypes.TICKET, t2.number(), "start", Map.of(), e.user);
        e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resolve", Map.of("resolution", "fixed", "minutesSpent", 45L), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("crm", CrmDocTypes.TICKET, t2.number(), "resolve", Map.of("resolution", "fixed", "minutesSpent", 30L), e.user), "only 15 minutes left");
        Doc ent = e.engine.list("crm", CrmA1Types.ENTITLEMENT, RecordStore.Query.of(CrmA1Types.ENTITLEMENT), e.user).get(0);
        assertEquals(45L, Data.lng(ent.data(), "minutesUsed"));
    }

    @Test
    void businessHoursSlaStopsWhileWaitingForTheCustomer() {
        ref(CrmA1Types.CALENDAR, "OFFICE", Map.of("name", "Office (test)", "workdays", "MON,TUE,WED,THU,FRI", "startTime", "09:00", "endTime", "17:00", "zone", "UTC", "holidays", "2026-11-20"));
        ref(CrmDocTypes.SLA_POLICY, "BH", Map.of("name", "Business hours (test)", "priority", "LOW", "responseHours", 4L, "resolveHours", 16L, "calendar", "OFFICE"));
        String c = e.partner("CUSTOMER");
        Doc plain = ticket(c, Map.of("slaPolicy", "BH"));
        assertEquals("2026-11-20T02:00:00Z", Data.str(plain.data(), "resolveBy"), "flag off: calendar hours");
        e.p.config().values.put(CrmA1Config.SLA_BUSINESS, true);
        Doc t = ticket(c, Map.of("slaPolicy", "BH"));
        assertEquals("2026-11-19T14:00:00Z", Data.str(t.data(), "respondBy"));
        assertEquals("2026-11-24T10:00:00Z", Data.str(t.data(), "resolveBy"));
        clock.advance(Duration.ofHours(2));   // Thursday 12:00
        Doc w = e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "wait", Map.of(), e.user);
        assertEquals("WAITING_CUSTOMER", w.status());
        clock.advance(Duration.ofDays(4).minusHours(2));   // Monday 10:00
        Doc r = e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resume", Map.of(), e.user);
        assertEquals("IN_PROGRESS", r.status());
        assertEquals("2026-11-24T16:00:00Z", Data.str(r.data(), "resolveBy"), "360 working minutes were paused");
        assertEquals("2026-11-23T12:00:00Z", Data.str(r.data(), "respondBy"));
        assertEquals(360L, Data.lng(r.data(), "pausedMinutes"));
    }

    @Test
    void queuesRouteToTheLeastLoadedMemberAndEscalate() {
        ref(CrmA1Types.QUEUE, "L1", Map.of("name", "L1 (test)", "members", "agent.a, agent.b", "strategy", "LEAST_LOADED", "escalateTo", "lead.one"));
        String c = e.partner("CUSTOMER");
        assertEquals(null, Data.str(ticket(c, Map.of("queue", "L1")).data(), "assignee"), "flag off: stays unassigned");
        e.p.config().values.put(CrmA1Config.AUTO_ROUTE, true);
        assertEquals("agent.a", Data.str(ticket(c, Map.of("queue", "L1")).data(), "assignee"));
        assertEquals("agent.b", Data.str(ticket(c, Map.of("queue", "L1")).data(), "assignee"), "agent.a now has one");
        Doc t = ticket(c, Map.of("queue", "L1"));
        e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "start", Map.of(), e.user);
        Doc esc = e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "escalate", Map.of("reason", "stuck"), e.user);
        assertEquals("IN_PROGRESS", esc.status());
        assertEquals("lead.one", Data.str(esc.data(), "assignee"));
        assertEquals(1L, Data.lng(esc.data(), "escalationLevel"));
        Doc noQueue = ticket(c, Map.of());
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("crm", CrmDocTypes.TICKET, noQueue.number(), "escalate", Map.of("reason", "x"), e.user));
        assertTrue(e.crmA1.workload().size() >= 2);
    }

    @Test
    void slaSweepReportsOnceAndEscalatesWhenConfigured() {
        ref(CrmDocTypes.SLA_POLICY, "FAST", Map.of("name", "Fast (test)", "priority", "LOW", "responseHours", 1L, "resolveHours", 2L));
        ref(CrmA1Types.QUEUE, "L1", Map.of("name", "L1 (test)", "strategy", "MANUAL", "escalateTo", "lead.one"));
        Doc t = ticket(e.partner("CUSTOMER"), Map.of("slaPolicy", "FAST", "queue", "L1"));
        clock.advance(Duration.ofHours(3));
        Map<String, Object> first = e.crmA1Flows.slaSweep(e.user);
        assertEquals(1, first.get("breachNotified"));
        assertEquals(0, first.get("escalated"), "escalation flag off");
        assertEquals(0, e.crmA1Flows.slaSweep(e.user).get("breachNotified"), "reported once");
        e.p.config().values.put(CrmA1Config.ESCALATE_BREACH, true);
        assertEquals(1, e.crmA1Flows.slaSweep(e.user).get("escalated"));
        assertEquals("lead.one", Data.str(e.engine.get("crm", CrmDocTypes.TICKET, t.number(), e.user).data(), "assignee"));
    }

    @Test
    void quotesVersionDiscountApprovalAndHandOffToSales() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.refs.create("crm", CrmDocTypes.PIPELINE_STAGE, new ReferenceService.Change("PROPOSAL", true, Map.of("name", "Proposal (test)", "sequence", 1L, "probabilityBp", 5000L)), f.e.user);
        Doc opp = f.e.create("crm", CrmDocTypes.OPPORTUNITY, ErpEnv.m("name", "Deal", "customer", f.customer, "stage", "PROPOSAL", "currency", "INR", "estimatedValue", 1L), null);
        Map<String, Object> h = ErpEnv.m("opportunity", opp.number(), "discountBp", 1000L, "validUntil", "2026-12-31");
        List<Map<String, Object>> lines = List.of(ErpEnv.m("material", f.goods, "qty", 2L, "uom", "EA", "unitPrice", 50_000L));
        Doc q1 = f.e.create("crm", CrmA1Types.QUOTE, h, lines);
        assertEquals(90_000L, q1.amount());
        assertEquals(1L, Data.lng(q1.data(), "version"));
        assertEquals(f.customer, q1.partnerId());
        Doc q2 = f.e.create("crm", CrmA1Types.QUOTE, h, lines);
        assertEquals(2L, Data.lng(q2.data(), "version"));
        assertEquals("SUPERSEDED", f.e.engine.get("crm", CrmA1Types.QUOTE, q1.number(), f.e.user).status());
        assertFalse(f.e.crmA1.quoteNeedsApproval(q2, "send"), "rule off");
        f.e.p.config().values.put(CrmA1Config.QUOTE_APPROVAL_BP, 500L);
        assertTrue(f.e.crmA1.quoteNeedsApproval(q2, "send"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmA1Types.QUOTE, ErpEnv.m("opportunity", opp.number(), "discountBp", 20_000L), lines));
        f.e.engine.transition("crm", CrmA1Types.QUOTE, q2.number(), "send", Map.of(), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmA1Flows.quoteHandoff(q2.number(), "1000", "1010", f.e.user), "not accepted yet");
        f.e.engine.transition("crm", CrmA1Types.QUOTE, q2.number(), "accept", Map.of("acceptedBy", "R. Das"), f.e.user);
        Map<String, Object> out = f.e.crmA1Flows.quoteHandoff(q2.number(), "1000", "1010", f.e.user);
        assertNotNull(out.get("salesDocument"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmA1Flows.quoteHandoff(q2.number(), "1000", "1010", f.e.user), "only once");
    }

    @Test
    @SuppressWarnings("unchecked")
    void renewalRunCreatesOneOpportunityPerExpiringPlan() {
        stage();
        String c = e.partner("CUSTOMER");
        Doc p = e.create("sd", SdExt.SUBSCRIPTION, ErpEnv.m("companyCode", "1000", "customer", c, "currency", "INR", "startDate", "2026-04-01", "endDate", "2026-12-31", "frequency", "MONTHLY"), List.of(ErpEnv.m("description", "Support", "qty", 1L, "unitPrice", 1_000L)));
        e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "activate", Map.of(), e.user);
        e.create("crm", CrmA1Types.ACCOUNT_TEAM, ErpEnv.m("customer", c, "user", "rep.one", "role", "OWNER"), null);
        Map<String, Object> preview = e.crmA1Flows.renewalRun(true, null, e.user);
        assertEquals(1, ((List<?>) preview.get("items")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.crmA1Flows.renewalRun(false, null, e.user), "stage is required");
        Map<String, Object> run = e.crmA1Flows.renewalRun(false, "PROPOSAL", e.user);
        String opp = (String) ((Map<String, Object>) ((List<?>) run.get("items")).get(0)).get("opportunity");
        assertEquals("rep.one", Data.str(e.engine.get("crm", CrmDocTypes.OPPORTUNITY, opp, e.user).data(), "owner"), "the account team owner gets it");
        assertEquals(p.number(), Data.str(e.engine.get("crm", CrmDocTypes.OPPORTUNITY, opp, e.user).data(), "renewalOf"));
        assertTrue((Boolean) ((Map<String, Object>) ((List<?>) e.crmA1Flows.renewalRun(false, "PROPOSAL", e.user).get("items")).get(0)).get("alreadyHasOpportunity"), "second run creates nothing");
        e.p.config().values.put(CrmA1Config.RENEWAL_DAYS, 5L);
        assertEquals(0, ((List<?>) e.crmA1Flows.renewalRun(true, null, e.user).get("items")).size(), "outside the window");
    }

    @Test
    void massUpdateAndExportGoThroughTheEngine() {
        Doc a = e.create("crm", CrmDocTypes.LEAD, ErpEnv.m("name", "=cmd (demo)", "source", "WEB"), null), b = e.create("crm", CrmDocTypes.LEAD, ErpEnv.m("name", "B, Ltd (demo)", "source", "WEB"), null);
        Map<String, Object> r = e.crmA1Flows.massUpdate(CrmDocTypes.LEAD, List.of(a.number(), b.number(), "LD-NOPE"), "owner", "new.owner", e.user);
        assertEquals(2, ((List<?>) r.get("changed")).size());
        assertEquals(1, ((Map<?, ?>) r.get("refused")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.crmA1Flows.massUpdate(CrmDocTypes.LEAD, List.of(a.number()), "email", "x@y.z", e.user));
        String csv = e.crmA1Flows.exportCsv(CrmDocTypes.LEAD, List.of("name", "owner"), e.user);
        assertTrue(csv.startsWith("number,status,name,owner\n"));
        assertTrue(csv.contains("'=cmd (demo)\",new.owner"), "formula text is neutralised: " + csv);
        assertTrue(csv.contains("\"B, Ltd (demo)\""));
    }
}
