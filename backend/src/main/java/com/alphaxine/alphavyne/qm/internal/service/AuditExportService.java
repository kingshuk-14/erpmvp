package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditReader;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Audit-trail export for external or regulatory audits (QM-009). A profile (configuration data, maintained in the Admin Console) names the document kinds in scope and which
 * evidence checks run; the export lists every audit event of those documents in a period, runs the checks on the documents themselves, and carries a SHA-256 digest of the event
 * lines so a later change of the exported file can be detected. The product ships no regulatory content: the shipped profiles are demo examples, and mapping a profile to a
 * defence, GMP or aerospace standard is for the customer's quality authority.
 */
@Service
public class AuditExportService {
    private final RecordStores stores;
    private final AuditReader audit;
    private final CertificateService certificates;
    private final Clock clock;

    public AuditExportService(RecordStores stores, AuditReader audit, CertificateService certificates, Clock clock) {
        this.stores = stores;
        this.audit = audit;
        this.certificates = certificates;
        this.clock = clock;
    }

    private RecordStore qm() { return stores.of("qm"); }

    private Doc profile(String code) {
        return stores.of("qm").find("ref." + QmDocTypes.AUDITPROFILE, code).filter(d -> !"INACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("Audit profile " + code + " not found or switched off (Admin Console, Quality configuration)."));
    }

    private static String csvCell(Object o) { String s = o == null ? "" : String.valueOf(o); return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s; }

    private static String sha(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private record Check(String code, String text, int examined, List<String> failures) {}

    public Map<String, Object> export(String profileCode, LocalDate from, LocalDate to, String actor) {
        Doc prof = profile(profileCode);
        List<String[]> scope = new ArrayList<>();
        for (String t : Data.str(prof.data(), "scope").split("[,;\\s]+")) { String[] p = t.split("\\."); if (p.length == 2) scope.add(p); }
        if (scope.isEmpty()) throw new PlatformException.Invalid("Profile " + profileCode + " names no documents in scope.");
        List<Map<String, Object>> events = new ArrayList<>();
        StringBuilder lines = new StringBuilder();
        for (String[] s : scope) {
            for (AuditReader.Entry e : audit.read(s[0], s[0].toUpperCase() + "_" + s[1], null, 100_000)) {
                LocalDate d = e.at().atZone(ZoneOffset.UTC).toLocalDate();
                if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("at", e.at().toString()); r.put("actor", e.actor()); r.put("module", e.module()); r.put("action", e.action()); r.put("objectType", e.objectType()); r.put("objectId", e.objectId());
                r.put("statusBefore", e.before() == null ? null : e.before().get("status")); r.put("statusAfter", e.after() == null ? null : e.after().get("status")); r.put("detail", e.detail());
                events.add(r);
            }
        }
        events.sort((x, y) -> String.valueOf(x.get("at")).compareTo(String.valueOf(y.get("at"))));
        for (Map<String, Object> r : events) { for (String k : new String[] {"at", "actor", "action", "objectType", "objectId", "statusBefore", "statusAfter"}) lines.append(r.get(k) == null ? "" : r.get(k)).append('|'); lines.append('\n'); }

        List<Check> checks = new ArrayList<>();
        boolean quality = scope.stream().anyMatch(s -> s[0].equals("qm") && (s[1].equals(QmDocTypes.LOT) || s[1].equals(QmDocTypes.NCR) || s[1].equals(QmDocTypes.CERT)));
        if (quality) {
            if (Data.bool(prof.data(), "checkDecisionAttributed")) checks.add(decisions(false));
            if (Data.bool(prof.data(), "checkFourEyes")) checks.add(decisions(true));
            if (Data.bool(prof.data(), "checkNcrClosure")) checks.add(ncrClosure());
            if (Data.bool(prof.data(), "checkCertificateSeal")) checks.add(seals());
        }
        if (Data.bool(prof.data(), "checkAuditComplete")) checks.add(auditComplete(scope, events));
        List<Map<String, Object>> outChecks = new ArrayList<>();
        for (Check c : checks) outChecks.add(Data.mapOf("check", c.code(), "text", c.text(), "examined", c.examined(), "failed", c.failures().size(), "passed", c.failures().isEmpty(), "failures", c.failures()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("profile", profileCode); out.put("profileName", Data.str(prof.data(), "name")); out.put("standardReference", Data.str(prof.data(), "standardReference")); out.put("retentionYears", prof.data().get("retentionYears"));
        out.put("generatedAt", Instant.now(clock).toString()); out.put("generatedBy", actor); out.put("from", from == null ? null : from.toString()); out.put("to", to == null ? null : to.toString());
        out.put("scope", Data.str(prof.data(), "scope")); out.put("eventCount", events.size()); out.put("eventDigest", sha(lines.toString())); out.put("digestAlgorithm", "SHA-256 over the event lines (at|actor|action|objectType|objectId|statusBefore|statusAfter|), one per line");
        out.put("checks", outChecks); out.put("allChecksPassed", checks.stream().allMatch(c -> c.failures().isEmpty())); out.put("events", events);
        out.put("csv", csv(out));
        return out;
    }

    /** The events as CSV with a header row and, as the last line, the digest. */
    static String csv(Map<String, Object> export) {
        StringBuilder b = new StringBuilder("at,actor,module,action,objectType,objectId,statusBefore,statusAfter,detail\n");
        for (Object o : (List<?>) export.get("events")) {
            Map<?, ?> r = (Map<?, ?>) o;
            List<String> cells = new ArrayList<>();
            for (String k : new String[] {"at", "actor", "module", "action", "objectType", "objectId", "statusBefore", "statusAfter", "detail"}) cells.add(csvCell(r.get(k)));
            b.append(String.join(",", cells)).append('\n');
        }
        b.append("# profile=").append(export.get("profile")).append(" events=").append(export.get("eventCount")).append(" sha256=").append(export.get("eventDigest")).append('\n');
        return b.toString();
    }

    private Check decisions(boolean fourEyes) {
        List<String> fails = new ArrayList<>();
        int n = 0;
        for (Doc l : qm().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
            if (!List.of("ACCEPTED", "ACCEPTED_DEVIATION", "REJECTED").contains(l.status())) continue;
            n++;
            if (fourEyes) { if (java.util.Objects.equals(Data.str(l.data(), "decisionBy"), Data.str(l.data(), "lastRecordedBy"))) fails.add(l.number() + ": the person who recorded the results also decided"); }
            else {
                if (Data.str(l.data(), "decisionBy") == null || Data.str(l.data(), "decisionAt") == null) fails.add(l.number() + ": decision without who or when");
                else if (!"ACCEPT".equals(Data.str(l.data(), "decision")) && Data.str(l.data(), "decisionComment") == null) fails.add(l.number() + ": " + Data.str(l.data(), "decision") + " without a reason");
            }
        }
        return fourEyes ? new Check("FOUR_EYES", "Usage decision taken by someone other than the person who recorded the results", n, fails) : new Check("DECISION_ATTRIBUTED", "Every usage decision names who, when and (reject or deviation) why", n, fails);
    }

    private Check ncrClosure() {
        List<String> fails = new ArrayList<>();
        int n = 0;
        for (Doc r : qm().list(RecordStore.Query.of(QmDocTypes.NCR).status("CLOSED").limit(100000))) {
            n++;
            for (String k : new String[] {"rootCause", "action", "effectiveness"}) if (Data.str(r.data(), k) == null) fails.add(r.number() + ": closed without " + k);
        }
        return new Check("NCR_CLOSURE", "Closed non-conformance reports have root cause, action and effectiveness check", n, fails);
    }

    private Check seals() {
        List<String> fails = new ArrayList<>();
        int n = 0;
        for (Doc c : qm().list(RecordStore.Query.of(QmDocTypes.CERT).limit(100000))) {
            n++;
            Map<String, Object> v = certificates.verify(c.number(), null);
            if (!Boolean.TRUE.equals(v.get("valid")) && !"REVOKED".equals(c.status())) fails.add(c.number() + ": " + v.get("checks"));
        }
        return new Check("CERTIFICATE_SEAL", "Every issued certificate verifies", n, fails);
    }

    private Check auditComplete(List<String[]> scope, List<Map<String, Object>> events) {
        java.util.Set<String> created = new java.util.HashSet<>();
        for (Map<String, Object> e : events) if (String.valueOf(e.get("action")).endsWith("_CREATED")) created.add(e.get("objectType") + "/" + e.get("objectId"));
        List<String> fails = new ArrayList<>();
        int n = 0;
        for (String[] s : scope) {
            if (!s[0].equals("qm") && !s[0].equals("mm")) continue;
            for (Doc d : stores.of(s[0]).list(RecordStore.Query.of(s[1]).limit(100000))) {
                n++;
                if (!created.contains(s[0].toUpperCase() + "_" + s[1] + "/" + d.number())) fails.add(s[0] + "." + s[1] + " " + d.number() + ": no creation event in the exported period");
            }
        }
        return new Check("AUDIT_COMPLETE", "Every document in scope has its creation in the audit trail (for the exported period)", n, fails);
    }
}
