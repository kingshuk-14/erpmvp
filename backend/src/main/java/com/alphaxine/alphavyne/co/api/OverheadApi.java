package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Overhead costing rules (CO-021) as other modules need them (PS-024 surcharges on project cost). Implemented by Controlling. The rules are configuration the customer enters (reference kind CO_OVERHEAD_RULE);
 * none ships. Every call joins the caller's transaction.
 */
public interface OverheadApi {
    /** One surcharge rule. {@code baseElements} empty means every element that is not itself an overhead element. */
    record Rule(String code, long sequence, Set<String> baseElements, long rateBp, String debitElement, String creditElement, String creditCostCentre) {}

    /** True when overhead costing is switched on for the company (config co.overhead.enabled). */
    boolean enabled(String companyCode);

    /** Active rules of an object type valid on a date, in sequence order. */
    List<Rule> rules(String companyCode, String objectType, LocalDate on);

    /** Posts the absorbing credit of an overhead charge (negative amount reverses it) on the rule's credit cost centre. */
    void credit(Rule rule, String companyCode, LocalDate date, long amount, String currency, String source, String text, String actor);

    /** Surcharge on a base in minor units: base times rate in basis points, rounded half up. */
    static long surcharge(long base, long rateBp) {
        return java.math.BigDecimal.valueOf(base).multiply(java.math.BigDecimal.valueOf(rateBp)).divide(java.math.BigDecimal.valueOf(10_000), 0, java.math.RoundingMode.HALF_UP).longValue();
    }
}
