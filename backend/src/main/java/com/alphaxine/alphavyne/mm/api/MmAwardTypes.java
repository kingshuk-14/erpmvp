package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * What an awarded sourcing event leaves behind in purchasing besides the order (SRC-013): the agreed price as a purchasing price condition (valid for the contract term, with optional
 * quantity scales) and the vendor's purchasing data (payment terms and lead time agreed in the award). Both are created by the hand-off from the award, never re-keyed.
 */
@Component
public class MmAwardTypes implements DocTypeProvider {
    public static final String MODULE = "mm";
    public static final String PRICECOND = "PRICECOND", VENDORPURCH = "VENDORPURCH";
    public static final String P_HANDOFF = "mm.award.handoff", P_RELEASE_SCHEDULE = MmScheduleTypes.P_RELEASE, P_COND_MANAGE = "mm.pricecond.supersede";

    @Override
    public List<DocType> docTypes() {
        DocType pc = DocType.of(MODULE, PRICECOND, "Purchasing price condition").prefix("PCN").statuses("ACTIVE", "SUPERSEDED").initial("ACTIVE").editable("ACTIVE").plant("plant").date("validFrom").currency("currency").partner("vendor", "VENDOR").optionalLines()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("material", "Material", Type.MATERIAL, true))
                .field(new Field("plant", "Plant (blank = every plant)", Type.PLANT, false)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("uom", "Unit", Type.UOM, false))
                .field(new Field("unitPrice", "Unit price (minor units)", Type.MONEY, true)).field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to", Type.DATE, true))
                .field(new Field("source", "Source (AWARD or MANUAL)", Type.TEXT, false)).field(new Field("event", "Sourcing event it came from", Type.TEXT, false)).field(new Field("contract", "Contract it came from", Type.TEXT, false))
                .field(new Field("vendorMaterialNo", "Vendor's material number (wave B2)", Type.TEXT, false)).field(new Field("minQty", "Minimum order quantity", Type.QTY, false)).field(new Field("orderUom", "Order unit", Type.UOM, false))
                .field(new Field("plannedDeliveryDays", "Planned delivery time (days)", Type.NUMBER, false)).field(new Field("discountBp", "Discount (basis points of the price)", Type.NUMBER, false)).field(new Field("surchargeBp", "Surcharge (basis points of the price)", Type.NUMBER, false))
                .field(new Field("freightPerUnit", "Freight per unit (minor units)", Type.MONEY, false))
                .line(new Field("fromQty", "From quantity", Type.QTY, true)).line(new Field("unitPrice", "Unit price at that quantity (minor units)", Type.MONEY, true))
                .transition(new Transition("supersede", "Supersede", List.of("ACTIVE"), "SUPERSEDED", P_COND_MANAGE)).build();
        DocType vp = DocType.of(MODULE, VENDORPURCH, "Vendor purchasing data").prefix("VPD").statuses("ACTIVE").initial("ACTIVE").editable("ACTIVE").plant(null).date(null).currency(null).partner("vendor", "VENDOR").optionalLines()
                .field(new Field("vendor", "Vendor", Type.PARTNER, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true))
                .field(new Field("paymentTerms", "Payment terms agreed", Type.TEXT, false)).field(new Field("leadTimeDays", "Delivery lead time in days", Type.NUMBER, false))
                .field(new Field("purchasingBlock", "Purchasing block: no new order (wave B2)", Type.BOOL, false)).field(new Field("blockReason", "Reason for the block", Type.TEXT, false)).field(new Field("incoterm", "Incoterm", Type.TEXT, false))
                .field(new Field("minOrderValue", "Minimum order value (minor units)", Type.MONEY, false)).field(new Field("toleranceGroup", "Invoice tolerance group", Type.TEXT, false))
                .field(new Field("lastEvent", "Latest sourcing event that updated it", Type.TEXT, false)).field(new Field("lastContract", "Latest contract that updated it", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false)).build();
        return List.of(pc, vp);
    }
}
