package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W1 Materials over the real hooks (in-memory stores): cost objects on requisition and order lines, order types with a validity and value limit (including the invoice checks), the printed order texts, the overdue job company key,
 *  the expiry and reminder job and the open requisition importer's document rules. */
class MmW1Test {
    static final class Fix {
        final CommercialW1Env e = CommercialW1Env.inMemory();
        final String vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("mm", kind, new Change(code, true, data), e.user); }

        Map<String, Object> hdr(Map<String, Object> extra) { Map<String, Object> h = m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"); h.putAll(extra); return h; }

        Doc po(Map<String, Object> extra, Map<String, Object> line) { return e.create("mm", MmDocTypes.PO, hdr(extra), List.of(line)); }

        Map<String, Object> line(Map<String, Object> extra) { Map<String, Object> l = m("material", goods, "qty", 10L, "uom", "EA", "unitPrice", 1_000L); l.putAll(extra); return l; }
    }

    @Test void costObjectsOnLinesAreRefusedUntilSwitchedOnAndMustExist() {
        Fix f = new Fix();
        Map<String, Object> prHdr = m("companyCode", "1000", "plant", "1010", "docDate", "2026-11-19", "currency", "INR");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmDocTypes.PR, prHdr, List.of(m("material", f.goods, "qty", 1L, "uom", "EA", "costObjectType", "COST_CENTER", "costObject", "CC-1"))), "off: refused");
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of(), f.line(Map.of("costObjectType", "COST_CENTER", "costObject", "CC-1"))), "a goods line carries no cost object while off");
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of(), f.line(Map.of("internalOrder", "IO-1"))), "internal order refused while off");
        f.cfg(MmW1.CFG_LINE_COST_OBJECTS, true);
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of(), f.line(Map.of("costObjectType", "PRODUCTION_ORDER", "costObject", "NOPE"))), "no owner module can validate this type");
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of(), f.line(Map.of("costObject", "CC-1"))), "object without a type");
        Doc po = f.po(Map.of(), f.line(Map.of("internalOrder", "IO-1")));
        assertEquals("IO-1", Data.str(Data.lines(po.data()).get(0), "internalOrder"));
    }

    @Test void limitOrdersNeedValidityAndLimitAndHoldTheInvoices() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("valueLimit", 50_000L), f.line(Map.of())), "limit refused while the switch is off");
        f.cfg(MmW1.CFG_PO_TYPES, true);
        f.ref(MmW1.PO_TYPE, "LIM", Map.of("name", "Limit order", "orderKind", "LIMIT", "maxValidityDays", 400L));
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("poType", "LIM"), f.line(Map.of())), "validity and limit needed");
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("poType", "LIM", "validFrom", "2026-11-01", "validTo", "2028-12-31", "valueLimit", 50_000L), f.line(Map.of())), "validity longer than the type allows");
        assertThrows(PlatformException.Invalid.class, () -> f.po(Map.of("poType", "LIM", "validFrom", "2026-11-01", "validTo", "2026-12-31", "valueLimit", 5_000L), f.line(Map.of())), "total 10,000 over the limit 5,000");
        Doc po = f.po(Map.of("poType", "LIM", "validFrom", "2026-11-01", "validTo", "2026-12-31", "valueLimit", 12_000L), f.line(Map.of()));
        f.e.act("mm", MmDocTypes.PO, po.number(), "release", f.e.user);
        Doc gr = f.e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 10L)));
        f.e.act("mm", MmDocTypes.GR, gr.number(), "post", f.e.user);
        Map<String, Object> ivHdr = m("companyCode", "1000", "po", po.number(), "vendor", f.vendor, "invoiceNumber", "V-1", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 10_000L);
        Doc iv = f.e.create("mm", MmDocTypes.IV, ivHdr, List.of(m("poLine", 1L, "qty", 10L, "unitPrice", 1_000L)));
        assertEquals("DRAFT", iv.status());
        Map<String, Object> ivHdr2 = m("companyCode", "1000", "po", po.number(), "vendor", f.vendor, "invoiceNumber", "V-2", "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", 4_000L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmDocTypes.IV, ivHdr2, List.of(m("poLine", 1L, "qty", 4L, "unitPrice", 1_000L))), "10,000 + 4,000 is over the 12,000 limit");
        Map<String, Object> late = m("companyCode", "1000", "po", po.number(), "vendor", f.vendor, "invoiceNumber", "V-3", "invoiceDate", "2027-01-05", "docDate", "2027-01-05", "currency", "INR", "grossAmount", 1_000L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("mm", MmDocTypes.IV, late, List.of(m("poLine", 1L, "qty", 1L, "unitPrice", 1_000L))), "after the validity");
    }

    @Test void expiryAndReminderJobReportsOnlyWhatIsDue() {
        Fix f = new Fix();
        f.cfg(MmW1.CFG_PO_TYPES, true);
        f.ref(MmW1.PO_TYPE, "BLK", Map.of("name", "Blanket", "orderKind", "BLANKET"));
        Doc soon = f.po(Map.of("poType", "BLK", "validFrom", "2026-01-01", "validTo", "2026-12-05", "valueLimit", 20_000L), f.line(Map.of()));
        f.e.act("mm", MmDocTypes.PO, soon.number(), "release", f.e.user);
        Doc far = f.po(Map.of("poType", "BLK", "validFrom", "2026-01-01", "validTo", "2027-12-05", "valueLimit", 20_000L), f.line(Map.of()));
        f.e.act("mm", MmDocTypes.PO, far.number(), "release", f.e.user);
        Doc draft = f.po(Map.of("docDate", "2026-10-01"), f.line(Map.of()));
        List<Object> published = new ArrayList<>();
        var job = new com.alphaxine.alphavyne.mm.internal.service.MmW1Jobs(f.e.mmW1, f.e.p.config(), (topic, company, payload) -> published.add(topic + ":" + Data.str(payload, "po")), f.e.p.clock());
        assertEquals(0, job.sweep("1000", LocalDate.parse("2026-12-01")), "no days configured: nothing is due");
        f.cfg(MmW1.CFG_EXPIRY_DAYS, 10L); f.cfg(MmW1.CFG_REMINDER_DAYS, 30L);
        assertEquals(2, job.sweep("1000", LocalDate.parse("2026-12-01")));
        assertTrue(published.contains("mm.po.validity_expiring:" + soon.number()) && published.contains("mm.po.release_reminder:" + draft.number()) && !published.toString().contains(far.number()), published.toString());
    }

    @Test void printedOrderShowsTheOrderTextsOnlyWhileSwitchedOn() {
        Fix f = new Fix();
        var c = f.e.p.config();
        c.values.put(com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys.ENABLED, true);
        c.values.put(com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys.NAME, "Demo Pvt Ltd");
        var pdf = new com.alphaxine.alphavyne.mm.internal.service.PoPdfService(f.e.p.records(), f.e.p.md(), c, f.e.p.audit(), f.e.p.clock(), new ArrayList<>(List.of(new com.alphaxine.alphavyne.mm.internal.service.NoopPoTransmission())));
        Doc po = f.po(Map.of("incoterm", "DAP", "incotermPlace", "Kolkata", "shipTo", "Gate 2, Sector V", "headerText", "Handle with care"), f.line(Map.of("lineText", "Second batch")));
        f.e.engine.transition("mm", MmDocTypes.PO, po.number(), "release", Map.of(), f.e.approver);
        String off = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.render(f.e.engine.get("mm", MmDocTypes.PO, po.number(), f.e.user))).replace('\n', ' ');
        assertTrue(!off.contains("Gate 2") && !off.contains("DAP") && !off.contains("Second batch"), "unchanged while off");
        f.cfg(MmW1.CFG_PDF_TEXTS, true);
        String on = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.render(f.e.engine.get("mm", MmDocTypes.PO, po.number(), f.e.user))).replace('\n', ' ');
        assertTrue(on.contains("Gate 2, Sector V") && on.contains("DAP Kolkata") && on.contains("Handle with care") && on.contains("Second batch"), on);
    }

    @Test void overdueJobTakesItsCompanyFromTheConfigurationWhenThePropertyIsBlank() {
        Fix f = new Fix();
        var job = new com.alphaxine.alphavyne.mm.internal.service.MmB2Jobs(null, null, f.e.p.clock(), "", f.e.p.config());
        assertTrue(job.startupProblem() != null, "nothing set: refuses to start");
        f.cfg(MmW1.CFG_OVERDUE_COMPANY, "1000");
        assertEquals(null, job.startupProblem());
        f.cfg(MmW1.CFG_OVERDUE_COMPANY, "*");
        assertTrue(job.startupProblem() != null, "all companies is not allowed");
        assertEquals(null, new com.alphaxine.alphavyne.mm.internal.service.MmB2Jobs(null, null, f.e.p.clock(), "1000").startupProblem(), "the property still works");
    }
}
