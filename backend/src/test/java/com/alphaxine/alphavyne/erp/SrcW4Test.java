package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcFiles;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.api.SrcW3;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.src.internal.service.SrcW2Service;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave W4 Sourcing through the supplier portal: supplier change requests and files on the supplier's own draft bid. */
class SrcW4Test {
    private static final Set<String> PORTAL = Set.of("src.portal.access", "src.portal.rfx", "src.portal.supplier_change");

    private static final class Fix {
        final CommercialW4Env e = CommercialW4Env.inMemory();
        final String v1 = e.partner("VENDOR"), v2 = e.partner("VENDOR"), steel = e.material("Steel", "KG");
        final PortalService portal;
        final Principal s1, s2;
        Doc rfq;

        Fix() {
            for (String[] x : new String[][] {{"sup1", v1}, {"sup2", v2}}) {
                Doc a = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", x[0], "displayName", "S", "email", x[0] + "@example.test", "vendor", x[1]), null, e.user);
                e.engine.transition("src", SrcDocTypes.PORTALACCT, a.number(), "provision", Map.of("initialPassword", "Initial-Pw-12345"), e.user);
            }
            s1 = new Principal("u-sup1", "sup1", "S", PORTAL, Map.of());
            s2 = new Principal("u-sup2", "sup2", "S", PORTAL, Map.of());
            portal = new PortalService(e.srcKit, e.engine, new ProcurementFactsService(e.p.records()));
            rfq = e.engine.create("src", SrcDocTypes.RFQ, m("companyCode", "1000", "plant", "1010", "title", "Metals", "currency", "INR", "docDate", "2026-11-19", "deadline", "2026-12-01"), List.of(m("material", steel, "qty", 100, "uom", "KG")), e.user);
            e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", v1), e.user);
            e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }
    }

    @Test void aSupplierAsksForAChangeOfItsOwnDataAndABuyerDecides() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.portal.raiseSupplierChange(f.s1, "CONTACT", "phone", "1", "2", "moved"), "off");
        f.cfg(SrcW3.CFG_CHANGES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.portal.raiseSupplierChange(f.s1, "CONTACT", "phone", null, "", null), "no new value");
        Doc d = f.portal.raiseSupplierChange(f.s1, "CONTACT", "phone", "+91 1", "+91 2", "New office");
        assertEquals("SUBMITTED", d.status());
        assertEquals("sup1", Data.str(d.data(), "requestedBy"));
        assertEquals(f.v1, Data.str(d.data(), "vendor"));
        assertEquals(1, f.portal.mySupplierChanges(f.s1).size());
        assertEquals(0, f.portal.mySupplierChanges(f.s2).size(), "another supplier sees nothing");
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", Map.of(), new Principal("u-sup1", "sup1", "S", Set.of("src.supplier_change.approve", "src.supplier_change.read"), Map.of())), "the requester cannot approve");
        assertEquals("APPROVED", f.e.engine.transition("src", SrcW3.SUPPLIER_CHANGE, d.number(), "approve", Map.of(), f.e.power3).status());
    }

    @Test void aFileGoesOnlyOnTheSuppliersOwnDraftBid() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.portal.draftBidNumber(f.s1, f.rfq.number()), "no draft bid yet");
        assertThrows(PlatformException.NotFound.class, () -> f.portal.draftBidNumber(f.s2, f.rfq.number()), "another supplier is not invited");
        Doc bid = f.portal.saveBid(f.s1, f.rfq.number(), Map.of("validUntil", "2027-01-31", "leadTimeDays", 14), List.of(m("rfqLine", 1L, "unitPrice", 900L)), false);
        assertEquals(bid.number(), f.portal.draftBidNumber(f.s1, f.rfq.number()));
        List<SrcFiles.FileRef> stored = new ArrayList<>();
        SrcFiles store = new SrcFiles() {
            public boolean available() { return true; }
            public FileRef put(String kind, String number, String name, String type, byte[] c, String by) { FileRef r = new FileRef("f" + stored.size(), name, type, c.length, by, "now"); stored.add(r); return r; }
            public List<FileRef> list(String kind, String number) { return stored; }
        };
        SrcW2Service w2 = new SrcW2Service(f.e.p.records(), f.e.p.config(), null, java.time.Clock.systemUTC());
        w2.setFiles(List.of(store));
        f.cfg(SrcW2.CFG_FILES, true);
        f.cfg(SrcW2.CFG_FILES_MAX, 1_000_000L);
        f.cfg(SrcW2.CFG_FILES_TYPES, "application/pdf");
        assertThrows(PlatformException.Invalid.class, () -> w2.attach(SrcDocTypes.BID, bid.number(), "x.exe", "application/x-msdownload", new byte[] {1}, f.s1), "type not accepted");
        SrcFiles.FileRef r = w2.attach(SrcDocTypes.BID, bid.number(), "../../quote.pdf", "application/pdf", new byte[] {1, 2, 3}, f.s1);
        assertEquals("quote.pdf", r.name());
        f.portal.saveBid(f.s1, f.rfq.number(), Map.of("validUntil", "2027-01-31", "leadTimeDays", 14), List.of(m("rfqLine", 1L, "unitPrice", 900L)), true);
        assertThrows(PlatformException.Conflict.class, () -> f.portal.draftBidNumber(f.s1, f.rfq.number()), "submitted: files only on a draft");
        assertTrue(f.portal.myBidNumber(f.s1, f.rfq.number()).equals(bid.number()));
    }
}
