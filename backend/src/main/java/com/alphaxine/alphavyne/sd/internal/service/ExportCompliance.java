package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.ExportScreening;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Export-compliance checks on sales orders (SD-011): at confirmation the order's destination country, customer and materials are screened by the configured adapters.
 * A BLOCK hit refuses the confirmation; a REVIEW hit confirms the order but holds delivery until a compliance reviewer releases it (action export_release). Configuration:
 * {@code sd.export.enabled} (default on) and {@code sd.export.require_country} (refuse an order without a destination country while country restrictions exist).
 */
@Service
public class ExportCompliance {
    public static final String ENABLED = "sd.export.enabled", REQUIRE_COUNTRY = "sd.export.require_country";
    private final List<ExportScreening> adapters;
    private final ConfigApi config;

    public ExportCompliance(List<ExportScreening> adapters, ConfigApi config) {
        this.adapters = adapters;
        this.config = config;
    }

    /** The stub adapter: matches the restrictions loaded as reference data, nothing else. */
    @Service
    public static class ListScreening implements ExportScreening {
        private final RecordStores stores;
        public ListScreening(RecordStores stores) { this.stores = stores; }
        @Override public String name() { return "Restriction list (reference data)"; }
        @Override public List<Hit> screen(Subject s) {
            List<Hit> out = new ArrayList<>();
            LocalDate today = LocalDate.now();
            for (Doc r : stores.of("sd").list(RecordStore.Query.of("ref." + SdExt.EXPORT_RESTRICTION).status("ACTIVE").limit(10_000))) {
                String to = Data.str(r.data(), "validTo");
                if (to != null && LocalDate.parse(to).isBefore(today)) continue;
                String type = Data.str(r.data(), "subjectType"), subj = Data.str(r.data(), "subject");
                boolean match = switch (type) {
                    case "COUNTRY" -> s.country() != null && s.country().equalsIgnoreCase(subj);
                    case "PARTNER" -> s.partner() != null && s.partner().equals(subj);
                    case "MATERIAL" -> s.materials() != null && s.materials().contains(subj);
                    default -> false;
                };
                if (match) out.add(new Hit(name(), type, subj, Data.str(r.data(), "action"), Data.str(r.data(), "reason")));
            }
            return out;
        }
    }

    private boolean on(String company) { return config.value(ENABLED, company).map(v -> !Boolean.FALSE.equals(v)).orElse(true); }

    public List<ExportScreening.Hit> screen(Doc order) {
        List<String> materials = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(order.data())) materials.add(Data.str(l, "material"));
        List<ExportScreening.Hit> hits = new ArrayList<>();
        ExportScreening.Subject s = new ExportScreening.Subject(Data.str(order.data(), "shipToCountry"), Data.str(order.data(), "customer"), materials);
        for (ExportScreening a : adapters) hits.addAll(a.screen(s));
        return hits;
    }

    /** Confirmation: refuses on a BLOCK hit, otherwise returns the order marked as on hold (REVIEW) or cleared. */
    public Doc atConfirmation(Doc order) {
        if (!on(order.companyCode())) return order;
        List<ExportScreening.Hit> hits = screen(order);
        List<String> blocked = new ArrayList<>();
        for (ExportScreening.Hit h : hits) if ("BLOCK".equals(h.action())) blocked.add("Export restriction (" + h.subjectType() + " " + h.subject() + "): " + h.reason());
        if (config.bool(REQUIRE_COUNTRY, order.companyCode()) && Data.str(order.data(), "shipToCountry") == null) blocked.add("The destination country is required for export screening.");
        if (!blocked.isEmpty()) throw new PlatformException.Invalid(blocked);
        boolean hold = hits.stream().anyMatch(h -> "REVIEW".equals(h.action()));
        List<Object> list = new ArrayList<>();
        for (ExportScreening.Hit h : hits) list.add(Data.mapOf("type", h.subjectType(), "subject", h.subject(), "action", h.action(), "reason", h.reason()));
        return order.put("exportStatus", hold ? "HOLD" : "CLEARED").put("exportHold", hold).put("exportHits", list);
    }

    public Doc release(Doc order, String note, String by) {
        if (!Data.bool(order.data(), "exportHold")) throw new PlatformException.Invalid("Order " + order.number() + " has no export hold to release.");
        return order.put("exportHold", false).put("exportStatus", "RELEASED").put("exportReleasedBy", by).put("exportReleaseNote", note);
    }
}
