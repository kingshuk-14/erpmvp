package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-011: configuration-driven export screening at order confirmation with the restriction-list adapter; BLOCK refuses, REVIEW holds delivery until released. */
class ExportComplianceTest {
    private static void rule(SalesExtFixture f, String code, String type, String subject, String action) {
        f.e.refs.create("sd", SdExt.EXPORT_RESTRICTION, new ReferenceService.Change(code, true, Map.of("subjectType", type, "subject", subject, "action", action, "reason", "Demo list entry " + code)), f.e.user);
    }

    private static Doc order(SalesExtFixture f, String country) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        if (country != null) h.put("shipToCountry", country);
        return f.e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", f.goods, "qty", 5L, "uom", "EA")));
    }

    @Test
    void withNoRestrictionsLoadedNothingIsScreenedOut() {
        SalesExtFixture f = new SalesExtFixture();
        Doc o = f.e.act("sd", SdDocTypes.ORDER, order(f, "XX").number(), "confirm", f.e.user);
        assertEquals("CLEARED", o.data().get("exportStatus"));
    }

    @Test
    void aBlockedCountryPartnerOrMaterialRefusesConfirmation() {
        SalesExtFixture f = new SalesExtFixture();
        rule(f, "R1", "COUNTRY", "ZZ", "BLOCK");
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, order(f, "zz").number(), "confirm", f.e.user));
        assertTrue(ex.getMessage().contains("Demo list entry R1"), ex.getMessage());
        f.e.act("sd", SdDocTypes.ORDER, order(f, "IN").number(), "confirm", f.e.user);   // another country is fine
        rule(f, "R2", "PARTNER", f.customer, "BLOCK");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, order(f, "IN").number(), "confirm", f.e.user));
    }

    @Test
    void aReviewHitConfirmsButHoldsDeliveryUntilReleased() {
        SalesExtFixture f = new SalesExtFixture();
        rule(f, "R3", "MATERIAL", f.goods, "REVIEW");
        Doc o = f.e.act("sd", SdDocTypes.ORDER, order(f, "IN").number(), "confirm", f.e.user);
        assertEquals("HOLD", o.data().get("exportStatus"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user), "delivery is held");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "export_release", Map.of(), f.e.user), "a review outcome is required");
        Doc rel = f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "export_release", Map.of("note", "Reviewed, licence not required"), f.e.user);
        assertEquals("RELEASED", rel.data().get("exportStatus"));
        assertEquals("sales.user", rel.data().get("exportReleasedBy"));
        f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "export_release", Map.of("note", "again"), f.e.user), "nothing left to release");
    }

    @Test
    void theDestinationCountryCanBeMadeMandatory() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.p.config().values.put("sd.export.require_country", true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, order(f, null).number(), "confirm", f.e.user));
        f.e.act("sd", SdDocTypes.ORDER, order(f, "IN").number(), "confirm", f.e.user);
    }
}
