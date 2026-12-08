package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class MmConfigKeys implements ConfigKeyProvider {
    public static final String PRICE_TOL = "mm.invoice.price_tolerance_bp", VALUE_TOL = "mm.invoice.value_tolerance_minor", QTY_TOL = "mm.invoice.qty_tolerance_bp",
            OVER_DELIVERY = "mm.gr.overdelivery_tolerance_bp", PRICE_CONTROL = "mm.valuation.default_price_control", NEGATIVE = "mm.stock.allow_negative",
            ALLOW_EXPIRED = "mm.batch.allow_expired_issue", SKIP_RESV_CHECK = "mm.reservation.skip_availability_check", PROTECT_RESERVED = "mm.reservation.allow_issue_of_reserved",
            AGE_1 = "mm.ageing.bucket1_days", AGE_2 = "mm.ageing.bucket2_days", AGE_3 = "mm.ageing.bucket3_days", OBSOLETE_DAYS = "mm.obsolete.no_movement_days", EXPIRY_WARN = "mm.batch.expiry_warning_days",
            INSPECT_AT_GR = "mm.gr.inspect_when_plan", QUALITY_SLOC = "mm.stock.quality_sloc", BLOCKED_SLOC = "mm.stock.blocked_sloc", TRANSIT_SLOC = "mm.stock.transit_sloc", SERVICE_ACCRUAL = "mm.service_accrual_enabled";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PRICE_TOL, ValueType.NUMBER, "Invoice verification: price difference tolerated per line, in basis points of the order value of the invoiced quantity (0 = none)", 0L),
                new ConfigKeySpec(VALUE_TOL, ValueType.NUMBER, "Invoice verification: absolute price difference tolerated per line, in minor units of the currency (0 = none)", 0L),
                new ConfigKeySpec(QTY_TOL, ValueType.NUMBER, "Invoice verification: quantity tolerated above the received-and-not-yet-invoiced quantity, in basis points", 0L),
                new ConfigKeySpec(OVER_DELIVERY, ValueType.NUMBER, "Goods receipt: over-delivery tolerated above the ordered quantity, in basis points", 0L),
                new ConfigKeySpec(PRICE_CONTROL, ValueType.STRING, "Valuation: price control for materials whose valuation setup names none (MOVING_AVERAGE or STANDARD)", "MOVING_AVERAGE"),
                new ConfigKeySpec(NEGATIVE, ValueType.BOOLEAN, "Stock: allow goods issues that take stock below zero (not recommended)", false),
                new ConfigKeySpec(ALLOW_EXPIRED, ValueType.BOOLEAN, "Batches: allow issuing a batch after its expiry date (by default expired batches are skipped by automatic selection and refused when named)", false),
                new ConfigKeySpec(SKIP_RESV_CHECK, ValueType.BOOLEAN, "Reservations: do not check that the plant stock covers a new reservation (reservations then only earmark, as for planned future receipts)", false),
                new ConfigKeySpec(PROTECT_RESERVED, ValueType.BOOLEAN, "Reservations: allow goods issues that take stock another reservation has earmarked (by default they are refused)", false),
                new ConfigKeySpec(AGE_1, ValueType.NUMBER, "Ageing report: first bucket ends after this many days since the last movement (0 = 90)", 90L),
                new ConfigKeySpec(AGE_2, ValueType.NUMBER, "Ageing report: second bucket ends after this many days (0 = 180)", 180L),
                new ConfigKeySpec(AGE_3, ValueType.NUMBER, "Ageing report: third bucket ends after this many days (0 = 365)", 365L),
                new ConfigKeySpec(OBSOLETE_DAYS, ValueType.NUMBER, "Obsolescence report: stock without any movement for this many days is listed as obsolescence-prone (0 = 365)", 365L),
                new ConfigKeySpec(EXPIRY_WARN, ValueType.NUMBER, "Batch expiry report: batches expiring within this many days are flagged (0 = 30)", 30L),
                new ConfigKeySpec(INSPECT_AT_GR, ValueType.BOOLEAN, "Goods receipt: a received material with an active goods-receipt inspection plan goes to quality stock and an inspection lot opens; the usage decision releases or blocks the stock", false),
                new ConfigKeySpec(QUALITY_SLOC, ValueType.STRING, "Stock: storage-location code that holds stock in quality inspection (not available to promise, cannot be issued)", "QI"),
                new ConfigKeySpec(BLOCKED_SLOC, ValueType.STRING, "Stock: storage-location code that holds blocked stock after a rejected inspection (not available to promise, cannot be issued)", "BL"),
                new ConfigKeySpec(TRANSIT_SLOC, ValueType.STRING, "Stock: storage-location code that holds goods shipped on a stock transfer order and not yet received (in transit; not available to promise, cannot be issued)", "TR"),
                new ConfigKeySpec(SERVICE_ACCRUAL, ValueType.BOOLEAN, "Service purchase orders: a purchase order line of kind SERVICE carries a cost object; its receipt posts the expense against GR/IR and books the actual to that cost object (off: service lines are refused and nothing is booked to cost objects from purchase orders)", false));
    }
}
