package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

/**
 * Port through which Finance checks and derives ledger dimensions without depending on the modules that own the masters (fi cannot depend on co or ps). Controlling implements it for cost centre,
 * profit centre and segment, Project System for project and WBS element. Finance FAILS CLOSED: a dimension value of a kind that no provider serves is refused, never accepted unchecked.
 */
public interface LedgerDimensionProvider {
    /** The kinds this provider can check. */
    Set<Kind> kinds();

    /** What a provider says about one master value on one date. */
    record Check(boolean exists, boolean active, boolean locked, String message) {
        public static final Check OK = new Check(true, true, false, null);

        public static Check missing(String message) { return new Check(false, false, false, message); }

        public static Check inactive(String message) { return new Check(true, false, false, message); }

        public static Check locked(String message) { return new Check(true, true, true, message); }

        public boolean usable() { return exists && active && !locked; }
    }

    /** Checks one value of a kind this provider serves. */
    Check check(String companyCode, Kind kind, String code, LocalDate date);

    /** Derives the value of kind {@code to} from a known value of kind {@code from} (cost centre to profit centre, profit centre to segment, WBS to project, project to profit centre). Empty = no rule. */
    default Optional<String> derive(String companyCode, Kind from, String fromCode, Kind to, LocalDate date) { return Optional.empty(); }

    /** True when the period of {@code date} is locked for Controlling-relevant postings of the company (Controlling period lock, CO-005). */
    default boolean periodLocked(String companyCode, LocalDate date) { return false; }
}
