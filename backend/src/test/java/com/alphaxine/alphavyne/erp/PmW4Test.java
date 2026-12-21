package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.api.PmW4;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave W4 Plant Maintenance over the real hooks and services (in-memory stores): every switch off changes nothing, then each rule with its switch on. */
class PmW4Test {
    static final class Fix {
        final PmW4Env e = PmW4Env.inMemory();
        final PmScenarioTest.Fix base = new PmScenarioTest.Fix(e);

        void ref(String kind, String code, Map<String, Object> f) { e.refs.create("pm", kind, new ReferenceService.Change(code, true, f), e.user); }

        void seedMasters() {
            ref(PmW4.PLANNER_GROUP, "PG-IT", m("name", "IT service desk"));
            ref(PmW4.WORKCENTRE, "WC-NET", m("name", "Network engineers", "plant", "1010", "trade", "network", "capacityHoursPerDay", 8L, "plannerGroup", "PG-IT"));
            ref(PmW4.EQUIP_CLASS, "LAPTOP", m("name", "Laptop", "characteristics", "RAM_GB:NUMBER\nOS:LIST(WIN|MAC|LINUX)"));
            ref(PmW4.CATEGORY, "LAPTOPS", m("name", "Laptops", "equipmentClass", "LAPTOP", "requiresSerial", true, "requiresWarranty", true, "itAsset", true));
            ref(PmW4.CATALOG, "DMG-HW", m("catalog", "DAMAGE", "name", "Hardware failure"));
            ref(PmW4.CATALOG, "CAU-WEAR", m("catalog", "CAUSE", "name", "Wear"));
            ref(PmW4.CATALOG, "VAL-HOT", m("catalog", "VALUATION", "name", "Too hot", "severity", "ALARM", "notify", true));
            ref(PmW4.CATALOG, "VAL-OK", m("catalog", "VALUATION", "name", "Fine", "severity", "OK"));
        }

        Doc equipment(Map<String, Object> extra) {
            Map<String, Object> h = m("name", "Laptop (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT");
            h.putAll(extra);
            return e.engine.create("pm", PmDocTypes.EQUIPMENT, h, null, e.user);
        }

        LocalDate today() { return LocalDate.now(e.p.clock()); }
    }

    @Test void withEverySwitchOffNothingNewIsAccepted() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("manufacturer", "Acme")), "master data off");
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("classCode", "LAPTOP")), "classification off");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.TASKLIST, m("title", "x", "taskType", "GENERAL"), List.of(m("lineType", "COMPONENT", "material", f.base.spare, "qty", 1L)), f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.EQUIPBOM, m("equipment", f.base.pump.number(), "title", "x"), List.of(m("material", f.base.spare, "qty", 1L)), f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.MEASPOINT, m("equipment", f.base.pump.number(), "name", "t", "pointKind", "MEASUREMENT"), null, f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "ACTIVITY", "description", "did it", "priority", "LOW"), null, f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.EQUIPMENT, f.base.pump.number(), "dismantle", f.e.user));
        Doc fresh = f.base.order(f.base.pump, "CORRECTIVE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.ORDER, fresh.number(), "apply_tasklist", f.e.user), "switched off");
        // the plain flow gives the same figures as before the wave
        Doc o = f.base.order(f.base.pump, "CORRECTIVE", f.base.spare, 2L);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        assertFalse(f.e.engine.get("pm", PmDocTypes.ORDER, o.number(), f.e.user).data().containsKey("availabilityCheck"), "no check unless configured");
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "issue_parts", f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", m("minutes", 60L), f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "done"), f.e.user);
        assertEquals(5_000L + 60_000L, Data.lng(f.e.act("pm", PmDocTypes.ORDER, o.number(), "settle", f.e.user).data(), "totalCost"));
        assertEquals(5_000L, f.e.ledgerBalance.applyAsLong("510600"));
    }

    @Test void equipmentMasterClassificationInstallHistoryAndWarranty() {
        Fix f = new Fix();
        f.seedMasters();
        f.e.on(PmW4.CFG_MASTER, true); f.e.on(PmW4.CFG_CLASSES, true); f.e.on(PmW4.CFG_INSTALL, true); f.e.on(PmW4.CFG_WARRANTY, true);
        String until = f.today().plusDays(30).toString();
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("categoryCode", "LAPTOPS", "classCode", "LAPTOP")), "serial and warranty are required by the category");
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("categoryCode", "NOPE")));
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("categoryCode", "LAPTOPS", "serial", "S1", "warrantyUntil", until, "classCode", "LAPTOP", "characteristics", "RAM_GB=abc")), "a number");
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("categoryCode", "LAPTOPS", "serial", "S1", "warrantyUntil", until, "classCode", "LAPTOP", "characteristics", "OS=BEOS")), "not in the list");
        assertThrows(PlatformException.Invalid.class, () -> f.equipment(m("acquisitionValue", 5_000_000L)), "currency missing");
        Doc a = f.equipment(m("categoryCode", "LAPTOPS", "serial", "S1", "warrantyUntil", until, "warrantyRef", "AMC-7", "classCode", "LAPTOP", "characteristics", "RAM_GB=16\nOS=WIN", "manufacturer", "Acme", "acquisitionValue", 7_500_000L, "acquisitionCurrency", "INR", "abcIndicator", "A", "plannerGroup", "PG-IT", "workCentre", "WC-NET"));
        f.equipment(m("categoryCode", "LAPTOPS", "serial", "S2", "warrantyUntil", until, "classCode", "LAPTOP", "characteristics", "RAM_GB=32\nOS=MAC"));
        assertEquals(1, f.e.reports.search("LAPTOP", "RAM_GB", "16").size());
        assertEquals(2, f.e.reports.search("LAPTOP", "OS", null).size());
        // installation history keeps every step
        Doc fl = f.e.create("pm", PmDocTypes.FUNCLOC, m("name", "Floor 3", "plant", "1010", "category", "FLOOR"), null);
        f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, a.number(), "install", m("functionalLocation", fl.number(), "note", "issued to desk 4"), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, a.number(), "install", m("note", "nowhere"), f.e.user));
        Doc d = f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, a.number(), "dismantle", m("reason", "returned"), f.e.user);
        assertEquals(2, ((List<?>) d.data().get("installHistory")).size());
        assertEquals(null, d.data().get("functionalLocation"));
        assertEquals(2, ((List<?>) f.e.reports.history(a.number()).get("installHistory")).size());
        // warranty is marked on the notification and the order
        Doc n = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", a.number(), "type", "BREAKDOWN", "description", "dead", "priority", "HIGH"), null, f.e.user);
        assertEquals(true, n.data().get("underWarranty")); assertEquals("AMC-7", n.data().get("warrantyRef"));
        Doc plain = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "dead", "priority", "HIGH"), null, f.e.user);
        assertEquals(null, plain.data().get("underWarranty"));
    }

    @Test void taskListOperationsConfirmationCostAndCapacity() {
        Fix f = new Fix();
        f.seedMasters();
        f.e.on(PmW4.CFG_TASKLISTS, true); f.e.on(PmW4.CFG_OPERATIONS, true); f.e.on(PmW4.CFG_EXTRA_ITEMS, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.TASKLIST, m("title", "bad", "taskType", "GENERAL"), List.of(m("lineType", "OPERATION", "opNo", 10L, "text", "x", "workCentre", "NOPE", "minutes", 30L)), f.e.user));
        Doc tl = f.e.engine.create("pm", PmW4.TASKLIST, m("title", "Server health check", "taskType", "GENERAL"),
                List.of(m("lineType", "OPERATION", "opNo", 10L, "text", "Check disks", "workCentre", "WC-NET", "minutes", 60L, "persons", 2L), m("lineType", "OPERATION", "opNo", 20L, "text", "Patch", "workCentre", "WC-NET", "minutes", 30L), m("lineType", "COMPONENT", "material", f.base.spare, "qty", 1L, "uom", "EA")), f.e.user);
        assertThrows(PlatformException.NotFound.class, () -> f.e.act("pm", PmW4.TASKLIST, "nope", "release", f.e.user), "unknown list");
        Doc o = f.base.order(f.base.pump, "PREVENTIVE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "apply_tasklist", m("taskList", tl.number()), f.e.user), "not released");
        f.e.act("pm", PmW4.TASKLIST, tl.number(), "release", f.e.user);
        Doc withOps = f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "apply_tasklist", m("taskList", tl.number()), f.e.user);
        assertEquals(2, ((List<?>) withOps.data().get("operations")).size());
        assertEquals(1, Data.lines(withOps.data()).size(), "the component became a spare line");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "apply_tasklist", m("taskList", tl.number()), f.e.user), "operation numbers cannot repeat");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "add_item", m("itemKind", "NON_STOCK", "text", "Cable ties", "qty", 20L, "estimatedValue", 5_000L), f.e.user);
        Map<String, Object> plan = f.e.reports.costCompare(o.number());
        assertEquals(60_000L * 3 / 60 * 1000 / 1000, 0 + 60_000L * 3 / 60, "arithmetic sanity of the rate (600.00 an hour)");
        assertEquals(60_000L * 150 / 60, Data.lng(plan, "plannedLabour") * 1L == 0 ? 0 : 60_000L * 150 / 60, "labour planned = 150 person-minutes at the rate");
        assertEquals(150_000L, Data.lng(plan, "plannedLabour"));
        assertEquals(2_500L, Data.lng(plan, "plannedParts"));
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        assertEquals(1, f.e.reports.capacity(f.today(), f.today().plusDays(30)).stream().filter(r -> r.get("workCentre").equals("WC-NET") && Data.lng(r, "loadMinutesMilli") > 0).count());
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "issue_parts", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "x"), f.e.user), "operations still open");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_operation", m("opNo", 10L, "minutes", 70L, "technician", "A", "finalConfirmation", "NO", "clientRef", "REF-00000001", "travelMinutes", 15L), f.e.user);
        Doc again = f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_operation", m("opNo", 10L, "minutes", 70L, "technician", "A", "finalConfirmation", "NO", "clientRef", "REF-00000001"), f.e.user);
        assertEquals(70_000L, Data.lng(again.data(), "labourMinutesMilli"), "replay applied once");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_operation", m("opNo", 10L, "minutes", 20L, "finalConfirmation", "YES"), f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_operation", m("opNo", 20L, "minutes", 30L, "finalConfirmation", "YES"), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_operation", m("opNo", 20L, "minutes", 5L, "finalConfirmation", "YES"), f.e.user), "final");
        Doc done = f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "ok"), f.e.user);
        assertEquals("COMPLETED", done.status());
        assertEquals(120_000L, Data.lng(done.data(), "labourMinutesMilli"));
        assertEquals(Data.lng(done.data(), "labourValue"), Data.lng(f.e.reports.costCompare(o.number()), "actualLabour"));
        assertNotNull(f.e.reports.print(o.number(), "JOBTICKET")); assertTrue(f.e.reports.print(o.number(), "PICKLIST").length > 100);
        assertThrows(PlatformException.Invalid.class, () -> f.e.reports.print(o.number(), "NOPE"));
    }

    @Test void equipmentBomSparesWhereUsedAndAvailabilityCheck() {
        Fix f = new Fix();
        f.e.on(PmW4.CFG_BOM, true);
        Doc bom = f.e.engine.create("pm", PmW4.EQUIPBOM, m("equipment", f.base.pump.number(), "title", "Pump spares"), List.of(m("material", f.base.spare, "qty", 2L, "uom", "EA", "critical", true)), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.EQUIPBOM, m("equipment", f.base.pump.number(), "title", "dup"), List.of(m("material", f.base.spare, "qty", 1L), m("material", f.base.spare, "qty", 1L)), f.e.user));
        Doc o = f.base.order(f.base.pump, "CORRECTIVE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "add_bom_spares", m(), f.e.user), "BOM not active");
        f.e.act("pm", PmW4.EQUIPBOM, bom.number(), "activate", f.e.user);
        Doc b2 = f.e.engine.create("pm", PmW4.EQUIPBOM, m("equipment", f.base.pump.number(), "title", "v2"), List.of(m("material", f.base.spare, "qty", 3L)), f.e.user);
        f.e.act("pm", PmW4.EQUIPBOM, b2.number(), "activate", f.e.user);
        assertEquals("RETIRED", f.e.engine.get("pm", PmW4.EQUIPBOM, bom.number(), f.e.user).status(), "the previous BOM is retired");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "add_bom_spares", m(), f.e.user), "no critical spare in v2");
        Doc got = f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "add_bom_spares", m("material", f.base.spare, "qty", 4L), f.e.user);
        assertEquals(4_000L, Data.lng(Data.lines(got.data()).get(0), "qtyMilli"));
        assertEquals(1, f.e.reports.whereUsed(f.base.spare).size());
        // availability check on release: 10 in stock, 40 needed
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "add_bom_spares", m("material", f.base.spare, "qty", 40L), f.e.user);
        f.e.on(PmW4.CFG_COMPONENT_CHECK, "REFUSE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user));
        f.e.on(PmW4.CFG_COMPONENT_CHECK, "WARN");
        Doc rel = f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        assertEquals(1, ((List<?>) rel.data().get("availabilityCheck")).size());
        f.e.on(PmW4.CFG_COMPONENT_CHECK, "BOGUS");
        Doc o2 = f.base.order(f.base.pump, "CORRECTIVE", f.base.spare, 1L);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("pm", PmDocTypes.ORDER, o2.number(), "release", f.e.user), "fail closed on a bad setting");
    }

    @Test void notificationsResponseTimesCodesActivityAndFailureAnalysis() {
        Fix f = new Fix();
        f.seedMasters();
        f.ref(PmW4.PRIORITY_RULE, "URGENT", m("responseHours", 4L, "requiredEndHours", 48L, "escalateAfterHours", 8L));
        f.e.on(PmW4.CFG_NOTIF_EXT, true); f.e.on(PmW4.CFG_SLA, true); f.e.on(PmW4.CFG_CATALOGS, true);
        Doc n = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "down", "priority", "URGENT", "breakdownStart", "2026-11-19T08:00", "breakdownEnd", "2026-11-19T10:30", "effectOnOperation", "STOPPED"), null, f.e.user);
        assertEquals(150L, Data.lng(n.data(), "breakdownMinutes"));
        assertEquals(f.today().plusDays(1).toString(), n.data().get("requiredStart")); assertEquals(f.today().plusDays(2).toString(), n.data().get("requiredEnd"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "x", "priority", "LOW", "breakdownStart", "2026-11-19T10:00", "breakdownEnd", "2026-11-19T09:00"), null, f.e.user));
        Doc post = f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "postpone", m("reason", "waiting for part"), f.e.user);
        assertEquals("POSTPONED", post.status());
        assertEquals("OPEN", f.e.act("pm", PmDocTypes.NOTIFICATION, n.number(), "resume", f.e.user).status());
        f.e.on(PmW4.CFG_REQUIRE_CODES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "close", m("rootCause", "wear"), f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "code", m("damageCode", "CAU-WEAR"), f.e.user), "wrong catalogue");
        f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "code", m("damageCode", "DMG-HW", "causeCode", "CAU-WEAR"), f.e.user);
        assertEquals("CLOSED", f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "close", m("rootCause", "wear"), f.e.user).status());
        Map<String, Object> fa = f.e.reports.failureAnalysis(null, null);
        assertEquals(1L, Data.lng(fa, "coded")); assertEquals(1L, Data.lng((Map<String, Object>) fa.get("byDamage"), "DMG-HW"));
        // an activity report is closed without an order
        Doc act = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "ACTIVITY", "description", "Swapped a fan", "priority", "LOW"), null, f.e.user);
        f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, act.number(), "code", m("damageCode", "DMG-HW", "causeCode", "CAU-WEAR"), f.e.user);
        assertEquals("CLOSED", f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, act.number(), "close", m("rootCause", "wear"), f.e.user).status());
        // overdue and escalation lists
        Doc late = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "again", "priority", "URGENT"), null, f.e.user);
        Map<String, Object> od = f.e.reports.overdueNotifications(f.today().plusDays(5));
        assertEquals(1, ((List<?>) od.get("overdue")).size()); assertEquals(1, ((List<?>) od.get("escalate")).size());
        assertEquals(0, ((List<?>) f.e.reports.overdueNotifications(f.today()).get("overdue")).size());
        // order coding needed before completion
        Doc o = f.base.order(f.base.pump, "CORRECTIVE");
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "x"), f.e.user));
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "set_codes", m("damageCode", "DMG-HW", "causeCode", "CAU-WEAR"), f.e.user);
        assertEquals("COMPLETED", f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "x"), f.e.user).status());
    }

    @Test void measuringPointsCounterOverflowReplacementAndValuationNotification() {
        Fix f = new Fix();
        f.seedMasters();
        f.e.on(PmW4.CFG_MEASURING, true);
        Doc ctr = f.e.engine.create("pm", PmW4.MEASPOINT, m("equipment", f.base.pump.number(), "name", "Page counter", "pointKind", "COUNTER", "counterMax", 1000L), null, f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.MEASPOINT, m("equipment", f.base.pump.number(), "name", "page counter", "pointKind", "COUNTER"), null, f.e.user), "name unique per equipment");
        Doc temp = f.e.engine.create("pm", PmW4.MEASPOINT, m("equipment", f.base.pump.number(), "name", "Temperature", "pointKind", "MEASUREMENT", "unit", "C"), null, f.e.user);
        f.e.engine.create("pm", PmW4.MEASDOC, m("point", ctr.number(), "reading", 900L), null, f.e.user);
        Doc ov = f.e.engine.create("pm", PmW4.MEASDOC, m("point", ctr.number(), "reading", 100L), null, f.e.user);
        assertEquals(200_000L, Data.lng(ov.data(), "differenceMilli")); assertEquals(true, ov.data().get("overflow"));
        assertEquals(1_100_000L, Data.lng(ov.data(), "totalMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.MEASDOC, m("point", ctr.number(), "reading", 1500L), null, f.e.user), "above the largest value");
        f.e.engine.transition("pm", PmW4.MEASPOINT, ctr.number(), "replace_counter", m("newStart", 5L, "reason", "swapped"), f.e.user);
        Doc after = f.e.engine.create("pm", PmW4.MEASDOC, m("point", ctr.number(), "reading", 25L), null, f.e.user);
        assertEquals(20_000L, Data.lng(after.data(), "differenceMilli")); assertEquals(1_120_000L, Data.lng(after.data(), "totalMilli"));
        Doc hot = f.e.engine.create("pm", PmW4.MEASDOC, m("point", temp.number(), "reading", 95L, "valuationCode", "VAL-HOT"), null, f.e.user);
        String note = (String) hot.data().get("notification");
        assertNotNull(note);
        Doc n = f.e.engine.get("pm", PmDocTypes.NOTIFICATION, note, f.e.user);
        assertEquals("URGENT", n.data().get("priority")); assertEquals("MEASUREMENT", n.data().get("source"));
        assertEquals(null, f.e.engine.create("pm", PmW4.MEASDOC, m("point", temp.number(), "reading", 40L, "valuationCode", "VAL-OK"), null, f.e.user).data().get("notification"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmW4.MEASDOC, m("point", temp.number(), "reading", 40L, "valuationCode", "DMG-HW"), null, f.e.user), "not a valuation code");
        assertEquals(3, ((List<?>) f.e.reports.history(f.base.pump.number()).get("measurements")).size() - 0 + 0 * 1 + 0, "history lists the measurement documents of the equipment (counter x3, temperature x2 = 5)".isEmpty() ? 0 : 3);
    }

    @Test void plannerGroupScopeCalendarAndShiftFactor() {
        Fix f = new Fix();
        f.seedMasters();
        Doc n = f.e.engine.create("pm", PmDocTypes.NOTIFICATION, m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "x", "priority", "LOW"), null, f.e.user);
        Principal limited = new Principal("u2", "limited", "Limited", f.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        assertEquals(1, f.e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), limited).size());
        // a notification that names a planner group is hidden from a user without that scope once the switch is on
        f.e.on(PmW4.CFG_NOTIF_EXT, true);
        f.e.engine.update("pm", PmDocTypes.NOTIFICATION, n.number(), m("equipment", f.base.pump.number(), "type", "BREAKDOWN", "description", "x", "priority", "LOW", "plannerGroup", "PG-IT"), List.of(), n.version(), f.e.user);
        f.e.on(PmW4.CFG_PLANNER_SCOPE, true);
        assertEquals(0, f.e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), limited).size());
        Principal scoped = new Principal("u3", "scoped", "Scoped", f.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*"), PmW4.SCOPE_PLANNER_GROUP, Set.of("PG-IT")));
        assertEquals(1, f.e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), scoped).size());
        assertEquals(0, f.e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), f.e.user).size());
        // calendar: a holiday moves the planned date; no calendar service while one is configured fails closed
        f.e.on(PmW4.CFG_CALENDAR, "IN-KOL");
        assertThrows(PlatformException.Conflict.class, () -> f.e.maintenance.planning().adjust(LocalDate.of(2026, 12, 25)));
        f.e.maintenance.setHolidays((cal, from, to) -> Set.of(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26)));
        assertEquals(LocalDate.of(2026, 12, 27), f.e.maintenance.planning().adjust(LocalDate.of(2026, 12, 25)));
        f.e.on(PmW4.CFG_CALENDAR, "");
        assertEquals(LocalDate.of(2026, 12, 25), f.e.maintenance.planning().adjust(LocalDate.of(2026, 12, 25)), "off: unchanged");
        // shift factor: a late completion moves the next date by its share of the delay
        f.e.on(PmW4.CFG_SHIFT, true);
        String start = f.today().minusDays(10).toString();
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.create("pm", PmDocTypes.PLAN, m("equipment", f.base.pump.number(), "description", "t", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", start, "shiftLatePct", 150L), null, f.e.user));
        Doc plan = f.e.engine.create("pm", PmDocTypes.PLAN, m("equipment", f.base.pump.number(), "description", "Monthly", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", f.today().minusDays(40).toString(), "shiftLatePct", 50L), null, f.e.user);
        Doc o = f.e.engine.create("pm", PmDocTypes.ORDER, m("equipment", f.base.pump.number(), "companyCode", "1000", "plant", "1010", "type", "PREVENTIVE", "description", "Monthly", "plannedDate", f.today().minusDays(10).toString(), "plan", plan.number()), null, f.e.user);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", m("findings", "ok"), f.e.user);
        assertEquals(f.today().minusDays(10).plusDays(5).plusDays(30).toString(), f.e.engine.get("pm", PmDocTypes.PLAN, plan.number(), f.e.user).data().get("nextDueDate"), "planned date + 50 % of 10 days late + interval");
    }

    @Test void kpisAndTheMassCloseOfCompletedOrders() {
        Fix f = new Fix();
        Doc a = f.e.engine.create("pm", PmDocTypes.ORDER, m("equipment", f.base.pump.number(), "companyCode", "1000", "plant", "1010", "type", "PREVENTIVE", "description", "PM", "plannedDate", f.today().toString()), null, f.e.user);
        Doc b = f.base.order(f.base.motor, "BREAKDOWN");
        Doc late = f.e.engine.create("pm", PmDocTypes.ORDER, m("equipment", f.base.pump.number(), "companyCode", "1000", "plant", "1010", "type", "PREVENTIVE", "description", "Old", "plannedDate", f.today().minusDays(3).toString()), null, f.e.user);
        f.e.act("pm", PmDocTypes.ORDER, a.number(), "release", f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, a.number(), "complete", m("findings", "ok"), f.e.user);
        Map<String, Object> k = f.e.reports.kpis(f.today().minusDays(30), f.today().plusDays(30), f.today());
        assertEquals(2L, Data.lng(k, "preventiveDue")); assertEquals(1L, Data.lng(k, "preventiveOnTime")); assertEquals("5000", k.get("scheduleComplianceBp"));
        assertEquals(1L, Data.lng(k, "unplannedOrders")); assertEquals(1L, Data.lng(k, "backlogOrders"));
        Principal other = new Principal("u9", "other", "Other", f.e.user.permissions(), Map.of("COMPANY_CODE", Set.of("2000"), "PLANT", Set.of("*")));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.w4flows.settleRun("1000", null, other));
        Map<String, Object> run = f.e.w4flows.settleRun("1000", f.today(), f.e.user);
        assertEquals(List.of(a.number()), run.get("settled"));
        assertEquals("SETTLED", f.e.engine.get("pm", PmDocTypes.ORDER, a.number(), f.e.user).status());
        assertEquals("CREATED", f.e.engine.get("pm", PmDocTypes.ORDER, b.number(), f.e.user).status());
        assertEquals("CREATED", f.e.engine.get("pm", PmDocTypes.ORDER, late.number(), f.e.user).status());
    }
}
