package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Wave W2 Sourcing: guided requests from the services catalogue that become purchase requisitions under the catalogue's policy (SRC-059), and bid security records - earnest money, performance guarantee, tender fee - with
 * validity, release and forfeiture (SRC-052). Both switches default to off. Neither posts to the ledger; a deposit that is money is recorded here and handled in Finance.
 */
@Component
public final class SrcW2 implements PermissionProvider {
    public static final String SECURITY = "BID_SECURITY";
    public static final String CFG_GUIDED = "src.guided.enabled", CFG_SECURITY = "src.bidsecurity.enabled", CFG_SECURITY_WARN_DAYS = "src.bidsecurity.warn_days", CFG_PORTAL_PAYMENTS = "src.portal.payments_enabled", CFG_ACK_UPDATES_PO = "src.poack.update_order", CFG_REG_QUESTIONNAIRE = "src.registration.questionnaire_required", CFG_PORTAL_RATE = "src.portal.rate_limit_per_minute", CFG_PUBLIC_EVENTS = "src.events.public_enabled", CFG_INVITE_EMAIL = "src.invite.email_enabled", CFG_PORTAL_URL = "src.portal.base_url", CFG_FILES = "src.files.enabled", CFG_FILES_MAX = "src.files.max_bytes", CFG_FILES_TYPES = "src.files.content_types", CFG_INV_LINES = "src.portalinv.lines_enabled", CFG_INV_PRICE_TOL = "src.portalinv.price_tolerance_bp", CFG_INV_CREATE_IV = "src.portalinv.create_iv";
    public static final String P_GUIDED = "src.guided.request", P_SECURITY_REPORT = "src.bidsecurity.report", P_PORTAL_PAYMENTS = "src.portal.payments", P_REG_ANSWER = "src.regquestionnaire.answer", P_INVITE_EMAIL = "src.rfq.invite_email", P_FILES = "src.files.upload", P_FILES_READ = "src.files.read";
    public static final String[] SECURITY_KINDS = {"EMD", "PERFORMANCE_GUARANTEE", "TENDER_FEE"}, INSTRUMENTS = {"BANK_GUARANTEE", "DEMAND_DRAFT", "TRANSFER", "OTHER"};

    @Override public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_GUIDED, "Raise a guided request from the services catalogue (creates a draft purchase requisition)"), new PermissionDef(P_SECURITY_REPORT, "View the bid securities that expire soon or are overdue for release"),
                new PermissionDef(P_PORTAL_PAYMENTS, "Portal: see the payment status of own invoices"),
                new PermissionDef(P_REG_ANSWER, "Record the answers of the registration questionnaire on a supplier registration"),
                new PermissionDef(P_INVITE_EMAIL, "Invite a supplier to a sourcing event by e-mail"), new PermissionDef(P_FILES, "Attach a file to a sourcing document (bid, supplier document, event)"), new PermissionDef(P_FILES_READ, "List the files attached to a sourcing document"));
    }

    /** Header field of a sourcing event: open to every portal supplier (SRC-005). Honoured only while src.events.public_enabled is on. */
    public static List<Field> rfqFields() { return List.of(new Field("publicEvent", "Open event: every registered portal supplier may see it and bid (needs src.events.public_enabled)", Type.BOOL, false)); }

    public static List<DocType> docTypes() {
        return List.of(DocType.of(SrcDocTypes.MODULE, SECURITY, "Bid security (EMD, guarantee, tender fee)").prefix("BSC").statuses("RECEIVED", "RELEASED", "FORFEITED", "CANCELLED").initial("RECEIVED").editable("RECEIVED").company(null).currency("currency").date("receivedOn")
                .partner("vendor", "VENDOR").amount("amount")
                .field(Field.doc("rfq", "Sourcing event", false, SrcDocTypes.RFQ)).field(Field.doc("contract", "Contract (performance guarantee)", false, SrcDocTypes.CONTRACT)).field(new Field("vendor", "Supplier", Type.PARTNER, true))
                .field(Field.enumOf("securityKind", "Kind", true, SECURITY_KINDS)).field(Field.enumOf("instrument", "Instrument", true, INSTRUMENTS)).field(new Field("reference", "Instrument number (guarantee, draft or transfer reference)", Type.TEXT, true))
                .field(new Field("issuer", "Issuing bank", Type.TEXT, false)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("amount", "Amount, minor units", Type.MONEY, true))
                .field(new Field("receivedOn", "Received on", Type.DATE, true)).field(new Field("validUntil", "Valid until", Type.DATE, false)).field(new Field("note", "Note", Type.TEXT, false))
                .field(new Field("closedOn", "Released or forfeited on (set by the system)", Type.DATE, false)).field(new Field("closedBy", "Closed by (set by the system)", Type.TEXT, false)).field(new Field("closeReason", "Reason (set by the system)", Type.TEXT, false)).optionalLines()
                .transition(new Transition("release", "Release (return) to the supplier", List.of("RECEIVED"), "RELEASED", "src.bidsecurity.release", false, List.of(new Field("note", "Note", Type.TEXT, false))))
                .transition(new Transition("forfeit", "Forfeit", List.of("RECEIVED"), "FORFEITED", "src.bidsecurity.forfeit", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel (entered by mistake)", List.of("RECEIVED"), "CANCELLED", "src.bidsecurity.cancel", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
