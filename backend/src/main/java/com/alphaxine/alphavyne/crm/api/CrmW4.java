package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/** Wave W4 CRM: sending the satisfaction survey of a resolved ticket by e-mail (CRM-040). Off by default; nothing is sent without the wording and the sender set up in Mail settings. */
public final class CrmW4 {
    private CrmW4() {}

    public static final String CFG_SURVEY_SEND = "crm.w4.survey_send", CFG_SURVEY_SUBJECT = "crm.w4.survey_subject", CFG_SURVEY_BODY = "crm.w4.survey_body", CFG_SURVEY_URL = "crm.w4.survey_url";
    public static final String P_SURVEY_SEND = "crm.survey.send", P_SURVEY_READ = "crm.survey.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_SURVEY_SEND, "Send the satisfaction survey of a resolved ticket to the customer by e-mail"), new PermissionDef(P_SURVEY_READ, "View the resolved tickets that have not been sent a satisfaction survey"));
    }
}
