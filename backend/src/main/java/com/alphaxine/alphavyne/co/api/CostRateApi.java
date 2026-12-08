package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Cost and bill rate per hour of an employee grade (WP-04, CR-04), from the configured reference data COST_RATE. Nothing ships with the product: every rate is a row the customer
 * enters. Rates are effective-dated and resolved at the date the work was done, so a rate change never rewrites history. Amounts are integer minor units of the rate's currency.
 * A lookup that finds no row returns empty (the caller reports unrated hours, it never costs them at zero); two rows covering the same grade, date and company are refused as ambiguous.
 */
public interface CostRateApi {
    /** The basis of the contribution margin: {@code HOURS} (approved hours times the grade cost rate; the pilot default) or {@code GOODS} (the previous formula, nothing added). */
    String MARGIN_BASIS = "co.margin.basis";
    String HOURS = "HOURS", GOODS = "GOODS";

    /** @param billPerHourMinor null when the row carries no bill rate. */
    record Rate(String code, String grade, long costPerHourMinor, Long billPerHourMinor, String currency, LocalDate validFrom, LocalDate validTo) {}

    /** @param companyCode rows with a blank company code apply to every company; a row with a company code applies only to that company (a null company matches only the blank ones). */
    Optional<Rate> rate(String companyCode, String grade, LocalDate on);

    /** True when the margin basis is HOURS. A blank value is the declared default (HOURS); anything other than HOURS or GOODS is refused so a typo cannot silently switch the formula. */
    static boolean hoursBasis(ConfigApi config) {
        String v = config.string(MARGIN_BASIS, null);
        if (v == null || v.isBlank() || HOURS.equalsIgnoreCase(v.trim())) return true;
        if (GOODS.equalsIgnoreCase(v.trim())) return false;
        throw new PlatformException.Invalid("Configuration " + MARGIN_BASIS + " must be HOURS or GOODS, not '" + v + "'.");
    }

    /** Hours in thousandths times a rate per hour in minor units, rounded half up to a whole minor unit (non-negative inputs). */
    static long value(long hoursMilli, long perHourMinor) {
        return Math.floorDiv(Math.addExact(Math.multiplyExact(hoursMilli, perHourMinor), 500L), 1000L);
    }
}
