package com.alphaxine.alphavyne.co.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Port through which Controlling reads the result of a posted payroll run (CO-069). Controlling cannot import Human Capital; the application wiring provides the adapter ({@code app.HcmPayrollCostSource}). The placeholder
 * that ships finds nothing, so a payroll cost transfer fails closed until payroll exists and its run is posted.
 */
public interface PayrollCostSource {
    /** @param amount positive minor units of the run currency; costCentre may be blank (then the line is refused, never guessed) */
    record Line(String employee, String costCentre, String component, long amount) {}

    record Run(String number, String companyCode, String currency, LocalDate periodEnd, List<Line> lines) {}

    /** The run, only when it is a posted payroll run; empty otherwise. */
    Optional<Run> postedRun(String payRun);

    /** The placeholder: no payroll run is ever found. */
    class None implements PayrollCostSource {
        @Override public Optional<Run> postedRun(String payRun) { return Optional.empty(); }
    }
}
