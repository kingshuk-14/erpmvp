package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPermissions;
import com.alphaxine.alphavyne.co.api.DashboardTemplates;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Layouts of the four role dashboards (WP-14, A-323). A role view shows its published layout (reference kind DASH_LAYOUT, code = role, status ACTIVE) or, when none is published,
 * the built-in default of {@link DashboardTemplates}. Publishing and withdrawing need the permission {@code co.dashboard.publish} and are audited; there is no other way to write a
 * layout (the Admin Console update permission of the kind is held by no role), so a user cannot edit a layout. The service checks the permission itself so that it holds
 * for every caller, not only for the web layer.
 */
@Service
public class DashboardLayoutService {
    static final Pattern WIDGET = Pattern.compile("[A-Za-z][A-Za-z0-9]{1,39}");
    static final int MAX_WIDGETS = 40;
    private final RecordStores stores;
    private final AuditLog audit;
    private final Clock clock;

    public DashboardLayoutService(RecordStores stores, AuditLog audit, Clock clock) {
        this.stores = stores;
        this.audit = audit;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("co"); }

    private static String kind() { return "ref." + CoDocTypes.DASH_LAYOUT; }

    /** The four role views with the layout each shows now, and the templates. */
    @Transactional(readOnly = true)
    public Map<String, Object> layouts() {
        Map<String, Doc> published = new LinkedHashMap<>();
        for (Doc d : store().list(RecordStore.Query.of(kind()).status("ACTIVE").limit(100))) published.put(d.number(), d);
        List<Object> roles = new ArrayList<>();
        for (DashboardTemplates.Role r : DashboardTemplates.ROLES) {
            Doc d = published.get(r.code());
            List<String> widgets = d == null ? r.defaultWidgets() : split(Data.str(d.data(), "widgets"));
            roles.add(Data.mapOf("role", r.code(), "title", r.title(), "description", r.description(), "source", d == null ? "DEFAULT" : "PUBLISHED", "widgets", widgets,
                    "template", d == null ? null : Data.str(d.data(), "template"), "publishedBy", d == null ? null : Data.str(d.data(), "publishedBy"), "publishedAt", d == null ? null : Data.str(d.data(), "publishedAt")));
        }
        List<Object> templates = new ArrayList<>();
        for (DashboardTemplates.Template t : DashboardTemplates.TEMPLATES) templates.add(Data.mapOf("id", t.id(), "name", t.name(), "description", t.description(), "widgets", t.widgets()));
        return Data.mapOf("roles", roles, "templates", templates, "editable", false);
    }

    static List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null) for (String s : csv.split(",")) if (!s.isBlank()) out.add(s.trim());
        return out;
    }

    private static void need(Principal by) {
        if (by == null || !by.has(CoPermissions.DASH_PUBLISH)) throw new PlatformException.Forbidden("Your roles do not include " + CoPermissions.DASH_PUBLISH + "; only a publisher can change a dashboard layout.");
    }

    /**
     * Publishes the layout of one role view. Either {@code template} (the id of a built-in template) or an explicit widget list is given; an explicit list is validated (ids are letters and
     * digits, at most 40, no duplicates). Replaces the earlier published layout of that role.
     */
    @Transactional
    public Map<String, Object> publish(String role, String template, List<String> widgets, Principal by) {
        need(by);
        if (!DashboardTemplates.isRole(role)) throw new PlatformException.Invalid("Unknown dashboard role " + role + "; the views are PMO, DELIVERY_HEAD, PM and FINANCE.");
        List<String> ids = new ArrayList<>();
        String name = null;
        if (template != null && !template.isBlank()) {
            DashboardTemplates.Template t = DashboardTemplates.template(template.trim());
            if (t == null) throw new PlatformException.Invalid("Unknown layout template " + template + ".");
            ids.addAll(t.widgets());
            name = t.name();
        } else {
            if (widgets == null || widgets.isEmpty()) throw new PlatformException.Invalid("Give a template or at least one widget.");
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            List<String> errors = new ArrayList<>();
            for (String w : widgets) {
                if (w == null || !WIDGET.matcher(w.trim()).matches()) { errors.add("Widget id '" + w + "' is not valid (letters and digits, 2 to 40 characters)."); continue; }
                if (!seen.add(w.trim())) errors.add("Widget " + w.trim() + " is listed twice.");
            }
            if (seen.size() > MAX_WIDGETS) errors.add("A layout has at most " + MAX_WIDGETS + " widgets.");
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
            ids.addAll(seen);
            name = "Custom layout";
        }
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", name);
        data.put("template", template == null || template.isBlank() ? null : template.trim());
        data.put("widgets", String.join(",", ids));
        data.put("publishedBy", by.username());
        data.put("publishedAt", at.toString());
        Doc cur = store().findForUpdate(kind(), role).orElse(null);
        if (cur == null) {
            store().insert(new Doc(0, kind(), role, null, "ACTIVE", null, null, null, 0, data, by.username(), at, by.username(), at, 0));
        } else {
            Doc n = new Doc(cur.id(), cur.kind(), cur.number(), null, "ACTIVE", null, null, null, 0, data, cur.createdBy(), cur.createdAt(), by.username(), at, cur.version());
            if (!store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
        }
        audit.record(AuditEvent.of(by.username(), "co", "DASHBOARD_LAYOUT_PUBLISHED", kind(), role).withAfter(data));
        return layouts();
    }

    /** Back to the built-in default of the role. */
    @Transactional
    public Map<String, Object> withdraw(String role, Principal by) {
        need(by);
        if (!DashboardTemplates.isRole(role)) throw new PlatformException.Invalid("Unknown dashboard role " + role + ".");
        Doc cur = store().findForUpdate(kind(), role).orElse(null);
        if (cur != null && "ACTIVE".equals(cur.status())) {
            Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            Doc n = new Doc(cur.id(), cur.kind(), cur.number(), null, "INACTIVE", null, null, null, 0, cur.data(), cur.createdBy(), cur.createdAt(), by.username(), at, cur.version());
            if (!store().update(n)) throw new PlatformException.Conflict("Changed by someone else; reload and retry.");
            audit.record(AuditEvent.of(by.username(), "co", "DASHBOARD_LAYOUT_WITHDRAWN", kind(), role));
        }
        return layouts();
    }
}
