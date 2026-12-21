package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.common.privacy.PersonalDataLocator;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Personal-data tools (DPDP, PLATFORM-124, docs/PRIVACY_RETENTION.md): the inventory of personal fields (tagged by the administrator, plus fields that look personal and are not tagged yet)
 * and the data-subject lookup across every {@link PersonalDataLocator}. Erasure is limited to what the locators declare erasable (platform logs), switched off by default (A-1807), and audited.
 */
@Service
public class PrivacyService {
    private static final Pattern SPLIT = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|[_\\s.-]+");
    static final Set<String> SUSPECT_TOKENS = Set.of("email", "mail", "phone", "mobile", "telephone", "address", "street", "birth", "dob", "pan", "passport", "gender", "nationality", "ifsc", "iban", "ssn",
            "salary", "ctc", "blood", "marital", "nominee", "dependant", "dependent", "spouse", "bank", "account", "emergency", "guardian");
    private final List<DocTypeProvider> providers;
    private final DocEngine engine;
    private final RecordStores stores;
    private final List<PersonalDataLocator> locators;
    private final ConfigApi config;
    private final AuditLog audit;
    private com.alphaxine.alphavyne.platform.privacy.api.LegalHolds holds;

    public PrivacyService(List<DocTypeProvider> providers, DocEngine engine, RecordStores stores, List<PersonalDataLocator> locators, ConfigApi config, AuditLog audit) {
        this.providers = providers; this.engine = engine; this.stores = stores; this.locators = locators; this.config = config; this.audit = audit;
    }

    /** Legal holds (PLATFORM-072); absent in tests that build the service by hand. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHolds(com.alphaxine.alphavyne.platform.privacy.api.LegalHolds h) { this.holds = h; }

    public record InventoryRow(String module, String kind, String field, String label, String status, String dataClass, String legalBasis, String retentionKey) {}

    /** Every tagged field (status TAGGED, or UNDECIDED when the legal basis is still NOT_DECIDED), then every untagged field whose name looks personal (SUSPECT). Tagged fields that no longer exist are STALE. */
    @Transactional(readOnly = true)
    public List<InventoryRow> inventory() {
        Map<String, Doc> tags = new LinkedHashMap<>();
        for (Doc d : stores.of(PrivacyTypes.MODULE).list(RecordStore.Query.of("ref." + PrivacyTypes.PII_FIELD).status("ACTIVE").limit(5000))) {
            tags.put(Data.str(d.data(), "module") + "|" + Data.str(d.data(), "docKind") + "|" + Data.str(d.data(), "field"), d);
        }
        List<InventoryRow> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (DocTypeProvider p : providers) {
            for (DocType t : p.docTypes()) {
                scan(out, seen, tags, t.module(), t.kind(), t.fields());
                scan(out, seen, tags, t.module(), t.kind() + " (lines)", t.lineFields());
            }
            for (RefKind k : p.refKinds()) scan(out, seen, tags, k.module(), k.kind(), k.fields());
        }
        for (Map.Entry<String, Doc> e : tags.entrySet()) {
            if (seen.contains(e.getKey())) continue;
            Map<String, Object> d = e.getValue().data();
            out.add(new InventoryRow(Data.str(d, "module"), Data.str(d, "docKind"), Data.str(d, "field"), "", "STALE", Data.str(d, "dataClass"), Data.str(d, "legalBasis"), Data.str(d, "retentionKey")));
        }
        out.sort(java.util.Comparator.comparing((InventoryRow r) -> rank(r.status())).thenComparing(InventoryRow::module).thenComparing(InventoryRow::kind).thenComparing(InventoryRow::field));
        return out;
    }

    private static int rank(String s) { return switch (s) { case "SUSPECT" -> 0; case "UNDECIDED" -> 1; case "STALE" -> 2; default -> 3; }; }

    private void scan(List<InventoryRow> out, Set<String> seen, Map<String, Doc> tags, String module, String kind, List<DocType.Field> fields) {
        for (DocType.Field f : fields) {
            String key = module + "|" + kind + "|" + f.name();
            seen.add(key);
            Doc tag = tags.get(key);
            if (tag != null) {
                Map<String, Object> d = tag.data();
                String basis = Data.str(d, "legalBasis");
                out.add(new InventoryRow(module, kind, f.name(), f.label(), "NOT_DECIDED".equals(basis) ? "UNDECIDED" : "TAGGED", Data.str(d, "dataClass"), basis, Data.str(d, "retentionKey")));
            } else if (looksPersonal(f)) out.add(new InventoryRow(module, kind, f.name(), f.label(), "SUSPECT", null, null, null));
        }
    }

    static boolean looksPersonal(DocType.Field f) {
        for (String part : SPLIT.split(f.name())) if (SUSPECT_TOKENS.contains(part.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    // ---- data subject -----------------------------------------------------------------------------------------------------------

    private static String subject(String s) {
        if (s == null || s.isBlank() || s.trim().length() < 3) throw new PlatformException.BadRequest("Give the login or e-mail address of the person (at least 3 characters).");
        return s.trim().toLowerCase(Locale.ROOT);
    }

    /** What the platform holds about one person (counts and descriptions, no values). Audited: a lookup of a person is itself personal-data processing. */
    @Transactional(readOnly = true)
    public Map<String, Object> access(String subject, Principal by) {
        String s = subject(subject);
        List<PersonalDataLocator.Hit> hits = new ArrayList<>();
        for (PersonalDataLocator l : locators) hits.addAll(l.find(s));
        audit.record(AuditEvent.of(by.username(), "privacy", "SUBJECT_LOOKUP", "person", s).withDetail(hits.size() + " places"));
        return Data.mapOf("subject", s, "places", hits, "eraseEnabled", config.bool(PrivacyRetention.SUBJECT_ERASE_ENABLED, "*"),
                "responseDays", config.number(PrivacyRetention.DATA_PRINCIPAL_RESPONSE_DAYS, "*"));
    }

    /** Erases what the locators declare erasable. Refused while privacy.subject.erase_enabled is off. Business documents are never touched here (HR and finance follow their own retention). */
    @Transactional
    public Map<String, Object> erase(String subject, Principal by) {
        if (!config.bool(PrivacyRetention.SUBJECT_ERASE_ENABLED, "*")) throw new PlatformException.Conflict("Erasure is switched off (privacy.subject.erase_enabled); nothing was deleted.");
        String s = subject(subject);
        String held = holds == null ? null : holds.refusal(s);
        if (held != null) throw new PlatformException.Conflict(held);
        long rows = 0;
        List<String> done = new ArrayList<>();
        for (PersonalDataLocator l : locators) {
            long n = l.erase(s);
            if (n > 0) { rows += n; done.add(l.code() + ": " + n); }
        }
        audit.record(AuditEvent.of(by.username(), "privacy", "SUBJECT_ERASED", "person", s).withDetail(rows + " rows; " + String.join(", ", done)));
        return Data.mapOf("subject", s, "rowsErased", rows, "detail", done);
    }
}
