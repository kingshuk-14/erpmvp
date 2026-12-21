package com.alphaxine.alphavyne.mm.internal.config;

import static com.alphaxine.alphavyne.mm.api.MmB2.*;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of Purchasing. All default OFF. */
@Component
public class MmB2Config implements ConfigKeyProvider {
    private static ConfigKeySpec b(String k, String d) { return new ConfigKeySpec(k, ValueType.BOOLEAN, d + " Off by default.", false); }

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                b(CFG_PURCH_GROUP_REQUIRED, "A purchase requisition or order must name a purchasing group (MM-021)."),
                b(CFG_VENDOR_DATA, "A purchasing block on the vendor's purchasing data refuses new orders; an order below the vendor's minimum order value is refused (MM-018, MM-015)."),
                b(CFG_SOURCE_LIST, "The source list (blocked, fixed, allowed vendors per material and plant) is enforced on purchase orders (MM-017)."),
                b(CFG_RELEASE_RULES, "Release rules by plant, purchasing group, material group, line kind and value name who may release a purchase order or approve a requisition (MM-027, MM-032)."),
                b(CFG_AUTH_LIMITS, "The person who releases a purchase order or approves a requisition needs an authorisation limit that covers its value (MM-094). No limit row = refused."),
                b(CFG_MIN_QTY, "The minimum order quantity of the purchasing price condition is enforced on order lines (MM-016)."),
                b(CFG_TOLERANCE_KEYS, "Invoice tolerance keys with a soft (warning) and a hard (block) limit per tolerance group replace the three flat tolerances (MM-073)."),
                b(CFG_DELIVERY_COMPLETE, "Under-delivery tolerance and the delivery-completed indicator close an order line (MM-044)."),
                b(CFG_INVOICING_PLAN, "Invoicing plan: an invoice for a plan-controlled line may not exceed what the plan has released by the invoice date (MM-081)."),
                b(CFG_PRICE_ADJ, "Discount, surcharge and freight on the purchasing price condition are applied to the expected price (MM-040)."),
                b(CFG_TEXTS, "Standard terms texts per vendor and text type default into new purchase orders (MM-035)."),
                b(CFG_SES, "Service entry sheets: a service line is received only through an accepted entry sheet (MM-024)."),
                new ConfigKeySpec(CFG_OVERDUE_DAYS, ValueType.NUMBER, "Days after the delivery date before a line counts as overdue in the expediting list and job (MM-098, MM-100).", 0L));
    }
}
