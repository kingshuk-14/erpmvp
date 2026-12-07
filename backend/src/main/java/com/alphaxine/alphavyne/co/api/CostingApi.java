package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.Optional;

/**
 * What Production and other operational modules need from Controlling: cost-centre activity rates, the released standard cost of a product, recording of
 * cost-centre actuals and the settlement record of a production order. Amounts are integer minor units of the company currency; every call joins the caller's transaction.
 */
public interface CostingApi {
    /** A cost-centre actual (management accounting). A negative amount is a credit, for example activity absorbed by a production order. */
    record Actual(String costCentre, String companyCode, LocalDate date, String costElement, long amount, String currency, String source, String description) {}

    record StandardCost(String estimate, long materialUnit, long activityUnit, long totalUnit) {}

    /** What was issued of one component to the order: quantity in milli-units and value in minor units. */
    record ComponentActual(String material, long qtyMilli, long value) {}

    /** What was confirmed on the operations of one cost centre: minutes in milli-minutes and value in minor units. */
    record OperationActual(String costCentre, long minutesMilli, long value) {}

    /**
     * @param actualMaterial actual consumed material value; @param actualActivity actual activity value; both for the quantity produced.
     * @param components     per-component actuals (optional, enables price and quantity variances); @param operations per-cost-centre actuals (optional, enables rate, efficiency and lot-size variances).
     */
    record Settlement(String order, String companyCode, String material, String plant, long qtyMilli, long actualMaterial, long actualActivity, LocalDate date, String currency, java.util.List<ComponentActual> components, java.util.List<OperationActual> operations) {
        public Settlement(String order, String companyCode, String material, String plant, long qtyMilli, long actualMaterial, long actualActivity, LocalDate date, String currency) {
            this(order, companyCode, material, plant, qtyMilli, actualMaterial, actualActivity, date, currency, java.util.List.of(), java.util.List.of());
        }
    }

    record SettlementResult(String document, long standardMaterial, long standardActivity, long materialVariance, long activityVariance, boolean hadStandard) {}

    /** Activity price per hour of the cost centre in minor units, or 0 when none is configured. */
    long activityRatePerHour(String costCentre);

    Optional<StandardCost> standardCost(String material, String plant, LocalDate on);

    void record(Actual actual, String actor);

    SettlementResult settleOrder(Settlement settlement, String actor);

    /** Net amount of the posted cost-centre actuals that carry this source document number (a booking and its reversal net to zero), for reconciliation by the module that booked them. */
    default long actualBySource(String source) { return 0; }
}
