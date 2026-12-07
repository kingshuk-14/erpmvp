package com.alphaxine.alphavyne.mm.api;

import static com.alphaxine.alphavyne.mm.api.MmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import java.util.List;

/** Delivery schedules against a sourcing contract (scheduling agreement release, MM-004): dated quantities that become one purchase order priced from the contract. */
public final class MmScheduleTypes {
    private MmScheduleTypes() {}

    public static final String SCHEDULE = "SCHEDULE";
    public static final String P_RELEASE = "mm.schedule.release", P_CANCEL = "mm.schedule.cancel", CONSUMPTION_READ = "mm.contractconsumption.read";

    public static List<DocType> docTypes() {
        return List.of(DocType.of(MODULE, SCHEDULE, "Delivery schedule (release against a contract)").prefix("SCH").statuses("DRAFT", "RELEASED", "CANCELLED").editable("DRAFT").plant("plant")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("contract", "Sourcing contract number", Type.TEXT, true)).field(new Field("plant", "Receiving plant", Type.PLANT, true))
                .field(new Field("docDate", "Schedule date", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("deliveryDate", "Delivery date", Type.DATE, true))
                .transition(new Transition("mark_released", "Record the order created", List.of("DRAFT"), "RELEASED", P_RELEASE, false, List.of(Field.doc("po", "Purchase order", true, MmDocTypes.PO))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_CANCEL)).build());
    }
}
