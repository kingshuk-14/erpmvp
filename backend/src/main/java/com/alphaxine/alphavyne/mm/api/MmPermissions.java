package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class MmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "mm.module.access";
    public static final String STOCK_READ = "mm.stock.read";
    public static final String MATDOC_READ = "mm.matdoc.read";
    public static final String MATCH_READ = "mm.match.read";
    public static final String CREATE_FROM = "mm.po.convert";
    public static final String PO_PRINT = "mm.po.print", PO_SEND = "mm.po.send";
    public static final String GRIR_READ = "mm.grir.read";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new MmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Materials module"), new PermissionDef(STOCK_READ, "View stock and valuation per material and plant"),
                new PermissionDef(MATDOC_READ, "View the material document history (every stock movement)"), new PermissionDef(GRIR_READ, "View the goods receipt / invoice receipt (GR/IR) balance per vendor and purchase order line, aged"), new PermissionDef(MATCH_READ, "Run the three-way match preview of a vendor invoice"),
                new PermissionDef(MmScheduleTypes.CONSUMPTION_READ, "View what a sourcing contract has been called off for (ordered, received, scheduled, remaining, open deliveries)"), new PermissionDef(PO_PRINT, "Download the purchase order PDF of a released order"), new PermissionDef(PO_SEND, "Send the purchase order PDF to the vendor through the e-mail channel"), new PermissionDef(CREATE_FROM, "Create purchase orders, goods receipts and invoices from other documents (requisition, contract, order)"));
    }
}
