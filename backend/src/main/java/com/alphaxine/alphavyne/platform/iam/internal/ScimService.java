package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * SCIM 2.0 user provisioning, minimal (PLATFORM-019): create, find by user name, switch on or off, change the display name. Called by a service account whose role holds iam.scim.provision. Off by default.
 * Users are never deleted (DELETE switches them off). Roles come only from the group mapping in configuration ({@code iam.scim.group_roles}, lines "group=ROLE"), never ADMIN, never a role that is not mapped.
 * A created user gets a random password that nobody knows and must change it, so sign-in is through the identity provider or an administrator's reset.
 */
@Service
public class ScimService {
    public static final String ENABLED = "iam.scim.enabled", GROUP_ROLES = "iam.scim.group_roles";
    static final String USER_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:User", LIST_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:ListResponse";
    private static final Pattern FILTER = Pattern.compile("\\s*userName\\s+eq\\s+\"([^\"]{1,64})\"\\s*", Pattern.CASE_INSENSITIVE);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final IamService iam;
    private final ConfigApi config;

    public ScimService(IamService iam, ConfigApi config) { this.iam = iam; this.config = config; }

    public boolean enabled() { return config.bool(ENABLED, "*"); }

    private void requireOn() { if (!enabled()) throw new PlatformException.Conflict("SCIM provisioning is switched off (" + ENABLED + ")."); }

    private Map<String, String> groupRoles() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : config.stringList(GROUP_ROLES, "*")) {
            int eq = line.indexOf('=');
            if (eq > 0) m.put(line.substring(0, eq).trim().toLowerCase(Locale.ROOT), line.substring(eq + 1).trim().toUpperCase(Locale.ROOT));
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private List<String> rolesFor(Map<String, Object> body) {
        Set<String> roles = new LinkedHashSet<>();
        Map<String, String> map = groupRoles();
        Object g = body.get("groups");
        if (g instanceof List<?> l) for (Object o : l) {
            String name = o instanceof Map<?, ?> m ? String.valueOf(((Map<String, Object>) m).getOrDefault("display", ((Map<String, Object>) m).get("value"))) : String.valueOf(o);
            String role = map.get(name.trim().toLowerCase(Locale.ROOT));
            if (role != null) roles.add(role);
        }
        if (roles.contains("ADMIN")) throw new PlatformException.Invalid("SCIM never assigns the ADMIN role.");
        return new ArrayList<>(roles);
    }

    private static String randomPassword() {
        byte[] b = new byte[30];
        RANDOM.nextBytes(b);
        return "Aa1-" + Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    @SuppressWarnings("unchecked")
    private static String email(Map<String, Object> body) {
        if (body.get("emails") instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> m) return String.valueOf(((Map<String, Object>) m).get("value"));
        return null;
    }

    @SuppressWarnings("unchecked")
    private static String displayName(Map<String, Object> body, String fallback) {
        if (body.get("displayName") instanceof String s && !s.isBlank()) return s;
        if (body.get("name") instanceof Map<?, ?> m && ((Map<String, Object>) m).get("formatted") instanceof String f && !f.isBlank()) return f;
        return fallback;
    }

    Map<String, Object> resource(IamService.UserView u) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("schemas", List.of(USER_SCHEMA));
        r.put("id", u.id());
        r.put("userName", u.username());
        r.put("displayName", u.displayName());
        r.put("active", u.active());
        if (u.email() != null) r.put("emails", List.of(Map.of("value", u.email(), "primary", true)));
        return r;
    }

    private IamService.UserView find(String id) {
        return iam.users().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow(() -> new PlatformException.NotFound("User not found."));
    }

    public Map<String, Object> list(String filter) {
        requireOn();
        List<Map<String, Object>> out = new ArrayList<>();
        if (filter != null && !filter.isBlank()) {
            Matcher m = FILTER.matcher(filter);
            if (!m.matches()) throw new PlatformException.Invalid("Only the filter userName eq \"...\" is supported.");
            String name = m.group(1).toLowerCase(Locale.ROOT);
            for (IamService.UserView u : iam.users()) if (u.username().equals(name)) out.add(resource(u));
        } else for (IamService.UserView u : iam.users()) out.add(resource(u));
        return Map.of("schemas", List.of(LIST_SCHEMA), "totalResults", out.size(), "Resources", out);
    }

    public Map<String, Object> create(Map<String, Object> body, Principal by) {
        requireOn();
        String name = body.get("userName") instanceof String s ? s.trim().toLowerCase(Locale.ROOT) : null;
        if (name == null || name.isBlank()) throw new PlatformException.Invalid("userName is required.");
        IamService.UserView u = iam.createUser(new IamService.NewUser(name, displayName(body, name), email(body), randomPassword(), rolesFor(body), Map.of()), "scim:" + by.username());
        iam.requirePasswordChange(u.id(), "scim:" + by.username());
        if (Boolean.FALSE.equals(body.get("active"))) u = iam.updateUser(u.id(), new IamService.UserUpdate(null, null, false, null, null), "scim:" + by.username());
        return resource(u);
    }

    public Map<String, Object> get(String id) { requireOn(); return resource(find(id)); }

    /** PATCH with replace operations on active and displayName (the two attributes an identity provider changes). Roles are not changed through SCIM after creation. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> patch(String id, Map<String, Object> body, Principal by) {
        requireOn();
        find(id);
        Boolean active = null;
        String display = null;
        if (!(body.get("Operations") instanceof List<?> ops)) throw new PlatformException.Invalid("Operations are required.");
        for (Object o : ops) {
            Map<String, Object> op = (Map<String, Object>) o;
            String kind = String.valueOf(op.get("op")).toLowerCase(Locale.ROOT);
            String path = op.get("path") == null ? null : String.valueOf(op.get("path"));
            if (!kind.equals("replace")) throw new PlatformException.Invalid("Only replace operations are supported.");
            Object value = op.get("value");
            if ("active".equals(path)) active = Boolean.parseBoolean(String.valueOf(value));
            else if ("displayName".equals(path)) display = String.valueOf(value);
            else if (path == null && value instanceof Map<?, ?> m) {
                if (m.containsKey("active")) active = Boolean.parseBoolean(String.valueOf(m.get("active")));
                if (m.containsKey("displayName")) display = String.valueOf(m.get("displayName"));
            } else throw new PlatformException.Invalid("Only active and displayName can be changed through SCIM.");
        }
        return resource(iam.updateUser(id, new IamService.UserUpdate(display, null, active, null, null), "scim:" + by.username()));
    }

    /** Never deletes: the user is switched off. */
    public void deactivate(String id, Principal by) {
        requireOn();
        find(id);
        iam.updateUser(id, new IamService.UserUpdate(null, null, false, null, null), "scim:" + by.username());
    }

    @org.springframework.stereotype.Component
    public static class Keys implements ConfigKeyProvider {
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(ENABLED, ValueType.BOOLEAN, "SCIM user provisioning endpoint for an identity provider (PLATFORM-019): create, find, switch off. Called by a service account", false),
                    new ConfigKeySpec(GROUP_ROLES, ValueType.STRING_LIST, "SCIM group to role, one per line as group=ROLE. Only mapped groups give roles; ADMIN is refused", List.of()));
        }
    }
}
