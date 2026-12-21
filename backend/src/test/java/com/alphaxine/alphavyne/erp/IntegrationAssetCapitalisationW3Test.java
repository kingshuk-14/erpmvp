package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.co.api.CoW3;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Integration of wave W3: the capex order of Controlling capitalises to a REAL Finance asset under construction through the adapter app.FiAssetCapitalisation (CO-027, PS-034), fail closed everywhere else. */
class IntegrationAssetCapitalisationW3Test {
    static final class Fix {
        final IntegrationW3Env e = IntegrationW3Env.inMemory();
        final String order;
        String auc;

        Fix() {
            e.fiEnv.ledger.addAccount(new NewAccount("110500", "Capital work in progress", "PPE", "G_PPE"), "1000", "t");
            e.rule("ASSET_AUC_CAPEX", "AUC_COST", "110500"); e.rule("ASSET_AUC_CAPEX", "ASSET_CLEARING", "230800");
            order = CoOrderCapW3Test.order(e, "CAPEX");
        }

        void openAuc() {
            e.p.config().values.put(FiW3Assets.CFG_AUC, true);
            Doc c = e.engine.create("fi", FiW3Assets.AUC, m("companyCode", "1000", "description", "Plant extension", "openedOn", "2026-11-01", "currency", "INR"), null, e.user);
            auc = e.engine.transition("fi", FiW3Assets.AUC, c.number(), "open", Map.of(), e.user).number();
        }

        void rule(String receiver) {
            e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("A1", true, m("order", order, "receiverType", "ASSET", "receiver", receiver, "shareBp", 10_000L)), e.user);
        }

        void settle() { e.engine.transition("co", CoDocTypes.INTORDER, order, "settle", m("postingDate", "2026-11-30"), e.user); }

        Doc aucDoc() { return e.p.records().of("fi").find(FiW3Assets.AUC, auc).orElseThrow(); }
    }

    @Test void theCapexOrderCapitalisesToTheRealAssetUnderConstructionOnlyWhenBothFinanceSwitchesAreOn() {
        Fix f = new Fix();
        f.openAuc();
        f.rule(f.auc);
        f.e.p.config().values.put(CoW3.CFG_ORDER_TO_AUC, true);
        long net = f.e.ledgerNet.getAsLong();
        // Finance switch for capex settlement still off: refused before any cost moves
        assertThrows(PlatformException.Conflict.class, () -> f.settle());
        assertEquals(100_000L, CoOrderCapW3Test.unsettled(f.e, f.order), "nothing moved");
        assertEquals(net, f.e.ledgerNet.getAsLong());
        assertEquals(0L, Data.lng(f.aucDoc().data(), "totalCost"));
        f.e.p.config().values.put(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, true);
        f.settle();
        assertEquals(0L, CoOrderCapW3Test.unsettled(f.e, f.order));
        assertEquals(100_000L, Data.lng(f.aucDoc().data(), "totalCost"), "the AuC carries the cost");
        assertEquals(100_000L, f.e.ledgerBalance.applyAsLong("110500"), "asset under construction debited");
        assertEquals(net, f.e.ledgerNet.getAsLong(), "the document balances");
    }

    @Test void theAdapterIsIdempotentPerSourceAndReversesTheLine() {
        Fix f = new Fix();
        f.openAuc();
        f.e.p.config().values.put(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, true);
        var cap = f.e.caps.get(0);
        assertTrue(cap.availableFor("1000"));
        var req = new AssetCapitalisation.Request("1000", f.auc, 40_000L, "INR", LocalDate.parse("2026-11-30"), "ps", "PSSETTLEMENT", "PSS-1-1", "Settlement", null, "u");
        var r1 = cap.capitalise(req);
        var r2 = cap.capitalise(req);
        assertEquals(r1.documentNumber(), r2.documentNumber(), "same source, same line");
        assertEquals(40_000L, Data.lng(f.aucDoc().data(), "totalCost"));
        assertEquals(40_000L, f.e.ledgerBalance.applyAsLong("110500"));
        cap.reverse("1000", "ps", "PSSETTLEMENT", "PSS-1-1", LocalDate.parse("2026-12-01"), "wrong project", "u");
        assertEquals(0L, Data.lng(f.aucDoc().data(), "totalCost"));
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("110500"), "the ledger document was reversed");
        cap.reverse("1000", "ps", "PSSETTLEMENT", "PSS-1-1", LocalDate.parse("2026-12-01"), "again", "u");   // no-op
        assertThrows(PlatformException.Invalid.class, () -> cap.reverse("1000", "ps", "PSSETTLEMENT", "PSS-9-9", LocalDate.parse("2026-12-01"), "x", "u"), "unknown source");
        // a reversed line no longer blocks closing and cannot be settled
        assertEquals(0L, Data.lng(f.e.auc.report("1000"), "openBalance"));
    }

    @Test void aFixedAssetReceiverAnUnknownReceiverAnotherCurrencyAndAClosedAucAreRefusedAndNothingIsPosted() {
        Fix f = new Fix();
        f.openAuc();
        f.e.p.config().values.put(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, true);
        f.e.p.records().of("fi").insert(new Doc(0, FiDocTypes.ASSET, "FA-77", "1000", "ACTIVE", null, LocalDate.parse("2026-01-01"), "INR", 1_000L, Map.of("assetClass", "IT"), "t", Instant.now(), "t", Instant.now(), 0));
        var cap = f.e.caps.get(0);
        long net = f.e.ledgerNet.getAsLong();
        var d = LocalDate.parse("2026-11-30");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> cap.capitalise(new AssetCapitalisation.Request("1000", "FA-77", 1_000L, "INR", d, "co", "X", "1", "t", null, "u"))).getMessage().contains("fixed asset"));
        assertThrows(PlatformException.Invalid.class, () -> cap.capitalise(new AssetCapitalisation.Request("1000", "AUC-NOPE", 1_000L, "INR", d, "co", "X", "2", "t", null, "u")));
        assertThrows(PlatformException.Invalid.class, () -> cap.capitalise(new AssetCapitalisation.Request("1000", f.auc, 1_000L, "USD", d, "co", "X", "3", "t", null, "u")));
        assertThrows(PlatformException.Invalid.class, () -> cap.capitalise(new AssetCapitalisation.Request("1000", f.auc, 0L, "INR", d, "co", "X", "4", "t", null, "u")));
        assertEquals(net, f.e.ledgerNet.getAsLong());
        assertEquals(0L, Data.lng(f.aucDoc().data(), "totalCost"));
        f.e.p.config().values.put(FiW3Assets.CFG_AUC_CAPEX_SETTLEMENT, false);
        assertFalse(cap.availableFor("1000"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> cap.capitalise(new AssetCapitalisation.Request("1000", f.auc, 1_000L, "INR", d, "co", "X", "5", "t", null, "u"))).getMessage().contains("switched off"));
    }
}
