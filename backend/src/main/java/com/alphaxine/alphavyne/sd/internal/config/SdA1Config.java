package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave A1 switches of Sales. Off or neutral by default, so documents and postings are unchanged until a company turns them on. */
@Component
public class SdA1Config implements ConfigKeyProvider {
    public static final String PARTNER_DETERMINATION = "sd.partners.determination", BILL_TO_PAYER = "sd.partners.bill_to_payer", AMEND_ENABLED = "sd.order.amend_enabled", REAPPROVAL_BP = "sd.order.amend_reapproval_bp",
            APPROVAL_ENABLED = "sd.approval.enabled", APPROVAL_ORDER_VALUE = "sd.approval.order_value_min", APPROVAL_QUOTE_VALUE = "sd.approval.quotation_value_min", APPROVAL_DISCOUNT_BP = "sd.approval.discount_bp",
            OUTPUT_ENABLED = "sd.output.enabled", OUTPUT_NAME = "sd.output.company_name", OUTPUT_ADDRESS = "sd.output.company_address", OUTPUT_FOOTER = "sd.output.footer";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PARTNER_DETERMINATION, ValueType.BOOLEAN, "A new quotation or order takes ship-to, bill-to, payer and sales employee from the customer's partner-function record (Admin Console, Module configuration) when they are left blank. Off (default): they stay as typed", false),
                new ConfigKeySpec(BILL_TO_PAYER, ValueType.BOOLEAN, "A billing document books the receivable on the order's payer instead of the sold-to customer. Off (default): the receivable is the sold-to customer's and postings are unchanged", false),
                new ConfigKeySpec(AMEND_ENABLED, ValueType.BOOLEAN, "A confirmed sales order can be changed through a sales order change document (quantity, price, rejecting the open quantity of a line), with a version and a change log. Off (default): confirmed orders cannot be amended", false),
                new ConfigKeySpec(REAPPROVAL_BP, ValueType.NUMBER, "A sales order change that moves the order value by more than this many basis points of the old value goes through the approval chain before it is applied; 0 = any change in value", 0L),
                new ConfigKeySpec(APPROVAL_ENABLED, ValueType.BOOLEAN, "Quotations are approved before they are sent and orders before they are confirmed when a trigger below applies (the approval chain of the document type decides who approves; with no chain the action runs at once). Off (default): no approval", false),
                new ConfigKeySpec(APPROVAL_ORDER_VALUE, ValueType.NUMBER, "An order of at least this value (minor units) needs approval to be confirmed; 0 = no value trigger", 0L),
                new ConfigKeySpec(APPROVAL_QUOTE_VALUE, ValueType.NUMBER, "A quotation of at least this value (minor units) needs approval to be sent; 0 = no value trigger", 0L),
                new ConfigKeySpec(APPROVAL_DISCOUNT_BP, ValueType.NUMBER, "A line priced more than this many basis points below its list price needs approval; 0 = no discount trigger", 0L),
                new ConfigKeySpec(OUTPUT_ENABLED, ValueType.BOOLEAN, "Output determination: a quotation, order confirmation, delivery note, invoice or credit memo can be printed or e-mailed only if an output rule allows that medium. Off (default): the output screens are closed", false),
                new ConfigKeySpec(OUTPUT_NAME, ValueType.STRING, "Output: your company name as printed at the top of sales documents (blank = nothing printed)", ""),
                new ConfigKeySpec(OUTPUT_ADDRESS, ValueType.STRING, "Output: your address as printed under the name", ""),
                new ConfigKeySpec(OUTPUT_FOOTER, ValueType.STRING, "Output: footer text of every page (for example registered office and registration numbers as you must print them)", ""));
    }
}
