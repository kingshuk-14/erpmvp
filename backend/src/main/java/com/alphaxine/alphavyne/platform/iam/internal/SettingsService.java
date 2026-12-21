package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.iam.api.IamAccessPermissions;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a signed-in person keeps for themselves: display preferences (language, locale, date and number format, time zone: PLATFORM-083/085/086), saved list views (100) and dashboard
 * layouts (103). A view or layout may be published for everybody by a person who holds iam.setting.publish; only its owner (or a publisher) changes or removes it.
 */
@Service
public class SettingsService {
    public static final String PREFERENCES = "PREFERENCES", VIEW = "VIEW", LAYOUT = "LAYOUT";
    static final Set<String> KINDS = Set.of(PREFERENCES, VIEW, LAYOUT);
    static final Set<String> DATE_FORMATS = Set.of("DMY", "MDY", "YMD"), GROUPING = Set.of("INDIAN", "WESTERN");
    static final int MAX_BYTES = 20_000;

    private final SettingsStore store;
    private final Clock clock;

    public SettingsService(SettingsStore store, Clock clock) { this.store = store; this.clock = clock; }

    public record View(long id, String kind, String name, Map<String, Object> data, boolean shared, boolean mine, String updatedAt) {}

    private View view(SettingsStore.Setting s, Principal by) {
        return new View(s.id(), s.kind(), s.name(), Json.parseObject(s.data()), s.shared(), s.userId().equals(by.userId()), s.updatedAt() == null ? null : s.updatedAt().toString());
    }

    private static String kind(String k) {
        String v = k == null ? "" : k.trim().toUpperCase(java.util.Locale.ROOT);
        if (!KINDS.contains(v)) throw new PlatformException.BadRequest("Kind must be PREFERENCES, VIEW or LAYOUT.");
        return v;
    }

    @Transactional(readOnly = true)
    public List<View> list(String kind, Principal by) {
        String k = kind(kind);
        List<View> out = new ArrayList<>();
        for (SettingsStore.Setting s : store.visible(by.userId(), k)) out.add(view(s, by));
        return out;
    }

    /** Problems with a preferences document (empty = fine). */
    static List<String> problems(Map<String, Object> d) {
        List<String> e = new ArrayList<>();
        for (String k : d.keySet()) if (!Set.of("language", "locale", "dateFormat", "numberGrouping", "timeZone", "theme", "density", "landingPage").contains(k)) e.add("Unknown preference '" + k + "'.");
        if (d.get("language") != null && !String.valueOf(d.get("language")).matches("[a-z]{2}(-[A-Z]{2})?")) e.add("Language must look like en or en-IN.");
        if (d.get("locale") != null && !String.valueOf(d.get("locale")).matches("[a-z]{2}-[A-Z]{2}")) e.add("Locale must look like en-IN.");
        if (d.get("dateFormat") != null && !DATE_FORMATS.contains(String.valueOf(d.get("dateFormat")))) e.add("Date format must be DMY, MDY or YMD.");
        if (d.get("numberGrouping") != null && !GROUPING.contains(String.valueOf(d.get("numberGrouping")))) e.add("Number grouping must be INDIAN or WESTERN.");
        if (d.get("theme") != null && !Set.of("system", "light", "dark").contains(String.valueOf(d.get("theme")))) e.add("Theme must be system, light or dark.");
        if (d.get("density") != null && !Set.of("cozy", "compact").contains(String.valueOf(d.get("density")))) e.add("Density must be cozy or compact.");
        if (d.get("landingPage") != null && !String.valueOf(d.get("landingPage")).matches("/([A-Za-z0-9_\\-][A-Za-z0-9/_\\-]{0,119})?")) e.add("The landing page must be a path inside the application, for example /dashboards.");
        if (d.get("timeZone") != null) {
            try { ZoneId.of(String.valueOf(d.get("timeZone"))); } catch (DateTimeException ex) { e.add("Unknown time zone " + d.get("timeZone") + "."); }
        }
        return e;
    }

    @Transactional
    public View save(String kind, String name, Map<String, Object> data, boolean shared, Principal by) {
        String k = kind(kind);
        String n = k.equals(PREFERENCES) ? "ui" : name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 60) throw new PlatformException.Invalid("A name of 1 to 60 characters is needed.");
        Map<String, Object> d = data == null ? Map.of() : data;
        String json = Json.write(d);
        if (json.length() > MAX_BYTES) throw new PlatformException.Invalid("The setting is too large.");
        if (k.equals(PREFERENCES)) { List<String> p = problems(d); if (!p.isEmpty()) throw new PlatformException.Invalid(p); if (shared) throw new PlatformException.Invalid("Preferences are personal and cannot be published."); }
        if (shared && !by.has(IamAccessPermissions.SETTING_PUBLISH)) throw new PlatformException.Forbidden("Your roles do not include " + IamAccessPermissions.SETTING_PUBLISH + ".");
        return view(store.save(by.userId(), k, n, json, shared, clock.instant()), by);
    }

    @Transactional
    public void delete(long id, Principal by) {
        SettingsStore.Setting s = store.findById(id).orElseThrow(() -> new PlatformException.NotFound("Setting not found."));
        if (!s.userId().equals(by.userId()) && !(s.shared() && by.has(IamAccessPermissions.SETTING_PUBLISH))) throw new PlatformException.Forbidden("This setting belongs to someone else.");
        store.delete(id);
    }

    /** The caller's effective display preferences, with the defaults for what is not set. */
    @Transactional(readOnly = true)
    public Map<String, Object> preferences(Principal by) {
        Map<String, Object> out = new LinkedHashMap<>(Map.of("language", "en", "locale", "en-IN", "dateFormat", "DMY", "numberGrouping", "INDIAN", "timeZone", "Asia/Kolkata"));
        store.find(by.userId(), PREFERENCES, "ui").ifPresent(s -> out.putAll(Json.parseObject(s.data())));
        return out;
    }
}
