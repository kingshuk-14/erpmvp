package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdW1;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W1 switches of Sales. All off (or 0 / blank = none) by default: documents, prices, credit checks and reports are those of wave B2 until a company turns them on. */
@Component
public class SdW1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdW1.CFG_SALES_AREA, ValueType.BOOLEAN, "Sales areas (SD-010): a quotation or order may name a sales area; it must exist, and be one the customer's sales data allows. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_SALES_AREA_REQUIRED, ValueType.BOOLEAN, "Sales areas: every quotation and order must name a sales area. Needs sd.salesarea.enabled. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_DOC_TYPES, ValueType.BOOLEAN, "Sales document types (SD-017): defaults and rules (validity, customer PO, requested date, payment terms) from the type named on the document. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_DOC_TYPE_DEFAULT, ValueType.STRING, "Sales document types: the type used when a document names none (blank = none). NOT set by the product.", ""),
                new ConfigKeySpec(SdW1.CFG_DOC_TYPE_REQUIRED, ValueType.BOOLEAN, "Sales document types: every document must name a type (or fall back to the default). Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_CUSTOMER_DEFAULTS, ValueType.BOOLEAN, "Customer sales data (SD-001, SD-003): payment terms, incoterm and standard terms text of the customer are copied to a new document when it names none. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_TEXTS, ValueType.BOOLEAN, "Document texts (SD-021): header text and terms text are kept and printed on the quotation and order PDFs; a standard text code in the terms is replaced by its body at save. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_INCOMPLETION, ValueType.BOOLEAN, "Incompletion control (SD-022): the incompletion rules are applied on save and when a quotation is sent or an order confirmed. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_AUTH, ValueType.BOOLEAN, "Authorisation by sales area and document type (SD-081): create, confirm and cancel need a matching sales authorisation (or sd.auth.all). Fail closed. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_SOD, ValueType.BOOLEAN, "Separation of duties (SD-081): the user who created an order cannot confirm it. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_SOD_MIN, ValueType.NUMBER, "Separation of duties: only for orders of at least this value in minor units (0 = every order). NOT set by the product.", 0L),
                new ConfigKeySpec(SdW1.CFG_CUSTMAT, ValueType.BOOLEAN, "Customer-material information (SD-007): the customer's part number or service code is filled on the lines. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_MIN_QTY, ValueType.BOOLEAN, "Smallest order quantity (SD-007, SD-008): lines below the material's or the customer's smallest quantity are refused. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_HIERARCHY, ValueType.BOOLEAN, "Customer hierarchy (SD-006): the credit check counts the receivables and open orders of the whole hierarchy against the credit profile of its top customer. Needs sd.credit.enforce. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_LINE_BLOCKS, ValueType.BOOLEAN, "Item-level rejection and blocks (SD-020): an order line can carry a rejection reason or a billing or delivery block of its own. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_PRICE_LISTS, ValueType.BOOLEAN, "Price lists (SD-035): conditions naming a price list apply to the customers whose sales data names it. Off by default; conditions that name a price list never apply while this is off.", false),
                new ConfigKeySpec(SdW1.CFG_MAT_GROUPS, ValueType.BOOLEAN, "Material pricing groups (SD-035): conditions naming a material pricing group apply to the materials whose sales data names it. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_PRICE_UNITS, ValueType.BOOLEAN, "Price per N units (SD-039): a PRICE condition may carry a price unit; the unit price is the price divided by it, rounded to the minor unit. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_GRADUATED, ValueType.BOOLEAN, "Graduated scales (SD-034): each quantity interval is priced at its own price; the unit price is the exact value divided by the quantity, rounded to the minor unit. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_EXCLUSION, ValueType.BOOLEAN, "Condition exclusion (SD-037): a condition's 'excludes' list stops the named condition types from applying after it. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_HEADER_DISCOUNT, ValueType.BOOLEAN, "Header discount (SD-037): a discount in basis points on the document header applies to every line after its conditions. Needs sd.order.manual_condition. Off by default.", false),
                new ConfigKeySpec(SdW1.CFG_EXPIRY_JOB, ValueType.STRING, "Quotation expiry job (SD-082): the company code whose sent quotations are cancelled after their validity plus grace days. Blank = the job does nothing. NOT set by the product.", ""),
                new ConfigKeySpec(SdW1.CFG_EXPIRY_GRACE, ValueType.NUMBER, "Quotation expiry: days of grace after 'valid until'. NOT set by the product.", 0L),
                new ConfigKeySpec(SdW1.CFG_BILLING_JOB, ValueType.STRING, "Billing due job (SD-082): the company code whose due deliveries are billed by the nightly job (needs sd.billing.run_post for posting; otherwise a preview is logged). Blank = off. NOT set by the product.", ""),
                new ConfigKeySpec(SdW1.CFG_CREDIT_JOB, ValueType.STRING, "Credit review job (SD-082): the company code whose customers with a credit review due are logged to the audit trail each night. Blank = off. NOT set by the product.", ""));
    }
}
