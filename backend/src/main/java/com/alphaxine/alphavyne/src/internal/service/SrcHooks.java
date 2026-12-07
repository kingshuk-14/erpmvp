package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The DocEngine hook of every sourcing document type: sends each document to the service that owns its rules (see {@link SourcingService} and {@link SrcKit}). */
public final class SrcHooks {
    private SrcHooks() {}

    @Component
    public static class Router implements DocHook {
        private final SourcingService s;
        private final SrcKit k;

        public Router(SourcingService s, SrcKit k) {
            this.s = s;
            this.k = k;
        }

        @Override public String module() { return "src"; }
        @Override public String kind() { return "*"; }
        @Override public boolean handles(String kind) { return true; }

        @Override
        public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (creating && SrcDocTypes.SYSTEM_KINDS.contains(d.kind())) throw new PlatformException.Invalid(d.kind() + " documents are written by the system (portal, auction, scorecard and risk runs) and cannot be created by hand.");
            switch (d.kind()) {
                case SrcDocTypes.RFQ -> { return s.beforeSaveRfq(d); }
                case SrcDocTypes.BID -> { return s.beforeSaveBid(d, by); }
                case SrcDocTypes.CONTRACT -> { return k.contracts().save(s.beforeSaveContract(d)); }
                case SrcDocTypes.QNAIRE -> { return k.questionnaires().saveTemplate(d); }
                case SrcDocTypes.RFXRESP -> { return k.questionnaires().saveResponse(d, creating); }
                case SrcDocTypes.AUCTION -> { return k.auctions().saveAuction(d); }
                case SrcDocTypes.SUPDOC -> { return k.onboarding().saveDocument(d); }
                case SrcDocTypes.SUPPROFILE -> { return k.onboarding().saveProfile(d, creating); }
                case SrcDocTypes.PORTALACCT -> { return k.accounts().save(d); }
                case SrcDocTypes.OBLIGATION -> { return k.contracts().saveObligation(d); }
                case SrcDocTypes.SUPQUERY -> { return creating ? d.put("messages", List.of(Data.mapOf("at", k.core().now().toString(), "by", by.username(), "side", "BUYER", "text", Data.str(d.data(), "text")))) : d; }
                case SrcDocTypes.SAVING -> {
                    if (Data.lng(d.data(), "baselineUnitPrice") <= 0 || Data.lng(d.data(), "negotiatedUnitPrice") <= 0) throw new PlatformException.Invalid("Baseline and negotiated prices must be above zero.");
                    return d;
                }
                default -> { return d; }
            }
        }

        @Override
        public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
            switch (d.kind()) {
                case SrcDocTypes.SUPPLIER_REG -> {
                    if ("approve".equals(action)) k.onboarding().beforeApprove(d);
                    Doc out = s.onRegistration(d, action, params, by);
                    if ("approve".equals(action)) k.onboarding().afterApprove(d, Data.str(out.data(), "partnerNumber"), by);
                    return k.onboarding().actRegistration(out, action, params);
                }
                case SrcDocTypes.RFQ -> {
                    if ("invite".equals(action)) {
                        Doc cat = Data.str(d.data(), "category") == null ? null : k.core().ref(SrcDocTypes.CATEGORY, Data.str(d.data(), "category")).orElse(null);
                        boolean need = k.core().config().bool(SrcConfigKeys.REQUIRE_QUALIFIED, "*") || (cat != null && Data.bool(cat.data(), "requireQualified"));
                        String blocked = k.onboarding().inviteBlocker(Data.str(params, "vendor"), need);
                        if (blocked != null) throw new PlatformException.Invalid(blocked);
                    }
                    Doc out = s.onRfq(d, action, params, by);
                    if ("publish".equals(action) && Data.str(out.data(), "questionnaire") != null) {
                        Doc t = k.core().store().find(SrcDocTypes.QNAIRE, Data.str(out.data(), "questionnaire")).orElseThrow();
                        if (!"ACTIVE".equals(t.status())) throw new PlatformException.Invalid("Questionnaire " + t.number() + " is " + t.status() + "; publish with an active one.");
                        out = out.put("questions", k.questionnaires().snapshot(t));
                    }
                    return out;
                }
                case SrcDocTypes.BID -> { return s.onBid(d, action, params, by); }
                case SrcDocTypes.CONTRACT -> { return k.contracts().act(d, action, params, by); }
                case SrcDocTypes.QNAIRE -> { return k.questionnaires().actTemplate(d, action); }
                case SrcDocTypes.RFXRESP -> { return k.questionnaires().actResponse(d, action, by); }
                case SrcDocTypes.AUCTION -> { return k.auctions().actAuction(d, action, params, by); }
                case SrcDocTypes.SUPDOC -> { return k.onboarding().actDocument(d, action, by); }
                case SrcDocTypes.SUPPROFILE -> { return k.onboarding().actProfile(d, action, params, by); }
                case SrcDocTypes.PORTALACCT -> { return k.accounts().act(d, action, params, by); }
                case SrcDocTypes.OBLIGATION -> { return k.contracts().actObligation(d, action, by); }
                case SrcDocTypes.SUPQUERY -> {
                    if (!"reply".equals(action)) return d;
                    List<Map<String, Object>> msgs = ContractService.listOf(d, "messages");
                    msgs.add(Data.mapOf("at", k.core().now().toString(), "by", by.username(), "side", "BUYER", "text", Data.str(params, "text")));
                    return d.put("messages", msgs);
                }
                case SrcDocTypes.PORTALINV -> {
                    if ("accept".equals(action) && Data.str(params, "ivNumber") != null) {
                        k.core().links().link(new DocumentRef("SRC_PORTALINV", d.number()), new DocumentRef("MM_IV", Data.str(params, "ivNumber")), DocumentLinks.Kind.FOLLOW_ON, null, by.username());
                        return d.put("ivNumber", Data.str(params, "ivNumber"));
                    }
                    return d;
                }
                default -> { return d; }
            }
        }
    }
}
