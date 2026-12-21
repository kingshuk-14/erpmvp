package com.alphaxine.alphavyne.platform.privacy.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Personal-data tags (Admin Console, Module configuration > privacy): nothing is built in; the inventory also lists fields that look personal and are not tagged yet. */
@Component
public class PrivacyTypes implements DocTypeProvider {
    public static final String MODULE = "privacy", PII_FIELD = "PII_FIELD", PURPOSE = "PURPOSE", NOTICE = "NOTICE", CONSENT = "CONSENT", REQUEST = "PRIVACYREQ";
    public static final String CONSENTS_ENABLED = "privacy.consent.enabled", REQUESTS_ENABLED = "privacy.requests.enabled";
    public static final String[] DATA_CLASSES = {"IDENTITY", "CONTACT", "FINANCIAL", "EMPLOYMENT", "SENSITIVE", "OTHER"};
    public static final String[] LEGAL_BASES = {"CONSENT", "CONTRACT", "LEGAL_OBLIGATION", "LEGITIMATE_USE", "NOT_DECIDED"};

    private static Field text(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }

    @Override public List<DocType> docTypes() {
        DocType consent = DocType.of(MODULE, CONSENT, "Consent record").prefix("CN").statuses("GIVEN", "WITHDRAWN").initial("GIVEN").editable().company(null).date(null).currency(null)
                .field(text("subject", "Person (login, e-mail address or employee number, as the modules identify them)", true)).field(Field.ref("purpose", "Purpose the person agreed to", true, PURPOSE)).field(Field.ref("notice", "Notice version shown", true, NOTICE))
                .field(new Field("givenOn", "Given on", Type.DATE, true)).field(Field.enumOf("channel", "How it was given", true, "WEB", "PAPER", "EMAIL", "RECORDED_CALL", "IMPORT")).field(text("evidence", "Evidence (reference to the form, mail or recording; no copy of personal data here)", false))
                .field(new Field("withdrawnOn", "Withdrawn on (set by the system)", Type.DATE, false)).field(text("withdrawReason", "Reason for withdrawal (set by the withdraw action)", false))
                .transition(new DocType.Transition("withdraw", "Withdraw", List.of("GIVEN"), "WITHDRAWN", "privacy.consent.withdraw", false, List.of(text("reason", "Reason", false)))).optionalLines().build();
        DocType req = DocType.of(MODULE, REQUEST, "Data subject request").prefix("PR").statuses("RECEIVED", "VERIFIED", "IN_PROGRESS", "COMPLETED", "REFUSED").initial("RECEIVED").editable("RECEIVED").company(null).date(null).currency(null)
                .field(text("subject", "Person making or concerned by the request (login, e-mail address or employee number)", true)).field(Field.enumOf("requestType", "Request", true, "ACCESS", "CORRECTION", "ERASURE", "PORTABILITY", "OBJECTION"))
                .field(new Field("receivedOn", "Received on", Type.DATE, true)).field(Field.enumOf("channel", "How it arrived", true, "EMAIL", "PORTAL", "LETTER", "IN_PERSON", "OTHER")).field(new Field("dueOn", "Due on (set from privacy.request.response_days)", Type.DATE, false))
                .field(text("identityNote", "How identity was verified (set by the verify action)", false)).field(text("outcome", "Outcome or reason for refusal (set by the closing action)", false)).field(new Field("closedOn", "Closed on (set by the system)", Type.DATE, false))
                .transition(new DocType.Transition("verify", "Identity verified", List.of("RECEIVED"), "VERIFIED", "privacy.privacyreq.handle", false, List.of(text("identityNote", "How identity was verified", true))))
                .transition(new DocType.Transition("start", "Start handling", List.of("VERIFIED"), "IN_PROGRESS", "privacy.privacyreq.handle"))
                .transition(new DocType.Transition("complete", "Complete", List.of("IN_PROGRESS"), "COMPLETED", "privacy.privacyreq.handle", false, List.of(text("outcome", "What was done (the access export, correction, erasure run or reason it was limited)", true))))
                .transition(new DocType.Transition("refuse", "Refuse", List.of("RECEIVED", "VERIFIED", "IN_PROGRESS"), "REFUSED", "privacy.privacyreq.handle", false, List.of(text("outcome", "Reason (legal retention, identity not verified, ...)", true)))).optionalLines().build();
        return List.of(consent, req);
    }

    @Override public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, PII_FIELD, "Personal-data tags: which field of which document type holds personal data (DPDP inventory, PLATFORM-124)",
                List.of(new Field("module", "Module of the document type, e.g. hcm", Type.TEXT, true), new Field("docKind", "Document or reference kind, e.g. EMPLOYEE", Type.TEXT, true),
                        new Field("field", "Field name as in the document type, e.g. email", Type.TEXT, true), Field.enumOf("dataClass", "Class of data", true, DATA_CLASSES),
                        Field.enumOf("legalBasis", "Legal basis for holding it (Legal decides; NOT_DECIDED is shown as a gap)", true, LEGAL_BASES),
                        new Field("retentionKey", "Configuration key of its retention period, e.g. privacy.retention.employee_record_years_after_exit (blank = none)", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false)), "tag"),
                new RefKind(MODULE, PURPOSE, "Processing purposes (PLATFORM-122, DPDP): what personal data is used for and on which legal basis. None shipped: Legal enters them",
                        List.of(text("name", "Name", true), Field.enumOf("legalBasis", "Legal basis", true, LEGAL_BASES), text("description", "What the data is used for, in plain words", true), text("retentionKey", "Configuration key of the retention period (blank = none)", false)), "purpose"),
                new RefKind(MODULE, NOTICE, "Privacy notice versions (PLATFORM-122): which text was shown from which date. The wording is Legal's (A-226); only the version, language and a reference are kept here",
                        List.of(text("version", "Version label", true), text("language", "Language code", true), new Field("effectiveFrom", "Valid from", Type.DATE, true), text("reference", "Where the text is kept (document store number or address)", true), new Field("text", "The notice text, if kept here", Type.TEXTAREA, false)), "notice"));
    }
}
