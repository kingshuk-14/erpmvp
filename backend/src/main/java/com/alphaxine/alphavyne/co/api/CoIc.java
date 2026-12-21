package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * CO-072 intercompany cost allocation (also the engine behind PS-062 cross-entity cost recharge): a provider company code recharges the cost of one of its cost centres to a cost centre of another company code
 * on an agreement, with an optional mark-up. Posts both entities through account determination (events IC_RECHARGE_PROVIDER and IC_RECHARGE_RECEIVER, which Finance must map: docs/gapW3/FI_POSTING_EVENTS_FOR_INTEGRATOR.sql)
 * and moves the cost between the two cost centres. Off by default; both companies must use the same currency (a recharge across currencies is refused: A-2171). No mark-up, no agreement and no account ships.
 */
public final class CoIc {
    private CoIc() {}

    public static final String AGREEMENT = "CO_IC_AGREEMENT", RECHARGE = "CO_IC_RECHARGE";
    public static final String CFG_ENABLED = "co.ic.recharge_enabled";
    public static final String ELEMENT_SENT = "IC_RECHARGE_SENT", ELEMENT_RECEIVED = "IC_RECHARGE_RECEIVED";
    public static final String P_PROPOSAL = "co.icrecharge.read";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_PROPOSAL, "View the cost of a provider cost centre that an intercompany agreement would recharge for a period")); }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", AGREEMENT, "Intercompany recharge agreement (CO-072): provider company code and cost centre recharge their cost to a cost centre of another company code, with a mark-up in basis points. Both companies must have the same currency. None ship",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("providerCompany", "Provider company code", Type.TEXT, true), new Field("providerCostCentre", "Provider cost centre (whose cost is recharged)", Type.TEXT, true),
                        new Field("receiverCompany", "Receiver company code", Type.TEXT, true), new Field("receiverCostCentre", "Receiver cost centre (takes the cost)", Type.TEXT, true),
                        new Field("markupBp", "Mark-up in basis points of the cost recharged (0 = at cost; the rate is a transfer-pricing decision: A-2170)", Type.NUMBER, false), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "icagreement"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", RECHARGE, "Intercompany recharge").prefix("ICR").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Provider company code", Type.COMPANY, true)).field(Field.ref("agreement", "Agreement", true, AGREEMENT)).field(new Field("postingDate", "Posting date", Type.DATE, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("cost", "Cost recharged, minor units (see the proposal report)", Type.MONEY, true))
                .field(new Field("markup", "Mark-up (set by the system)", Type.MONEY, false)).field(new Field("total", "Total charged (set by the system)", Type.MONEY, false)).field(new Field("basis", "Basis of the cost (period, hours, allocation key)", Type.TEXT, false)).field(new Field("sourceKey", "Source key (set when a draft is proposed from project labour: one recharge per project, period and provider company)", Type.TEXT, false))
                .transition(new Transition("post", "Post the recharge in both companies (goes through the approval chain configured for Intercompany recharge, if any)", List.of("DRAFT"), "POSTED", "co.icrecharge.post", true))
                .transition(new Transition("reverse", "Reverse the recharge in both companies", List.of("POSTED"), "REVERSED", "co.icrecharge.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
