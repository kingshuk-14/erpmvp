package com.alphaxine.alphavyne.platform.privacy.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyTypes;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;

/**
 * Consent records (PLATFORM-122) and data subject requests (PLATFORM-123). Both are off until their switch is on (privacy.consent.enabled, privacy.requests.enabled): fail closed.
 * A consent is a fact with a purpose and the notice version shown; withdrawing keeps the record. A request gets its due date from privacy.request.response_days, moves through
 * identity verification to completion or refusal, and the overdue list shows what is late. The request does not itself erase or export anything: those are the existing audited actions.
 */
@Component
public class PrivacyHooks implements DocHook {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public PrivacyHooks(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    @Override public String module() { return PrivacyTypes.MODULE; }
    @Override public String kind() { return "*"; }
    @Override public boolean handles(String k) { return PrivacyTypes.CONSENT.equals(k) || PrivacyTypes.REQUEST.equals(k); }

    private LocalDate today() { return LocalDate.now(clock); }

    private boolean flag(String key) { return config.bool(key, "*"); }

    private Doc ref(String kind, String code) { return stores.of(PrivacyTypes.MODULE).find("ref." + kind, code == null ? "" : code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        if (PrivacyTypes.CONSENT.equals(d.kind())) {
            if (!flag(PrivacyTypes.CONSENTS_ENABLED)) throw new PlatformException.Conflict("Consent records are switched off (" + PrivacyTypes.CONSENTS_ENABLED + ").");
            if (!creating) throw new PlatformException.Conflict("A consent record is a fact and is not edited; withdraw it and record the new one.");
            LocalDate given = LocalDate.parse(Data.str(d.data(), "givenOn"));
            if (given.isAfter(today())) errors.add("A consent cannot be given in the future.");
            if (ref(PrivacyTypes.PURPOSE, Data.str(d.data(), "purpose")) == null) errors.add("Purpose " + Data.str(d.data(), "purpose") + " does not exist.");
            Doc n = ref(PrivacyTypes.NOTICE, Data.str(d.data(), "notice"));
            if (n == null) errors.add("Notice " + Data.str(d.data(), "notice") + " does not exist.");
            else if (LocalDate.parse(Data.str(n.data(), "effectiveFrom")).isAfter(given)) errors.add("The notice was not yet valid on " + given + ".");
            for (Doc o : stores.of(PrivacyTypes.MODULE).list(RecordStore.Query.of(PrivacyTypes.CONSENT).status("GIVEN").data("subject", Data.str(d.data(), "subject")).limit(1000)))
                if (Data.str(o.data(), "purpose").equals(Data.str(d.data(), "purpose"))) errors.add("A consent of this person for this purpose is already given (" + o.number() + "); withdraw it first.");
        } else {
            if (!flag(PrivacyTypes.REQUESTS_ENABLED)) throw new PlatformException.Conflict("Data subject requests are switched off (" + PrivacyTypes.REQUESTS_ENABLED + ").");
            LocalDate rec = LocalDate.parse(Data.str(d.data(), "receivedOn"));
            if (rec.isAfter(today())) errors.add("A request cannot be received in the future.");
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
            long days = config.number(PrivacyRetention.DATA_PRINCIPAL_RESPONSE_DAYS, "*");
            return days > 0 ? d.put("dueOn", rec.plusDays(days).toString()) : d;
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override public Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        if (PrivacyTypes.CONSENT.equals(d.kind()) && !flag(PrivacyTypes.CONSENTS_ENABLED)) throw new PlatformException.Conflict("Consent records are switched off (" + PrivacyTypes.CONSENTS_ENABLED + ").");
        if (PrivacyTypes.REQUEST.equals(d.kind()) && !flag(PrivacyTypes.REQUESTS_ENABLED)) throw new PlatformException.Conflict("Data subject requests are switched off (" + PrivacyTypes.REQUESTS_ENABLED + ").");
        return switch (action) {
            case "withdraw" -> d.put("withdrawnOn", today().toString()).put("withdrawReason", String.valueOf(Data.str(p, "reason") == null ? "" : Data.str(p, "reason")));
            case "verify" -> d.put("identityNote", Data.str(p, "identityNote"));
            case "complete", "refuse" -> d.put("outcome", Data.str(p, "outcome")).put("closedOn", today().toString());
            default -> d;
        };
    }

    /** Open requests past their due date, oldest first, and the counts by status. */
    @Service
    public static class Requests {
        private final RecordStores stores;
        private final Clock clock;

        public Requests(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

        public Map<String, Object> overdue() {
            LocalDate today = LocalDate.now(clock);
            Map<String, Long> byStatus = new LinkedHashMap<>();
            List<Map<String, Object>> late = new ArrayList<>();
            for (Doc d : stores.of(PrivacyTypes.MODULE).list(RecordStore.Query.of(PrivacyTypes.REQUEST).limit(5000))) {
                byStatus.merge(d.status(), 1L, Long::sum);
                String due = Data.str(d.data(), "dueOn");
                if (due == null || !List.of("RECEIVED", "VERIFIED", "IN_PROGRESS").contains(d.status()) || !LocalDate.parse(due).isBefore(today)) continue;
                late.add(Data.mapOf("number", d.number(), "requestType", Data.str(d.data(), "requestType"), "status", d.status(), "dueOn", due, "daysLate", java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(due), today)));
            }
            late.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("dueOn"))));
            return Data.mapOf("byStatus", byStatus, "overdue", late);
        }
    }
}
