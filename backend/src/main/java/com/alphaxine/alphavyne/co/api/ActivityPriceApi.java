package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;

/**
 * Activity prices of service cost centres (CO-015) and the record of what was consumed (CO-019). A price is per hour in minor units of the company currency. The lookup fails closed: no activity type, an
 * ambiguous one, an expired one or a plan-based one without an approved plan or planned quantity raises an error naming the reason; it never returns zero.
 */
public interface ActivityPriceApi {
    record Price(String activityType, String costCentre, long perHourMinor, String currency, String method, String version) {}

    /** What a receiver consumed of an activity: quantity in thousandths of an hour and the value at the price. {@code source} names the document that caused it (unique per reversal). */
    record Consumption(String companyCode, String costCentre, String activityType, LocalDate date, long qtyMilli, long amount, String currency, String source, String receiver) {}

    Price price(String companyCode, String costCentre, String activityType, LocalDate on);

    void recordConsumption(Consumption c, String actor);

    /** Marks the consumption records of a source reversed. */
    void reverseConsumption(String source, String actor);
}
