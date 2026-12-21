package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW2;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.src.internal.service.SrcW2Service;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave W2 Sourcing through the supplier portal: invoices with lines, credit memos and the draft vendor invoice (SRC-046). */
class SrcW2PortalTest {
    static final Set<String> PORTAL = Set.of("src.portal.access", "src.portal.invoice", "src.portal.orders", "src.portal.rfx");

    @Test void aPortalInvoiceWithLinesIsCheckedAgainstTheOrderAndAcceptedIntoADraftVendorInvoice() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc a = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", "sup1", "displayName", "S", "email", "s@example.test", "vendor", e.vendor), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.PORTALACCT, a.number(), "provision", Map.of("initialPassword", "Initial-Pw-12345"), e.buyer);
        Principal s1 = new Principal("u-sup1", "sup1", "S", PORTAL, Map.of());
        PortalService portal = new PortalService(e.srcKit, e.engine, new ProcurementFactsService(e.records));
        SrcW2Service w2 = new SrcW2Service(e.records, e.config, null, java.time.Clock.systemUTC());
        w2.setPortal(portal);
        Doc po = e.releasedPo(e.vendor, e.steel, 10, 5_000);
        List<Map<String, Object>> lines = List.of(Data.mapOf("poLine", 1L, "qty", 10, "unitPrice", 5_000L, "taxAmount", 9_000L));
        assertThrows(PlatformException.Conflict.class, () -> w2.submitInvoice(s1, po.number(), "SI-1", "2026-11-25", "INVOICE", null, null, lines), "switched off");
        e.config.values.put(SrcW2.CFG_INV_LINES, true);
        assertThrows(PlatformException.Invalid.class, () -> w2.submitInvoice(s1, po.number(), "SI-1", "2026-11-25", "INVOICE", null, null, List.of(Data.mapOf("poLine", 1L, "qty", 10, "unitPrice", 6_000L))), "price differs");
        Doc inv = w2.submitInvoice(s1, po.number(), "SI-1", "2026-11-25", "INVOICE", null, "March work", lines);
        assertEquals(59_000L, inv.amount(), "10 at 50.00 plus 90.00 tax");
        assertThrows(PlatformException.Invalid.class, () -> w2.submitInvoice(s1, po.number(), "SI-1", "2026-11-25", "INVOICE", null, null, lines), "the same number twice");
        assertThrows(PlatformException.Invalid.class, () -> w2.submitInvoice(s1, po.number(), "CM-1", "2026-11-26", "CREDIT_MEMO", "NOPE", null, List.of(Data.mapOf("poLine", 1L, "qty", 1, "unitPrice", 5_000L))), "names no invoice");
        Doc cm = w2.submitInvoice(s1, po.number(), "CM-1", "2026-11-26", "CREDIT_MEMO", "SI-1", "Short delivery", List.of(Data.mapOf("poLine", 1L, "qty", 1, "unitPrice", 5_000L)));
        assertEquals("CREDIT_MEMO", Data.str(cm.data(), "docKind"));
        // accepting creates the draft vendor invoice only when switched on
        w2.setIvCreators(List.of(new com.alphaxine.alphavyne.mm.internal.service.DraftInvoiceCreator(() -> e.engine, e.records, java.time.Clock.systemUTC())));
        assertEquals(null, Data.str(w2.invoiceAccepted(inv, Map.of(), e.buyer).data(), "ivNumber"));
        e.config.values.put(SrcW2.CFG_INV_CREATE_IV, true);
        Doc accepted = w2.invoiceAccepted(inv, Map.of(), e.buyer);
        assertTrue(Data.str(accepted.data(), "ivNumber") != null);
        assertEquals(null, Data.str(w2.invoiceAccepted(cm, Map.of(), e.buyer).data(), "ivNumber"), "a credit memo does not create an invoice");
    }

    @Test void anOpenEventReachesEveryPortalSupplierOnlyWhenSwitchedOnAndThePortalIsRateLimitedPerLogin() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        for (String[] x : new String[][] {{"sup1", e.vendor}, {"sup2", e.vendor2}}) {
            Doc a = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", x[0], "displayName", "S", "email", x[0] + "@example.test", "vendor", x[1]), null, e.buyer);
            e.engine.transition("src", SrcDocTypes.PORTALACCT, a.number(), "provision", Map.of("initialPassword", "Initial-Pw-12345"), e.buyer);
        }
        Principal s2 = new Principal("u-sup2", "sup2", "S", PORTAL, Map.of());
        PortalService portal = new PortalService(e.srcKit, e.engine, new ProcurementFactsService(e.records));
        Map<String, Object> h = new java.util.LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "Open RFQ"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-12-01"); h.put("publicEvent", true);
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, h, List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG")), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        assertEquals(0, portal.events(s2).size(), "not invited and the switch is off");
        e.config.values.put(SrcW2.CFG_PUBLIC_EVENTS, true);
        assertEquals(1, portal.events(s2).size(), "open event, switch on");
        assertEquals(rfq.number(), portal.eventDetail(s2, rfq.number()).get("number"));
        // rate limit: two requests a minute
        var limit = new com.alphaxine.alphavyne.src.internal.service.PortalRateLimit(e.config, java.time.Clock.systemUTC());
        portal.setLimiter(limit);
        e.config.values.put(SrcW2.CFG_PORTAL_RATE, 2L);
        portal.events(s2); portal.events(s2);
        assertThrows(PlatformException.Conflict.class, () -> portal.events(s2));
    }
}
