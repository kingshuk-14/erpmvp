package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Controlling's side of the ledger dimensions (A-1300): checks cost centres, profit centres and segments against their masters and derives profit centre and segment from the Controlling rules
 * (profit-centre assignment rules and cost-centre assignment, profit-centre master). Finance reaches this only through {@link LedgerDimensionProvider}; it is consulted only while
 * fi.ledger.dimensions.enabled is on. Read-only.
 */
@Component
public class CoLedgerDimensionProvider implements LedgerDimensionProvider {
    private final CoControlService control;
    private final OrgDirectory org;
    private final ConfigApi config;

    public CoLedgerDimensionProvider(CoControlService control, OrgDirectory org, ConfigApi config) { this.control = control; this.org = org; this.config = config; }

    @Override public Set<Kind> kinds() { return Set.of(Kind.COST_CENTRE, Kind.PROFIT_CENTRE, Kind.SEGMENT); }

    @Override
    public Check check(String companyCode, Kind kind, String code, LocalDate date) {
        if (code == null || code.isBlank()) return Check.missing("The " + kind.label().toLowerCase() + " is empty.");
        String c = code.trim().toUpperCase();
        return switch (kind) {
            case COST_CENTRE -> {
                if (!org.costCentreExists(c)) yield Check.missing("Cost centre " + code + " does not exist or is inactive in the organisation structure.");
                Optional<Doc> m = control.ref(CoDocTypes.CC_ASSIGNMENT, c);
                if (m.isEmpty()) yield Check.OK;   // the organisation unit is the master; the Controlling master record only adds validity and locks
                if (!CoControlService.valid(m.get().data(), date)) yield Check.inactive("Cost centre " + code + " is not valid on " + date + " (its master record is valid " + Data.str(m.get().data(), "validFrom") + " to " + (Data.str(m.get().data(), "validTo") == null ? "open" : Data.str(m.get().data(), "validTo")) + ").");
                if ("YES".equals(Data.str(m.get().data(), "lockActual"))) yield Check.locked("Cost centre " + code + " is locked for primary actual postings.");
                yield Check.OK;
            }
            case PROFIT_CENTRE -> {
                Optional<Doc> m = control.ref(CoA1.PC_ATTR, c);
                if (m.isPresent()) yield CoControlService.valid(m.get().data(), date) ? Check.OK : Check.inactive("Profit centre " + code + " is not valid on " + date + ".");
                yield org.profitCentreExists(c) ? Check.OK : Check.missing("Profit centre " + code + " does not exist or is inactive (profit centre master and organisation structure).");
            }
            case SEGMENT -> control.ref(CoA1.PC_SEGMENT, c).isPresent() ? Check.OK : Check.missing("Segment " + code + " is not defined (or is inactive) in the segment master.");
            default -> Check.missing("Controlling does not serve " + kind.label().toLowerCase() + "s.");
        };
    }

    @Override
    public Optional<String> derive(String companyCode, Kind from, String fromCode, Kind to, LocalDate date) {
        if (fromCode == null || date == null) return Optional.empty();
        String id = fromCode.trim().toUpperCase();
        if (to == Kind.PROFIT_CENTRE && from == Kind.COST_CENTRE) {
            String pc = control.rule("COST_CENTRE", id, date);
            if (pc == null) pc = control.ref(CoDocTypes.CC_ASSIGNMENT, id).map(d -> Data.str(d.data(), "profitCentre")).orElse(null);
            return Optional.ofNullable(pc);
        }
        if (to == Kind.PROFIT_CENTRE && from == Kind.PROJECT) return Optional.ofNullable(control.rule("PROJECT", fromCode.trim(), date));
        if (to == Kind.SEGMENT && from == Kind.PROFIT_CENTRE) return control.ref(CoA1.PC_ATTR, id).map(d -> Data.str(d.data(), "segment"));
        return Optional.empty();
    }

    @Override
    public boolean periodLocked(String companyCode, LocalDate date) {
        return config.bool(CoA1.CFG_PERIOD_LOCK, "*") && date != null && control.isLocked(companyCode, YearMonth.from(date), "ACTUAL");
    }
}
