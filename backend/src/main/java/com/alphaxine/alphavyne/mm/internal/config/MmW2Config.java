package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W2 switches of Materials. All off (or 0 = none) by default. */
@Component
public class MmW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(MmW2.CFG_COUNT, ValueType.BOOLEAN, "Physical inventory count documents (MM-056): a count freezes the book quantity, takes counts and recounts, and posts the differences as a stock adjustment. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_COUNT_TOLERANCE_BP, ValueType.NUMBER, "Count tolerance in basis points of the book quantity: a difference above it (or any difference when 0) must be approved by someone other than the person who finished the count.", 0),
                new ConfigKeySpec(MmW2.CFG_MASS_CHANGE, ValueType.BOOLEAN, "Mass change of plant data (MM-005): one allowed field set on many materials with a preview. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_BATCH_MASTER, ValueType.BOOLEAN, "Batch master records (MM-058): characteristics, expiry and a status per batch, and batch determination. They do not yet gate stock movements. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_BATCH_RULE, ValueType.STRING, "Batch determination order: FEFO (earliest expiry first) or FIFO (oldest manufacture first). Blank = FEFO.", "FEFO"),
                new ConfigKeySpec(MmW2.CFG_DUP_VENDOR, ValueType.BOOLEAN, "Vendor tax data (MM-019): a PAN already held by another vendor is refused. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_ONETIME_MAX, ValueType.NUMBER, "One-time vendors (MM-019): the largest total of one purchase order to a vendor flagged oneTime, in minor units (0 = no limit).", 0),
                new ConfigKeySpec(MmW2.CFG_PO_TAX_DEFAULT, ValueType.BOOLEAN, "Purchase order lines without a tax code take the vendor's default tax code (MM-042). No tax is calculated. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_PO_SCHEDULE, ValueType.BOOLEAN, "Order schedule lines (MM-036): several delivery dates and quantities per order line, with an overdue (expediting) list. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_PLAN_PR, ValueType.BOOLEAN, "Requisitions from planned requirements (MM-029): production planning's planned requirements become draft requisitions. Needs an implementation of PlannedRequirements. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_UOM_CONVERT, ValueType.BOOLEAN, "Order units (MM-004): a purchase order line in another unit than the material's base unit needs an alternative-unit entry (Admin Console, Alternative units); the line then carries its quantity in the base unit (baseQty). Stock and receipts still use the quantity as entered. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_TAXID_VALIDATE, ValueType.BOOLEAN, "Vendor tax data (MM-012): the PAN entered is checked with the platform tax-id check (holder letters are configuration) and the GSTIN against mm.vendor_tax.gstin_pattern. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_GSTIN_PATTERN, ValueType.STRING, "Vendor tax data: a regular expression a GSTIN must match, set by the company (the product ships none; blank = no check).", ""),
                new ConfigKeySpec(MmW2.CFG_MSME, ValueType.BOOLEAN, "MSME payment tracking (MM-084): a report of open invoices of vendors flagged msmeRegistered in their tax data that are older than mm.msme.days. Needs Finance to supply the open items; without them the report refuses to run. Off by default.", false),
                new ConfigKeySpec(MmW2.CFG_MSME_DAYS, ValueType.NUMBER, "MSME payment tracking: the number of days from the invoice date after which an open invoice is overdue. Not set by the product (a statutory period is a company decision, A-1965); 0 = the report refuses to run.", 0),
                new ConfigKeySpec(MmW2.CFG_PS_SES_BOOK, ValueType.BOOLEAN, "Service receipt from a Projects service entry sheet (PS-051): booking an approved PS_SES sheet creates and posts a goods receipt for the SERVICE purchase order line it names. Needs mm.service_accrual_enabled. Off by default; the sheet stays approved while it is off.", false),
                new ConfigKeySpec(MmW2.CFG_COUNT_SELF, ValueType.BOOLEAN, "A count may be approved by the person who finished it, whatever the difference. Off by default.", false));
    }
}
