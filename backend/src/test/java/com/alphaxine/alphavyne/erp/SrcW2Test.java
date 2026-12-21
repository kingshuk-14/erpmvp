package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.internal.service.SrcW2Service;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W2 Sourcing over the real hooks (in-memory stores): guided requests (SRC-059) and bid security (SRC-052). */
class SrcW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final String svcMat = e.material("Consulting day", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("SVC", true, Map.of("name", "Service")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", svcMat, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "SVC"), null);
            e.refs.create("src", SrcB2.R_SVC, new Change("SVC-DEV", true, Map.of("name", "Developer day", "uom", "EA", "indicativeRate", 800_000L, "material", svcMat, "maxQty", 20L, "maxValue", 10_000_000L, "requiresCostObject", true, "approver", "head.it")), e.user);
        }

        SrcW2Service.GuidedRequest req(long qtyMilli, String costObject) { return new SrcW2Service.GuidedRequest("SVC-DEV", qtyMilli, "1000", "1010", "INR", "2099-01-31", "Project needs two more developers", costObject); }
    }

    @Test void aGuidedRequestBecomesADraftRequisitionUnderTheCataloguePolicy() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.guided(f.req(5_000L, "CC-100"), f.e.user));
        f.e.p.config().values.put(SrcW2.CFG_GUIDED, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.guided(f.req(5_000L, null), f.e.user), "the catalogue needs a cost object");
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.guided(f.req(21_000L, "CC-100"), f.e.user), "more than the catalogue's most");
        Map<String, Object> ok = f.e.srcW2.guided(f.req(5_000L, "CC-100"), f.e.user);
        Doc pr = f.e.engine.get("mm", MmDocTypes.PR, String.valueOf(ok.get("requisition")), f.e.user);
        assertEquals("DRAFT", pr.status());
        assertEquals(f.svcMat, Data.str(Data.lines(pr.data()).get(0), "material"));
        assertEquals(4_000_000L, ok.get("estimatedValue"), "5 days at 8,000.00");
        assertTrue(Data.str(pr.data(), "note").contains("CC-100"));
        f.e.p.config().values.put(SrcW2.CFG_GUIDED, true);
        f.e.refs.update("src", SrcB2.R_SVC, "SVC-DEV", new Change("SVC-DEV", true, Map.of("name", "Developer day", "uom", "EA", "indicativeRate", 800_000L, "material", f.svcMat, "maxValue", 3_000_000L, "requiresCostObject", true)), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.guided(f.req(5_000L, "CC-100"), f.e.user), "above the value limit the need goes to a sourcing event");
    }

    @Test void aBidSecurityIsRecordedThenReleasedOrForfeitedAndTheReportListsWhatExpires() {
        Fix f = new Fix();
        String vendor = f.e.partner("VENDOR");
        Doc rfq = f.e.engine.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Hosting", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(m("material", f.svcMat, "qty", 1, "uom", "EA")), f.e.user);
        Map<String, Object> h = m("vendor", vendor, "securityKind", "EMD", "instrument", "BANK_GUARANTEE", "reference", "BG-1", "currency", "INR", "amount", 5_000_000L, "receivedOn", "2026-12-01", "validUntil", "2026-12-20", "rfq", rfq.number());
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("src", SrcW2.SECURITY, h, null));
        f.e.p.config().values.put(SrcW2.CFG_SECURITY, true);
        Map<String, Object> bad = new java.util.LinkedHashMap<>(h); bad.put("amount", 0L);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("src", SrcW2.SECURITY, bad, null));
        Map<String, Object> noEnd = new java.util.LinkedHashMap<>(h); noEnd.remove("validUntil");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("src", SrcW2.SECURITY, noEnd, null), "a bank guarantee needs its end date");
        Doc s = f.e.create("src", SrcW2.SECURITY, h, null);
        assertEquals("RECEIVED", s.status());
        f.e.p.config().values.put(SrcW2.CFG_SECURITY_WARN_DAYS, 90L);
        Map<String, Object> due = f.e.srcW2.securityDue(0);
        assertEquals(1, ((List<?>) due.get("rows")).size());
        Doc released = f.e.engine.transition("src", SrcW2.SECURITY, s.number(), "release", Map.of("note", "event closed"), f.e.user);
        assertEquals("RELEASED", released.status());
        assertEquals(f.e.user.username(), Data.str(released.data(), "closedBy"));
        assertFalse(((List<?>) f.e.srcW2.securityDue(0).get("rows")).size() > 0, "a released security no longer shows");
        assertThrows(PlatformException.class, () -> f.e.engine.transition("src", SrcW2.SECURITY, s.number(), "forfeit", Map.of("reason", "x"), f.e.user));
    }

    @Test void paymentStatusForSuppliersFailsClosedWithoutAFinanceSource() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.myPayments(f.e.user), "switched off");
        f.e.p.config().values.put(SrcW2.CFG_PORTAL_PAYMENTS, true);
        f.e.srcW2.setPayments(List.of(new com.alphaxine.alphavyne.src.internal.service.UnavailableSupplierPayments()));
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.myPayments(f.e.user), "no source: never an empty list");
        assertEquals("PAID", new com.alphaxine.alphavyne.src.api.SupplierPayments.Payment("1000", "I-1", "INR", 100L, 0L, "2026-12-01", "2026-11-30", "UTR1").status());
        assertEquals("PART_PAID", new com.alphaxine.alphavyne.src.api.SupplierPayments.Payment("1000", "I-1", "INR", 100L, 40L, "2026-12-01", null, null).status());
    }

    @Test void anAcceptedChangeProposalSetsTheDateOnTheOpenOrderLinesOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        String vendor = f.e.partner("VENDOR");
        Doc po = f.e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.svcMat, "qty", 2L, "uom", "EA", "unitPrice", 1_000L, "deliveryDate", "2026-12-01")));
        Doc ack = po.put("response", "CHANGE_PROPOSED").put("promisedDate", "2026-12-15").put("po", po.number());
        f.e.srcW2.setAppliers(List.of(new com.alphaxine.alphavyne.mm.internal.service.PoDateApplier(f.e.p.records(), f.e.p.audit())));
        assertEquals(ack.data().get("orderLinesUpdated"), f.e.srcW2.ackAccepted(ack, f.e.user).data().get("orderLinesUpdated"), "off: nothing happens");
        assertEquals("2026-12-01", Data.str(Data.lines(f.e.engine.get("mm", MmDocTypes.PO, po.number(), f.e.user).data()).get(0), "deliveryDate"));
        f.e.p.config().values.put(SrcW2.CFG_ACK_UPDATES_PO, true);
        assertEquals(1, f.e.srcW2.ackAccepted(ack, f.e.user).data().get("orderLinesUpdated"));
        assertEquals("2026-12-15", Data.str(Data.lines(f.e.engine.get("mm", MmDocTypes.PO, po.number(), f.e.user).data()).get(0), "deliveryDate"));
    }

    @Test void aRegistrationIsGatedOnTheMandatoryQuestionsOfItsCategoryQuestionnaire() {
        Fix f = new Fix();
        Doc qn = f.e.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.QNAIRE, m("name", "Registration"), List.of(m("section", "Company", "question", "Do you hold ISO 27001?", "qtype", "YESNO", "scoring", "YES", "weight", 1L, "mandatory", true), m("section", "Company", "question", "Notes", "qtype", "TEXT", "weight", 1L, "mandatory", false)));
        f.e.act("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.QNAIRE, qn.number(), "activate", f.e.user);
        f.e.refs.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.CATEGORY, new Change("IT", true, Map.of("name", "IT services", "defaultQuestionnaire", qn.number())), f.e.user);
        Doc reg = f.e.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.SUPPLIER_REG, m("legalName", "Acme IT", "country", "IN", "taxId", "X", "contactName", "A", "contactEmail", "a@b.test", "category", "IT"), null);
        f.e.srcW2.registrationGate(reg);   // off: nothing checked
        f.e.p.config().values.put(SrcW2.CFG_REG_QUESTIONNAIRE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.registrationGate(reg));
        f.e.srcW2.answerRegistration(reg.number(), List.of(m("qNo", 1L, "answer", "YES")), f.e.user);
        f.e.srcW2.registrationGate(reg);
        assertEquals(2, ((List<?>) f.e.srcW2.registrationQuestionnaire(reg.number()).get("rows")).size());
    }

    @Test void filesAreRefusedWithoutStorageLimitsAndTypesAndStoredWhenAllAreSet() {
        Fix f = new Fix();
        Doc rfq = f.e.engine.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Files", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(m("material", f.svcMat, "qty", 1, "uom", "EA")), f.e.user);
        byte[] pdf = "%PDF-1.4 x".getBytes();
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "a.pdf", "application/pdf", pdf, f.e.user), "switched off");
        f.e.p.config().values.put(SrcW2.CFG_FILES, true);
        f.e.srcW2.setFiles(List.of(new com.alphaxine.alphavyne.src.internal.service.UnavailableSrcFiles()));
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "a.pdf", "application/pdf", pdf, f.e.user), "no storage");
        java.util.List<com.alphaxine.alphavyne.src.api.SrcFiles.FileRef> kept = new java.util.ArrayList<>();
        f.e.srcW2.setFiles(List.of(new com.alphaxine.alphavyne.src.api.SrcFiles() {
            public boolean available() { return true; }
            public FileRef put(String kind, String number, String name, String ct, byte[] c, String by) { FileRef r = new FileRef("F" + kept.size(), name, ct, c.length, by, "now"); kept.add(r); return r; }
            public List<FileRef> list(String kind, String number) { return kept; }
        }));
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "a.pdf", "application/pdf", pdf, f.e.user), "no limits configured");
        f.e.p.config().values.put(SrcW2.CFG_FILES_MAX, 1000L);
        f.e.p.config().values.put(SrcW2.CFG_FILES_TYPES, "application/pdf, image/png");
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "a.exe", "application/x-msdownload", pdf, f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.attach("RFQ", rfq.number(), "a.pdf", "application/pdf", new byte[2000], f.e.user));
        assertEquals("evil.pdf", f.e.srcW2.attach("RFQ", rfq.number(), "..\\..\\evil.pdf", "application/pdf", pdf, f.e.user).name(), "the path is dropped");
        assertEquals(1, f.e.srcW2.filesOf("RFQ", rfq.number()).size());
    }

    @Test void anEmailInvitationNeedsTheSwitchThePortalAddressAndAPublishedEvent() {
        Fix f = new Fix();
        Doc rfq = f.e.engine.create("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Hosting", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(m("material", f.svcMat, "qty", 1, "uom", "EA")), f.e.user);
        java.util.List<com.alphaxine.alphavyne.platform.mail.api.MailRequest> sent = new java.util.ArrayList<>();
        f.e.srcW2.setMail(new com.alphaxine.alphavyne.platform.mail.api.MailApi() {
            public boolean enabled() { return true; }
            public com.alphaxine.alphavyne.platform.mail.api.MailResult send(com.alphaxine.alphavyne.platform.mail.api.MailRequest r) { sent.add(r); return new com.alphaxine.alphavyne.platform.mail.api.MailResult(1, com.alphaxine.alphavyne.platform.mail.api.MailResult.SENT, "m", "", false); }
        });
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.inviteByEmail(rfq.number(), "s@x.test", "S", f.e.user), "switched off");
        f.e.p.config().values.put(SrcW2.CFG_INVITE_EMAIL, true);
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.inviteByEmail(rfq.number(), "s@x.test", "S", f.e.user), "no portal address");
        f.e.p.config().values.put(SrcW2.CFG_PORTAL_URL, "https://portal.example.test");
        assertThrows(PlatformException.Conflict.class, () -> f.e.srcW2.inviteByEmail(rfq.number(), "s@x.test", "S", f.e.user), "the event is still a draft");
        f.e.engine.transition("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", f.e.partner("VENDOR")), f.e.user);
        f.e.engine.transition("src", com.alphaxine.alphavyne.src.api.SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.srcW2.inviteByEmail(rfq.number(), "not an address", "S", f.e.user));
        assertEquals(1, f.e.srcW2.inviteByEmail(rfq.number(), "s@x.test", "S", f.e.user).get("invitations"));
        assertTrue(sent.get(0).body().contains("https://portal.example.test"));
    }
}
