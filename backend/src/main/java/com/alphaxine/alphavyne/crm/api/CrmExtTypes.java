package com.alphaxine.alphavyne.crm.api;

import static com.alphaxine.alphavyne.crm.api.CrmDocTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import java.util.List;

/** The later CRM documents, kept apart from {@link CrmDocTypes}: the messages of a service ticket (customer portal, CRM-007). */
final class CrmExtTypes {
    private CrmExtTypes() {}

    private static DocType link() {
        return DocType.of(MODULE, ACCOUNT_LINK, "Account relationship (hierarchy)").prefix("AL").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null).partner("child", "CUSTOMER")
                .field(new Field("parent", "Parent account (customer)", Type.PARTNER, true)).field(new Field("child", "Child account (customer)", Type.PARTNER, true))
                .field(Field.enumOf("relation", "Relationship", true, RELATIONS)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new DocType.Transition("end", "End the relationship", List.of("ACTIVE"), "ENDED", P_LINK_END)).build();
    }

    private static DocType touch() {
        return DocType.of(MODULE, TOUCH, "Campaign touch (a customer or lead reached by a campaign)").prefix("TC").statuses("POSTED").initial("POSTED").editable().company(null).date("touchDate").currency(null).partner("customer", "CUSTOMER")
                .field(Field.doc("campaign", "Campaign", true, CAMPAIGN)).field(new Field("customer", "Customer account (or a lead below)", Type.PARTNER, false)).field(Field.doc("lead", "Lead (or a customer above)", false, LEAD))
                .field(new Field("touchDate", "Date of the touch", Type.DATE, true)).field(Field.enumOf("type", "Type", true, TOUCH_TYPES)).field(new Field("note", "Note", Type.TEXT, false)).build();
    }

    static List<DocType> docTypes() {
        return List.of(link(), touch(), DocType.of(MODULE, TICKETMSG, "Ticket message (reply to the customer)").prefix("TM").statuses("POSTED").initial("POSTED").editable().company(null).date(null).currency(null)
                .field(Field.doc("ticket", "Service ticket", true, TICKET)).field(new Field("text", "Message to the customer (the customer sees it in the portal)", Type.TEXTAREA, true)).field(new Field("internal", "Internal note: tick to keep this message for staff only; the customer never sees it", Type.BOOL, false))
                .field(Field.enumOf("from", "From (set by the system)", false, "AGENT", "CUSTOMER")).field(new Field("author", "Author (set by the system)", Type.TEXT, false)).build());
    }
}
