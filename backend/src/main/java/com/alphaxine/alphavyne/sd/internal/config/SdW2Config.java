package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.sd.api.SdW2;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W2 switches of Sales. All off (or 0 = none) by default. */
@Component
public class SdW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SdW2.CFG_FX_PRICE, ValueType.BOOLEAN, "Foreign-currency pricing (SD-036): a line that no condition in the order currency prices is priced from the company-currency conditions and converted at the document rate (rounded half up to the minor unit). A condition in the order currency always wins. Needs sd.fx.enabled. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_CREDIT_CASE, ValueType.BOOLEAN, "Credit review cases (SD-045): a customer's credit limit changes only through a review case that another person approves; the case keeps the limit before and after. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_CREDIT_CASE_SELF, ValueType.BOOLEAN, "Credit review cases and commission statements: the person who made the document may also decide it. Off by default (separation of duties).", false),
                new ConfigKeySpec(SdW2.CFG_COMMISSION, ValueType.BOOLEAN, "Sales commissions (SD-084): statements are built from posted billing and service invoices of a salesperson and the commission plans. Off by default. Nothing is posted or paid by the system.", false),
                new ConfigKeySpec(SdW2.CFG_COMMISSION_CM, ValueType.BOOLEAN, "Sales commissions: posted credit memos reduce the commission of the salesperson of the invoice they correct. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_REBATE, ValueType.BOOLEAN, "Rebate agreements (SD-028): tiered rebates on a customer's net turnover with accrual and settlement figures. Off by default. Nothing is posted.", false),
                new ConfigKeySpec(SdW2.CFG_REBATE_MEMO, ValueType.BOOLEAN, "Rebate agreements: settling creates a draft credit memo request in Sales for the rebate. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_REALISATION, ValueType.BOOLEAN, "Export realisation tracking (SD-067): export invoices are tracked until the foreign receipts, with their bank certificates, cover them. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_REALISATION_DAYS, ValueType.NUMBER, "Export realisation tracking: days after the invoice date by which the receipt is due (0 = no due date). NOT set by the product: the period is a statutory matter you decide.", 0L),
                new ConfigKeySpec(SdW2.CFG_SCHEDULE, ValueType.BOOLEAN, "Schedule lines (SD-019): a sales order can carry a delivery schedule of several dates and quantities per line. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_SCHEDULE_FULL, ValueType.BOOLEAN, "Schedule lines: the schedule must cover every order line exactly. Off by default (it may cover part of the order).", false),
                new ConfigKeySpec(SdW2.CFG_DELIVERY_RULES, ValueType.BOOLEAN, "Delivery rules (SD-048): over-delivery tolerance and complete-delivery check apply when a delivery is saved and when goods are issued. Off by default.", false),
                new ConfigKeySpec(SdW2.CFG_OVER_TOLERANCE_BP, ValueType.NUMBER, "Delivery rules: how much more than the open order quantity may be delivered, in basis points of the open quantity. 0 = none.", 0),
                new ConfigKeySpec(SdW2.CFG_UNDER_TOLERANCE_BP, ValueType.NUMBER, "Delivery rules: how much less than the open quantity still counts as complete, in basis points. 0 = none.", 0),
                new ConfigKeySpec(SdW2.CFG_COMPLETE_ONLY, ValueType.BOOLEAN, "Delivery rules: a delivery must cover every open order line (complete delivery). Off by default.", false));
    }
}
