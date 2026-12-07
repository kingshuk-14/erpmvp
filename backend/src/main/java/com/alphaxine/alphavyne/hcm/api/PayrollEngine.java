package com.alphaxine.alphavyne.hcm.api;

import java.time.LocalDate;
import java.util.List;

/**
 * STRUCTURE ONLY (HCM-024/025). The interface a signed-off payroll calculation would implement. AlphaVyne ships NO implementation and no statutory content: salary
 * components, deductions, contributions and taxes of any country need the sign-off recorded as approval A-20. Without a bean of this type every payroll run refuses to calculate.
 */
public interface PayrollEngine {
    /** False for the placeholder that ships (so that "no engine installed" is a fact the code can ask for). */
    default boolean available() { return true; }

    /** Calculates one run from the pay group's active rule set (the engine reads rule sets by itself; the tables are empty shells until signed off). */
    List<ResultLine> calculate(Request request);

    /** @param runType REGULAR, OFF_CYCLE or RETROACTIVE; {@code retroFrom} is set for RETROACTIVE. */
    record Request(String payRun, String payGroup, String country, String currency, String runType, LocalDate periodStart, LocalDate periodEnd, LocalDate retroFrom) {}

    /** One result amount. {@code component} is an amount component of the PAYROLL_POSTING event as configured in Finance (the shipped simplified event has one, GROSS: salary expense against salary payable); amounts are positive minor units. */
    record ResultLine(String employee, String costCentre, String component, long amount) {}
}
