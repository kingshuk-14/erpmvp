package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 CRM over the real hooks (in-memory stores): sales processes and stage fields (CRM-016), service lines (CRM-017), lead assignment (CRM-013), analytics (CRM-045), duplicates (CRM-007), due tasks (CRM-027), quota owner (CRM-023). */
class B1CrmTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();
        final String mat = e.material("Consulting", "EA");

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("crm", kind, new Change(code, true, data), e.user); }

        Doc opp(Map<String, Object> extra, List<Map<String, Object>> lines) {
            Map<String, Object> h = m("name", "Managed service", "stage", "PROPOSAL", "currency", "INR");
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.OPPORTUNITY, h, lines);
        }

        Fix stages() {
            ref(CrmDocTypes.PIPELINE_STAGE, "PROPOSAL", Map.of("name", "Proposal (test)", "sequence", 3L, "probabilityBp", 5000L));
            return this;
        }
    }

    @Test void salesProcessAndStageRequiredFieldsApplyOnlyWhenSwitchedOn() {
        Fix f = new Fix().stages();
        f.ref(CrmB1.SALES_PROCESS, "SERVICES", Map.of("name", "Services deal", "oppType", "NEW_BUSINESS"));
        f.ref(CrmB1.SALES_PROCESS, "RENEWALS", Map.of("name", "Renewals", "oppType", "RENEWAL"));
        f.ref(CrmDocTypes.PIPELINE_STAGE, "SOW", Map.of("name", "SOW review (test)", "sequence", 4L, "probabilityBp", 7000L, "process", "SERVICES", "requiredFields", "expectedClose,lines"));
        assertEquals("OPEN", f.opp(Map.of("stage", "SOW"), null).status(), "switch off: the stage fields and the process are not looked at");
        f.cfg(CrmB1.CFG_PROCESSES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.opp(Map.of("stage", "SOW"), null)).getMessage().contains("belongs to sales process SERVICES"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.opp(Map.of("stage", "SOW", "salesProcess", "RENEWALS"), null)).getMessage().contains("not to RENEWALS"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.opp(Map.of("stage", "SOW", "oppType", "NEW_BUSINESS"), null)).getMessage().contains("expectedClose, lines"));
        Doc ok = f.opp(Map.of("stage", "SOW", "oppType", "NEW_BUSINESS", "expectedClose", "2026-12-31"), List.of(m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 100L)));
        assertEquals("SERVICES", ok.data().get("salesProcess"), "the default process of the type");
        Doc early = f.opp(Map.of("stage", "PROPOSAL", "salesProcess", "SERVICES"), null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, early.number(), "set_stage", Map.of("stage", "SOW"), f.e.user)).getMessage().contains("required"), "moving to the stage checks it");
    }

    @Test void serviceLinesGiveTotalContractValueFromOneTimeAndRecurringLines() {
        Fix f = new Fix().stages();
        List<Map<String, Object>> lines = List.of(
                m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 100_000L, "lineKind", "ONE_TIME", "discountBp", 1000L),
                m("material", f.mat, "qty", 2L, "uom", "EA", "unitPrice", 50_000L, "lineKind", "RECURRING", "periodMonths", 24L));
        assertEquals(150_000L + 0, f.opp(Map.of(), List.of(m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 150_000L))).amount(), "switch off: the old value");
        Doc off = f.opp(Map.of(), lines);
        assertEquals(200_000L, off.amount(), "switch off: line kinds and discounts are ignored");
        f.cfg(CrmB1.CFG_SERVICE_LINES, true);
        Doc on = f.opp(Map.of(), lines);
        assertEquals(90_000L, on.data().get("oneTimeAmount"));
        assertEquals(100_000L, on.data().get("recurringMonthly"));
        assertEquals(1_200_000L, on.data().get("acv"));
        assertEquals(90_000L + 2_400_000L, on.amount(), "total contract value");
        assertEquals(Math.round(on.amount() * 0.5), on.data().get("weightedAmount"));
        assertThrows(PlatformException.Invalid.class, () -> f.opp(Map.of(), List.of(m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 1L, "discountBp", 10_001L))));
    }

    @Test void leadAssignmentPicksTheLeastLoadedOwnerUnderCapacity() {
        Fix f = new Fix();
        f.ref(CrmB1.LEAD_ASSIGN_RULE, "WEB", Map.of("name", "Web leads", "sequence", 1L, "source", "WEB", "owners", "asha, ben", "capacity", 2L));
        f.ref(CrmB1.LEAD_ASSIGN_RULE, "ALL", Map.of("name", "Everything else", "sequence", 9L, "owners", "chen"));
        java.util.function.Function<String, Doc> lead = src -> f.e.create("crm", CrmDocTypes.LEAD, m("name", "L " + src, "source", src), null);
        assertEquals(f.e.user.username(), lead.apply("WEB").data().get("owner"), "switch off: the creator");
        f.cfg(CrmB1.CFG_ASSIGN, true);
        List<Object> owners = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) owners.add(lead.apply("WEB").data().get("owner"));
        assertEquals(List.of("asha", "ben", "asha", "ben", "chen"), owners, "alternates by load; both full at 2 falls through to the next matching rule");
        assertEquals("chen", lead.apply("REFERRAL").data().get("owner"));
        assertEquals("ALL", lead.apply("EVENT").data().get("assignedByRule"));
    }

    @Test void analyticsDuplicatesTasksAndQuotaByOwner() {
        Fix f = new Fix().stages();
        Doc a = f.e.create("crm", CrmDocTypes.LEAD, m("name", "Ravi Kumar", "organisation", "Acme Ltd", "email", "Ravi@Acme.example", "phone", "+91 98765 43210", "source", "WEB"), null);
        Doc b = f.e.create("crm", CrmDocTypes.LEAD, m("name", "R. Kumar", "organisation", "Acme", "email", "ravi@acme.example", "phone", "09876543210", "source", "EVENT"), null);
        f.e.create("crm", CrmDocTypes.LEAD, m("name", "Someone Else", "email", "else@x.example", "source", "WEB"), null);
        var dup = f.e.crmB1.duplicates("LEAD", f.e.user);
        assertEquals(2L, dup.get("groups"), "same e-mail and same phone; the names differ");
        assertTrue(String.valueOf(((List<?>) dup.get("rows")).get(0)).contains(a.number()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmB1.duplicates("TICKET", f.e.user));

        Doc won = f.opp(Map.of("customer", f.e.fiEnv.partner("CUSTOMER"), "owner", "asha"), List.of(m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 500_000L)));
        f.e.act("crm", CrmDocTypes.OPPORTUNITY, won.number(), "win", f.e.user);
        Doc lost = f.opp(Map.of(), null);
        f.e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, lost.number(), "lose", Map.of("reason", "price"), f.e.user);
        f.opp(Map.of(), List.of(m("material", f.mat, "qty", 1L, "uom", "EA", "unitPrice", 10_000L)));
        f.e.create("crm", CrmDocTypes.ACTIVITY, m("type", "CALL", "subject", "Chase", "relatedKind", "LEAD", "relatedNumber", a.number(), "dueDate", "2026-11-10"), null);
        var an = f.e.crmB1.analytics(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), f.e.user);
        assertEquals(1L, an.get("opportunitiesWon"));
        assertEquals(1L, an.get("opportunitiesLost"));
        assertEquals(5000L, an.get("winRateBp"));
        assertEquals(500_000L, an.get("wonValue"));
        assertEquals(1L, an.get("openOpportunities"));
        assertEquals(3L, an.get("leads"));
        var tasks = f.e.crmB1.dueTasks(LocalDate.parse("2026-11-19"), null, f.e.user);
        assertEquals(1L, tasks.get("count"));
        assertEquals(9L, ((Map<?, ?>) ((List<?>) tasks.get("rows")).get(0)).get("daysOverdue"));
        assertEquals(0L, f.e.crmB1.dueTasks(LocalDate.parse("2026-11-05"), null, f.e.user).get("count"));
        // CRM-023: the quota attainment follows the owner field, not the creator
        f.ref(CrmDocTypes.QUOTA, "ASHA-2026-11", Map.of("owner", "asha", "period", "2026-11", "currency", "INR", "amount", 1_000_000L));
        var att = new com.alphaxine.alphavyne.crm.internal.service.ForecastService(f.e.engine, f.e.p.records(), f.e.p.config()).attainment("2026-11", "2026-11", f.e.user);
        assertTrue(String.valueOf(att.get("rows")).contains("owner=asha") && String.valueOf(att.get("rows")).contains("attainmentBp=5000"), String.valueOf(att.get("rows")));
    }

    @Test void quotePdfIsPrintedOnlyWhenSwitchedOnFromTheQuoteAsItIs() {
        Fix f = new Fix().stages();
        Doc opp = f.opp(Map.of("customer", f.e.fiEnv.partner("CUSTOMER")), null);
        Doc q = f.e.create("crm", com.alphaxine.alphavyne.crm.api.CrmA1Types.QUOTE, m("opportunity", opp.number(), "discountBp", 1000L, "validUntil", "2026-12-31", "terms", "Payment in 30 days"),
                List.of(m("description", "Managed service, November", "qty", 2L, "uom", "EA", "unitPrice", 50_000L)));
        var svc = new com.alphaxine.alphavyne.crm.internal.service.CrmQuotePdfService(() -> f.e.engine, f.e.p.config(), f.e.p.md(), f.e.p.clock());
        assertThrows(PlatformException.Invalid.class, () -> svc.pdf(q.number(), "1000", f.e.user), "switched off");
        f.cfg(CrmB1.CFG_QUOTE_PDF, true);
        String text = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(svc.pdf(q.number(), "1000", f.e.user));
        assertTrue(text.contains("Quotation") && text.contains(q.number()) && text.contains("Managed service, November") && text.contains("Payment in 30 days") && text.contains("valid until 2026-12-31"), text);
        assertTrue(text.contains("Total: 900.00") && text.contains("Discount 10.0 %"), text);
    }
}
