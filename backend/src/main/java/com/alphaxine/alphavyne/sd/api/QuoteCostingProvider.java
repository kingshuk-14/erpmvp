package com.alphaxine.alphavyne.sd.api;

import java.util.List;

/**
 * Quote and bid costing provider (SD-010). It receives the request and the facts taken from posted deliveries (price, cost of goods and quantity of past sales of the material)
 * and returns a suggested price with its reasoning. The shipped provider is a deterministic statistical baseline; a model-backed provider (through the platform AI gateway)
 * would be another implementation selected by config {@code sd.costing.provider} (approval A-10 governs what data may leave the network). Suggestions are advice: they never
 * create or change a document.
 */
public interface QuoteCostingProvider {
    /** One past sale line: quantity in milli-units, unit price and cost of goods in minor units. */
    record Sale(String customer, String order, long qtyMilli, long unitPrice, long unitCost) {}

    /**
     * @param grade a labour line priced per hour of an employee grade (blank = a goods line); @param gradeUnitCost the cost rate per hour of that grade today in minor units (0 for a goods line). With a grade, the
     *              history carries the grade cost rate of the day of each past sale as its unit cost and the provider takes the cost input from {@code gradeUnitCost} instead of the cost of goods (WP-04).
     */
    record Request(String material, String customer, long qtyMilli, String currency, long minMarginBp, String grade, long gradeUnitCost) {
        public Request(String material, String customer, long qtyMilli, String currency, long minMarginBp) { this(material, customer, qtyMilli, currency, minMarginBp, null, 0L); }
    }

    record Suggestion(String provider, String status, long suggestedUnitPrice, long lowUnitPrice, long highUnitPrice, long unitCost, long expectedMarginBp, String basis, String confidence, int samples, List<String> notes) {}

    String id();

    Suggestion suggest(Request request, List<Sale> history);
}
