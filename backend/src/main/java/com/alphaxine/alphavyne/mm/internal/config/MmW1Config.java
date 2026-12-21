package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W1 switches of Purchasing. All off (or blank / 0 = none) by default. */
@Component
public class MmW1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(MmW1.CFG_LINE_COST_OBJECTS, ValueType.BOOLEAN, "Cost objects on requisition and order lines: a requisition line and a goods or service order line may name a cost centre, project (with WBS) or order, and an internal order. The open order lines then count as commitments of the cost object. Off by default: the fields are refused.", false),
                new ConfigKeySpec(MmW1.CFG_PO_TYPES, ValueType.BOOLEAN, "Order types (MM-023, MM-038): an order may name a type; a LIMIT or BLANKET order needs a validity and a value limit, its total and the invoices against it stay within the limit and the invoice date within the validity. Off by default.", false),
                new ConfigKeySpec(MmW1.CFG_PDF_TEXTS, ValueType.BOOLEAN, "The printed purchase order shows the header text, the incoterm and its place, the ship-to address, the vendor contact, line texts and the terms text of the order (A-1520). Off by default: the PDF is unchanged.", false),
                new ConfigKeySpec(MmW1.CFG_OVERDUE_COMPANY, ValueType.STRING, "The company code the overdue-delivery job serves when alphavyne.jobs.mm-overdue.company-code is not set (A-1521). Blank = the job refuses to start. NOT set by the product.", ""),
                new ConfigKeySpec(MmW1.CFG_EXPIRY_COMPANY, ValueType.STRING, "The company code the expiry and release reminder job serves (MM-100). Blank = the job does nothing. NOT set by the product.", ""),
                new ConfigKeySpec(MmW1.CFG_EXPIRY_DAYS, ValueType.NUMBER, "Expiry alert: a LIMIT or BLANKET order that ends within this many days is reported on the topic mm.po.validity_expiring (0 = no alert). NOT set by the product.", 0L),
                new ConfigKeySpec(MmW1.CFG_REMINDER_DAYS, ValueType.NUMBER, "Release reminder: a draft order older than this many days is reported on the topic mm.po.release_reminder (0 = no reminder). NOT set by the product.", 0L));
    }
}
