package com.alphaxine.alphavyne.qm.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The register of test and measurement instruments that quality needs from Plant Maintenance (QM-006, PM-005): the instrument IS a piece of equipment of the PM asset register,
 * flagged as requiring calibration. Defined here and implemented in pm so that the module graph stays acyclic. Joins the caller's transaction.
 */
public interface InstrumentRegister {
    /** @param state NOT_REQUIRED, NOT_CALIBRATED, VALID, DUE_SOON, OVERDUE or LOCKED_OUT (last calibration failed); @param lastResult IN_TOLERANCE, ADJUSTED or FAILED, null before the first calibration. */
    record Instrument(String equipment, String name, String plant, String category, boolean active, boolean calibrationRequired, long intervalDays, LocalDate lastCalibratedOn, LocalDate nextDue,
                      String lastResult, String state, String lastRecord) {}

    Optional<Instrument> find(String equipment);

    /** Every equipment flagged as requiring calibration, with its current state. */
    List<Instrument> instruments();

    /** Writes the outcome of a calibration back to the asset register; {@code nextDue} may be null (then the equipment's interval applies). */
    void calibrated(String equipment, LocalDate on, LocalDate nextDue, String result, String record, String actor);
}
