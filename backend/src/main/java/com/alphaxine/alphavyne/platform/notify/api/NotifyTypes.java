package com.alphaxine.alphavyne.platform.notify.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Notification templates and rules are configuration data (Admin Console, Module configuration): nothing is built in; the demo seed is labelled demo and only loaded on demo installations. */
@Component
public class NotifyTypes implements DocTypeProvider {
    public static final String MODULE = "notify", TEMPLATE = "NOTIFY_TEMPLATE", RULE = "NOTIFY_RULE", OUTPUT_RULE = "OUTPUT_RULE";
    public static final String[] OUTPUT_CHANNELS = {"PRINT", "EMAIL", "PORTAL"};
    public static final String[] RECIPIENT_TYPES = {"USER", "EMAIL", "RELATION", "CREATOR"};

    @Override public List<DocType> docTypes() { return List.of(); }

    @Override public List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, TEMPLATE, "Notification templates: text with {{placeholders}} per language. A family groups the languages of one message",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("family", "Family (the rules refer to this; several languages share it), e.g. LEAVE_SUBMITTED", Type.TEXT, true),
                                new Field("language", "Language code (en, hi, bn...)", Type.TEXT, true), new Field("subject", "Subject (placeholders allowed: {{number}}, {{data.fromDate}}...)", Type.TEXT, true),
                                new Field("body", "Text (placeholders allowed; plain text only)", Type.TEXTAREA, true), new Field("demo", "DEMO record (an example, not advice)", Type.BOOL, false)), "template"),
                new RefKind(MODULE, RULE, "Notification rules: when an event happens, tell somebody using a template family",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("topic", "Event topic, e.g. hcm.leaverequest.submitted; a trailing * matches a prefix (hcm.leaverequest.*)", Type.TEXT, true),
                                new Field("whenField", "Only when this field of the document equals the value below (blank = always), e.g. status", Type.TEXT, false), new Field("whenValue", "Value", Type.TEXT, false),
                                Field.enumOf("recipientType", "Who is told: USER (a login), EMAIL (a fixed address), RELATION (a relation such as the employee's manager), CREATOR (who created the document)", true, RECIPIENT_TYPES),
                                new Field("recipientValue", "Login, e-mail address or relation code (not used for CREATOR)", Type.TEXT, false), new Field("family", "Template family", Type.TEXT, true),
                                Field.enumOf("channel", "Channel (e-mail also needs notify.email.enabled and the mail channel)", true, "IN_APP", "EMAIL", "BOTH"), Field.enumOf("mailKind", "Mail sender identity", false, "HR_NOTICE", "ALERT"),
                                new Field("demo", "DEMO record", Type.BOOL, false)), "rule"),
                new RefKind(MODULE, OUTPUT_RULE, "Output determination (PLATFORM-055): which output (print, e-mail, portal) a document gets, and with which template family, by document type, company and country. The most specific rule wins per channel",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("docType", "Document type, module.KIND, e.g. sd.INVOICE", Type.TEXT, true), new Field("company", "Company code (blank = all)", Type.TEXT, false),
                                new Field("country", "Country of the business partner, ISO code (blank = all)", Type.TEXT, false), Field.enumOf("channel", "Channel", true, OUTPUT_CHANNELS),
                                new Field("family", "Template family or layout code to use", Type.TEXT, true), new Field("language", "Language (blank = the partner's, else en)", Type.TEXT, false),
                                new Field("copies", "Copies (print only; blank = 1)", Type.NUMBER, false), new Field("priority", "Priority when two rules are equally specific: the higher wins", Type.NUMBER, false),
                                new Field("demo", "DEMO record", Type.BOOL, false)), "outputrule"));
    }

    /** Demo installations only (flagged demo, inert while notify.enabled is off): the leave notifications of HCM-043 as an example of templates and rules. Production starts empty. */
    @Override public List<RefSeed> demoReferenceData() {
        return List.of(
                new RefSeed(TEMPLATE, "DEMO-LEAVE-SUB-EN", Map.of("name", "Leave submitted (demo)", "family", "LEAVE_SUBMITTED", "language", "en", "subject", "Leave request {{number}} needs your decision",
                        "body", "{{data.employee}} has asked for leave from {{data.fromDate}} to {{data.toDate}}. Open the request {{number}} in AlphaVyne to decide. (Demo wording)", "demo", true)),
                new RefSeed(TEMPLATE, "DEMO-LEAVE-DEC-EN", Map.of("name", "Leave decided (demo)", "family", "LEAVE_DECIDED", "language", "en", "subject", "Your leave request {{number}} is {{status}}",
                        "body", "Your leave request {{number}} from {{data.fromDate}} to {{data.toDate}} is now {{status}}. (Demo wording)", "demo", true)),
                new RefSeed(RULE, "DEMO-LEAVE-SUBMIT", Map.of("name", "Leave submitted: tell the manager (demo)", "topic", "hcm.leaverequest.submit", "recipientType", "RELATION", "recipientValue", "hcm.employee_manager",
                        "family", "LEAVE_SUBMITTED", "channel", "BOTH", "mailKind", "HR_NOTICE", "demo", true)),
                new RefSeed(RULE, "DEMO-LEAVE-APPROVE", Map.of("name", "Leave approved: tell the employee (demo)", "topic", "hcm.leaverequest.approve", "recipientType", "RELATION", "recipientValue", "hcm.employee",
                        "family", "LEAVE_DECIDED", "channel", "BOTH", "mailKind", "HR_NOTICE", "demo", true)),
                new RefSeed(RULE, "DEMO-LEAVE-REJECT", Map.of("name", "Leave rejected: tell the employee (demo)", "topic", "hcm.leaverequest.reject", "recipientType", "RELATION", "recipientValue", "hcm.employee",
                        "family", "LEAVE_DECIDED", "channel", "BOTH", "mailKind", "HR_NOTICE", "demo", true)));
    }
}
