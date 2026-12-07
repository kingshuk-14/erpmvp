package com.alphaxine.alphavyne.fi.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Tax calculation from CONFIGURED rules only (reference kinds TAX_CODE and TAX_RULE). There is no built-in rate, place-of-supply rule or product-to-rate mapping: when no
 * active rule covers the tax code on the date, {@link #calculate} refuses with a clear error. Callers must check {@link #enabled} first; when the setting
 * {@code fi.tax.engine_enabled} is off (the default) documents keep the behaviour "tax amount typed by the user" (approvals A-15, A-17).
 */
public interface TaxApi {
    /** One component of a calculation (a rule): amounts are minor units of the document currency. */
    record Component(String rule, String component, String jurisdiction, long rateBp, long taxMinor, String determinationKey) {}

    record Calculation(String taxCode, long baseMinor, long taxMinor, List<Component> components) {}

    /** Whether tax lines are calculated for the company (setting fi.tax.engine_enabled, default false). */
    boolean enabled(String companyCode);

    /**
     * @param direction {@link FiTax#INPUT} (vendor invoice) or {@link FiTax#OUTPUT} (billing); the tax code must be of that direction or BOTH
     * @throws com.alphaxine.alphavyne.platform.common.PlatformException.Invalid if the code is unknown, inactive, of the wrong direction, no rule is valid on the date, or two valid rules overlap
     */
    Calculation calculate(String companyCode, String taxCode, LocalDate date, long baseMinor, String direction);

    /**
     * Calculates the tax of every document line that names a {@code taxCode}: sets the line's {@code taxAmount} (replacing a typed one) and {@code taxComponents}.
     * Lines without a tax code are left exactly as they are. If the engine is off and a line names a tax code, refuses (nothing is silently ignored).
     *
     * @param baseKey the line field that holds the taxable base (net amount, minor units)
     * @return the total tax of the calculated lines (0 if none was calculated)
     */
    long applyToLines(String companyCode, LocalDate date, String direction, List<java.util.Map<String, Object>> lines, String baseKey);
}
