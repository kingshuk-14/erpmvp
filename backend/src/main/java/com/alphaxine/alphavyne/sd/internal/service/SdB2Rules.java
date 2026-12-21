package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdB2;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/** Wave B2 rules of the sales order: reason codes (SD-020) and billing / delivery blocks (SD-056). Used by the order, delivery and billing services; with the switches off it changes nothing. */
final class SdB2Rules {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    SdB2Rules(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    boolean blocksOn(String company) { return config.bool(SdB2.CFG_BLOCKS, company); }

    /** The active reason of the kind, or null when none is given and none is required. */
    String reason(Map<String, Object> params, String reasonKind, String company, String what) {
        String code = Data.str(params, "reasonCode");
        if (code == null || code.isBlank()) {
            if (config.bool(SdB2.CFG_REASONS_REQUIRED, company)) throw new PlatformException.Invalid("Give a reason code (reasonCode) for " + what + ": sd.reasons.required is on.");
            return null;
        }
        Doc r = stores.of("sd").find("ref." + SdB2.REASON, code.trim().toUpperCase(java.util.Locale.ROOT)).orElse(null);
        if (r == null || !"ACTIVE".equals(r.status())) throw new PlatformException.Invalid("Reason code '" + code + "' does not exist or is not active.");
        if (!reasonKind.equals(Data.str(r.data(), "reasonKind"))) throw new PlatformException.Invalid("Reason code " + r.number() + " is for " + Data.str(r.data(), "reasonKind") + ", not for " + reasonKind + ".");
        return r.number();
    }

    /** The order transitions of this wave: cancel with a reason, and the four block actions. Null when the action is not one of them. */
    Doc transition(Doc so, String action, Map<String, Object> params, Principal by) {
        String at = Instant.now(clock).toString();
        switch (action) {
            case "cancel": {
                String code = reason(params, "CANCELLATION", so.companyCode(), "cancelling the order");
                return code == null ? so : so.put("cancelReason", code);
            }
            case "block_billing": case "block_delivery": {
                requireOn(so);
                boolean billing = action.equals("block_billing");
                String field = billing ? "billingBlock" : "deliveryBlock";
                if (Data.str(so.data(), field) != null || Data.bool(so.data(), field + "Active")) throw new PlatformException.Invalid("Order " + so.number() + " already has a " + (billing ? "billing" : "delivery") + " block.");
                String code = reason(params, billing ? "BILLING_BLOCK" : "DELIVERY_BLOCK", so.companyCode(), "the " + (billing ? "billing" : "delivery") + " block");
                return so.put(field + "Active", true).put(field, code).put(field + "By", by.username()).put(field + "At", at);
            }
            case "release_billing": case "release_delivery": {
                requireOn(so);
                boolean billing = action.equals("release_billing");
                String field = billing ? "billingBlock" : "deliveryBlock";
                if (!Data.bool(so.data(), field + "Active")) throw new PlatformException.Invalid("Order " + so.number() + " has no " + (billing ? "billing" : "delivery") + " block.");
                return so.put(field + "Active", false).put(field, null).put(field + "ReleasedBy", by.username()).put(field + "ReleasedAt", at);
            }
            default: return null;
        }
    }

    private void requireOn(Doc so) { if (!blocksOn(so.companyCode())) throw new PlatformException.Invalid("Billing and delivery blocks are not switched on (sd.blocks.enabled)."); }

    /** A message when the order is blocked for this purpose ("billing" or "delivery"), else null. A block set earlier is ignored while the switch is off. */
    String blocked(Doc so, String purpose) {
        if (so == null || !blocksOn(so.companyCode())) return null;
        String field = "billing".equals(purpose) ? "billingBlock" : "deliveryBlock";
        if (!Data.bool(so.data(), field + "Active")) return null;
        String code = Data.str(so.data(), field);
        return "Order " + so.number() + " has a " + purpose + " block" + (code == null ? "" : " (reason " + code + ")") + "; release it first.";
    }
}
