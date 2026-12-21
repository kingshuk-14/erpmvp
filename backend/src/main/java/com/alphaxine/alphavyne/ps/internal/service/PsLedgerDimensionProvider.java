package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Project System's side of the ledger dimensions (A-1300): checks a project and a WBS element. A WBS element code is only unique inside its project, so the ledger stores it
 * qualified as {@code <project number>/<WBS code>} (for example PJ-0000012/1.2); the project is derived from it. Read-only.
 */
@Component
public class PsLedgerDimensionProvider implements LedgerDimensionProvider {
    public static final char SEP = '/';
    private final RecordStores stores;

    public PsLedgerDimensionProvider(RecordStores stores) { this.stores = stores; }

    @Override public Set<Kind> kinds() { return Set.of(Kind.PROJECT, Kind.WBS); }

    /** The qualified code of a WBS element, as the ledger stores it. */
    public static String qualified(String project, String wbs) { return com.alphaxine.alphavyne.fi.api.LineDimensions.qualifiedWbs(project, wbs); }

    @Override
    public Check check(String companyCode, Kind kind, String code, LocalDate date) {
        if (code == null || code.isBlank()) return Check.missing("The " + kind.label().toLowerCase() + " is empty.");
        String project = kind == Kind.PROJECT ? code.trim() : code.indexOf(SEP) > 0 ? code.substring(0, code.indexOf(SEP)).trim() : null;
        if (project == null) return Check.missing("WBS element " + code + " must be written <project>/<WBS element>, for example PJ-0000012/1.2.");
        Optional<Doc> p = stores.of("ps").find(PsDocTypes.PROJECT, project);
        if (p.isEmpty()) return Check.missing("Project " + project + " does not exist.");
        if (p.get().companyCode() != null && companyCode != null && !companyCode.equals(p.get().companyCode()))
            return Check.missing("Project " + project + " belongs to company " + p.get().companyCode() + ", not " + companyCode + ".");
        if ("CANCELLED".equals(p.get().status())) return Check.inactive("Project " + project + " is cancelled.");
        if (kind == Kind.WBS) {
            String wbs = code.substring(code.indexOf(SEP) + 1).trim();
            boolean there = Data.lines(p.get().data()).stream().anyMatch(l -> wbs.equals(Data.str(l, "wbs")));
            if (!there) return Check.missing("WBS element " + wbs + " is not in project " + project + ".");
        }
        return Check.OK;
    }

    @Override
    public Optional<String> derive(String companyCode, Kind from, String fromCode, Kind to, LocalDate date) {
        if (from == Kind.WBS && to == Kind.PROJECT && fromCode != null && fromCode.indexOf(SEP) > 0) return Optional.of(fromCode.substring(0, fromCode.indexOf(SEP)).trim());
        return Optional.empty();
    }
}
