package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Wave B2 pricing maintenance (SD-038): change the price of many conditions at once from a date. Nothing is overwritten: each condition valid on the date is ended the day before and a new one,
 * identical but for the value, starts on the date, so past documents and the history stay explainable. A preview shows what would change.
 */
@Service
public class SdB2Pricing {
    private final RecordStores stores;
    private final DocEngine engine;

    public SdB2Pricing(RecordStores stores, DocEngine engine) { this.stores = stores; this.engine = engine; }

    public record MassChange(String materialPrefix, String customer, String conditionType, Long percentBp, Long addMinor, LocalDate effectiveFrom, boolean preview) {}

    private static final java.util.Set<String> AMOUNT_TYPES = java.util.Set.of("PRICE", "DISCOUNT_AMT", "SURCHARGE_AMT", "MIN_PRICE"), PERCENT_TYPES = java.util.Set.of("DISCOUNT_PCT", "SURCHARGE_PCT");

    /** The documents of a sales line that name a manual condition need the permission to do so; checked from the document hook, which knows the caller. */
    public static void requireManualPermission(Doc d, Principal by) {
        if (by == null) return;
        for (Map<String, Object> l : Data.lines(d.data()))
            if ((l.get("manualDiscountBp") != null || l.get("manualSurcharge") != null) && !by.has(SdB2.P_MANUAL)) throw new PlatformException.Forbidden("A manual discount or surcharge needs the permission " + SdB2.P_MANUAL + ".");
    }

    public Map<String, Object> massChange(MassChange c, Principal by) {
        String type = c.conditionType() == null || c.conditionType().isBlank() ? "PRICE" : c.conditionType();
        if (!AMOUNT_TYPES.contains(type) && !PERCENT_TYPES.contains(type)) throw new PlatformException.Invalid("Unknown condition type " + type + ".");
        if ((c.percentBp() == null) == (c.addMinor() == null)) throw new PlatformException.Invalid("Give either percentBp (a change in basis points, 500 = +5 %) or addMinor (an amount per unit in minor units), not both.");
        if (c.addMinor() != null && !AMOUNT_TYPES.contains(type)) throw new PlatformException.Invalid("addMinor applies to amount conditions; use percentBp for " + type + ".");
        if (c.effectiveFrom() == null) throw new PlatformException.Invalid("Give the date the new values start (effectiveFrom).");
        if (c.percentBp() != null && c.percentBp() <= -10_000) throw new PlatformException.Invalid("A change of -100 % or more is not allowed.");
        RecordStore store = stores.of("sd");
        List<Object> rows = new ArrayList<>();
        long changed = 0, skipped = 0;
        for (Doc old : store.list(RecordStore.Query.of(SdDocTypes.CONDITION).status("ACTIVE").limit(10_000))) {
            if (!type.equals(Data.str(old.data(), "conditionType"))) continue;
            String mat = Data.str(old.data(), "material"), cust = Data.str(old.data(), "customer");
            if (c.materialPrefix() != null && !c.materialPrefix().isBlank() && (mat == null || !mat.startsWith(c.materialPrefix()))) continue;
            if (c.customer() != null && !c.customer().isBlank() && !c.customer().equals(cust)) continue;
            LocalDate from = LocalDate.parse(Data.str(old.data(), "validFrom")), to = Data.str(old.data(), "validTo") == null ? null : LocalDate.parse(Data.str(old.data(), "validTo"));
            if (to != null && to.isBefore(c.effectiveFrom())) continue;   // already over
            long was = Data.lng(old.data(), "value");
            long now = c.percentBp() != null ? BigDecimal.valueOf(was).multiply(BigDecimal.valueOf(10_000 + c.percentBp())).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact() : was + c.addMinor();
            if (now < 0) { skipped++; rows.add(Data.mapOf("condition", old.number(), "result", "SKIPPED", "reason", "the new value would be negative")); continue; }
            if (!from.isBefore(c.effectiveFrom())) { skipped++; rows.add(Data.mapOf("condition", old.number(), "result", "SKIPPED", "reason", "it starts on or after the effective date; change it directly")); continue; }
            if (now == was) { skipped++; rows.add(Data.mapOf("condition", old.number(), "result", "SKIPPED", "reason", "the value does not change")); continue; }
            if (c.preview()) { changed++; rows.add(Data.mapOf("condition", old.number(), "material", mat, "customer", cust, "from", was, "to", now, "result", "WOULD_CHANGE")); continue; }
            Map<String, Object> neu = new LinkedHashMap<>(old.data());
            neu.remove("lines"); neu.put("value", now); neu.put("validFrom", c.effectiveFrom().toString());
            neu.put("description", "Mass change from " + old.number() + (Data.str(old.data(), "description") == null ? "" : ": " + Data.str(old.data(), "description")));
            Map<String, Object> ended = new LinkedHashMap<>(old.data());
            ended.remove("lines"); ended.put("validTo", c.effectiveFrom().minusDays(1).toString());
            engine.update("sd", SdDocTypes.CONDITION, old.number(), ended, null, null, by);
            Doc created = engine.create("sd", SdDocTypes.CONDITION, neu, null, by);
            changed++;
            rows.add(Data.mapOf("condition", old.number(), "material", mat, "customer", cust, "from", was, "to", now, "newCondition", created.number(), "result", "CHANGED"));
        }
        return Data.mapOf("conditionType", type, "effectiveFrom", c.effectiveFrom().toString(), "preview", c.preview(), "changed", changed, "skipped", skipped, "rows", rows,
                "note", "Each changed condition is ended the day before the effective date and replaced by a new one from that date; nothing is overwritten.");
    }
}
