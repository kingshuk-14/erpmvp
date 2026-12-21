package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsA1Types;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsA1Config;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Authorisation by project (PS-053), the equivalent of SAP's project-level authorisation objects. With {@code ps.access.by_project} on, a person sees a project, and every document that names it,
 * only if they manage it (project manager or responsible person equals the sign-in name), created it, or are an active project team member; a member limited to a WBS element sees cost bookings of that
 * branch only; a VIEWER member can read but not book. People with {@code ps.project.access_all} see everything. Fail closed: a document that names an unknown project is hidden. Off (default): no row-level check.
 */
@Component
public class ProjectAccess {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public ProjectAccess(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    public boolean enabled() { return config.bool(PsA1Config.ACCESS_BY_PROJECT, null); }

    private static boolean same(String a, String b) { return a != null && b != null && a.trim().toLowerCase(Locale.ROOT).equals(b.trim().toLowerCase(Locale.ROOT)); }

    /** The project number a PS document belongs to, or null when the kind is not project bound. */
    static String projectOf(Doc d) {
        return switch (d.kind()) {
            case PsDocTypes.PROJECT -> d.number();
            case PsDocTypes.COST, PsDocTypes.PROGRESS, PsDocTypes.BILLPLAN, PsDocTypes.CHANGE, PsDocTypes.GATEREVIEW, PsDocTypes.NETWORK, PsA1Types.MEMBER, PsA1Types.PLAN, PsA1Types.BUDGET, PsA1Types.RECON -> Data.str(d.data(), "project");
            default -> null;
        };
    }

    private boolean isManager(Doc prj, Principal by) {
        return same(Data.str(prj.data(), "manager"), by.username()) || same(Data.str(prj.data(), "responsible"), by.username()) || same(prj.createdBy(), by.username());
    }

    /** Active memberships of the person in the project (today within from/to). */
    List<Doc> memberships(String project, Principal by) {
        LocalDate today = LocalDate.now(clock);
        return store().list(RecordStore.Query.of(PsA1Types.MEMBER).data("project", project).status("ACTIVE").limit(5000)).stream()
                .filter(m -> same(Data.str(m.data(), "user"), by.username()))
                .filter(m -> Data.str(m.data(), "fromDate") == null || !LocalDate.parse(Data.str(m.data(), "fromDate")).isAfter(today))
                .filter(m -> Data.str(m.data(), "toDate") == null || !LocalDate.parse(Data.str(m.data(), "toDate")).isBefore(today)).toList();
    }

    private static boolean within(Map<String, Map<String, Object>> byCode, String wbs, String root) {
        int guard = 0;
        for (String c = wbs; c != null && guard++ < 100; c = Data.str(byCode.get(c), "parent")) if (c.equals(root)) return true;
        return false;
    }

    /** True if the person may see the document. */
    public boolean visible(Doc d, Principal by) {
        if (!enabled() || by == null || by.has(PsA1Types.P_ACCESS_ALL)) return true;
        String project = projectOf(d);
        if (project == null) return true;
        if (PsA1Types.MEMBER.equals(d.kind()) && same(Data.str(d.data(), "user"), by.username())) return true;   // everyone may see their own membership
        Doc prj = PsDocTypes.PROJECT.equals(d.kind()) ? d : store().find(PsDocTypes.PROJECT, project).orElse(null);
        if (prj == null) return false;
        if (isManager(prj, by)) return true;
        List<Doc> ms = memberships(project, by);
        if (ms.isEmpty()) return false;
        if (PsA1Types.MEMBER.equals(d.kind())) return ms.stream().anyMatch(m -> "MANAGER".equals(Data.str(m.data(), "role")));   // the team list is for managers
        if (PsDocTypes.COST.equals(d.kind())) {
            if (ms.stream().anyMatch(m -> Data.str(m.data(), "wbs") == null)) return true;
            Map<String, Map<String, Object>> byCode = new java.util.HashMap<>();
            for (Map<String, Object> l : Data.lines(prj.data())) byCode.put(Data.str(l, "wbs"), l);
            String w = Data.str(d.data(), "wbs");
            return ms.stream().anyMatch(m -> within(byCode, w, Data.str(m.data(), "wbs")));
        }
        return true;
    }

    /** A VIEWER member may not change a project; fail closed for anyone with no right at all. Only checked when access control is on. */
    public void requireWrite(Doc prj, Principal by) {
        if (!enabled() || by == null || by.has(PsA1Types.P_ACCESS_ALL) || isManager(prj, by)) return;
        List<Doc> ms = memberships(prj.number(), by);
        if (ms.isEmpty() || ms.stream().allMatch(m -> "VIEWER".equals(Data.str(m.data(), "role")))) throw new PlatformException.Forbidden("You are not a working member of project " + prj.number() + " (project-level access control is on).");
    }
}
