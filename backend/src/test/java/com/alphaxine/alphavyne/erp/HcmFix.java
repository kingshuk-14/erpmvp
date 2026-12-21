package com.alphaxine.alphavyne.erp;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared fixture of the HCM scenario tests: demo-labelled people and configuration over the real services with in-memory stores. */
final class HcmFix {
    final ErpEnv e;

    HcmFix() { e = ErpEnv.inMemory(); }

    HcmFix(ErpEnv e) { this.e = e; }

    /** With a fixed clock, for tests of accrual as of a date. */
    HcmFix(java.time.Clock clock) { e = ErpEnv.inMemory(clock); }

    @SuppressWarnings("unchecked")
    static Map<String, Object> row(Map<String, Object> bal, String type) {
        return ((java.util.List<Map<String, Object>>) bal.get("rows")).stream().filter(r -> type.equals(r.get("leaveType"))).findFirst().orElseThrow();
    }

    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    /** A signed-in user with every permission except the row-level HR ones (so scope rules apply), tied to the given login. */
    Principal user(String login) {
        Set<String> perms = new HashSet<>(e.user.permissions());
        perms.remove("hcm.scope.all");
        perms.remove("hcm.diversity.read");
        return new Principal("u-" + login, login, login, perms, Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    /** A signed-in user with exactly the given permissions. */
    Principal only(String login, String... permissions) {
        return new Principal("u-" + login, login, login, Set.of(permissions), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    Doc ref(String kind, String code, Map<String, Object> fields) { return e.refs.create("hcm", kind, new ReferenceService.Change(code, true, fields), e.user); }

    Doc emp(String name, String cc, String mgr, String login, Map<String, Object> extra) {
        Map<String, Object> h = m("name", name + " (demo)", "companyCode", "1000", "costCentre", cc, "position", "Staff", "employmentType", "PERMANENT", "joiningDate", "2025-04-01");
        if (login != null) h.put("userName", login);
        if (mgr != null) h.put("manager", mgr);
        h.putAll(extra);
        return e.create("hcm", HcmDocTypes.EMPLOYEE, h, null);
    }

    Doc doc(String kind, Map<String, Object> h) { return e.create("hcm", kind, h, null); }

    Doc doc(String kind, Map<String, Object> h, List<Map<String, Object>> lines) { return e.create("hcm", kind, h, lines); }

    Doc act(String kind, Doc d, String action, Principal by) { return e.engine.transition("hcm", kind, d.number(), action, Map.of(), by); }

    Doc act(String kind, Doc d, String action, Map<String, Object> params, Principal by) { return e.engine.transition("hcm", kind, d.number(), action, params, by); }

    Doc get(String kind, String number) { return e.engine.get("hcm", kind, number, e.user); }

    Doc edit(Doc d, Map<String, Object> changes, Principal by) {
        Set<String> declared = new HashSet<>();
        e.engine.type("hcm", d.kind()).fields().forEach(f -> declared.add(f.name()));
        Map<String, Object> h = new LinkedHashMap<>();
        d.data().forEach((k, v) -> { if (declared.contains(k)) h.put(k, v); });
        h.putAll(changes);
        List<Map<String, Object>> lines = Data.lines(d.data());
        h.remove("lines");
        return e.engine.update("hcm", d.kind(), d.number(), h, lines.isEmpty() ? null : lines, d.version(), by);
    }

    List<Doc> all(String kind) { return e.hcmCore.all(kind); }

    long count(String kind, String key, String value) { return e.hcmCore.byField(kind, key, value).size(); }
}
