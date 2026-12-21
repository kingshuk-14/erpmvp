package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPriceChange;
import com.alphaxine.alphavyne.co.api.InventoryRevaluation;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** CO-073: the revaluation that a released standard cost estimate needs on stock already held, and its posting through the {@link InventoryRevaluation} port (fails closed while none is registered). */
@Service
public class CoPriceChangeService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final StockApi stock;
    private final OrgDirectory org;
    private final List<InventoryRevaluation> revaluers;
    private final Clock clock;

    public CoPriceChangeService(RecordStores stores, ConfigApi config, StockApi stock, OrgDirectory org, List<InventoryRevaluation> revaluers, Clock clock) { this.stores = stores; this.config = config; this.stock = stock; this.org = org; this.revaluers = revaluers; this.clock = clock; }

    private RecordStore store() { return stores.of("co"); }

    private InventoryRevaluation port() { return revaluers.stream().filter(InventoryRevaluation::available).findFirst().orElseThrow(() -> new PlatformException.Conflict("Revaluation of existing stock needs the Materials and Finance price-change posting (not available yet); nothing was posted or changed.")); }

    /** Latest released estimate per product of the plant up to the date against the stock price, with quantity and the revaluation the difference needs. */
    public Map<String, Object> preview(String company, String plant, LocalDate on) {
        Map<String, Doc> latest = new LinkedHashMap<>();
        for (Doc e : store().list(RecordStore.Query.of(CoDocTypes.ESTIMATE).company(company).status("RELEASED").limit(100_000))) {
            if (!plant.equals(Data.str(e.data(), "plant")) || LocalDate.parse(Data.str(e.data(), "costingDate")).isAfter(on)) continue;
            Doc was = latest.get(Data.str(e.data(), "material"));
            if (was == null || Data.str(e.data(), "costingDate").compareTo(Data.str(was.data(), "costingDate")) > 0) latest.put(Data.str(e.data(), "material"), e);
        }
        List<Object> lines = new ArrayList<>();
        long total = 0;
        for (Map.Entry<String, Doc> en : latest.entrySet()) {
            long qty = stock.available(en.getKey(), plant), old = stock.unitPrice(en.getKey(), plant), now = Data.lng(en.getValue().data(), "totalUnit");
            if (qty == 0 || old == now) continue;
            long amount = BigDecimal.valueOf(now - old).multiply(BigDecimal.valueOf(qty)).divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValue();
            lines.add(new LinkedHashMap<>(Data.mapOf("material", en.getKey(), "estimate", en.getValue().number(), "qtyMilli", qty, "oldUnit", old, "newUnit", now, "amount", amount)));
            total += amount;
        }
        return Data.mapOf("company", company, "plant", plant, "asOf", on.toString(), "lines", lines, "total", total, "portAvailable", revaluers.stream().anyMatch(InventoryRevaluation::available));
    }

    public Doc beforeSave(Doc d, boolean creating) {
        if (!org.companyCurrency(d.companyCode()).map(c -> c.equals(d.currency())).orElse(false)) throw new PlatformException.Invalid("The currency must be the currency of company code " + d.companyCode() + ".");
        return d;
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "post" -> post(d, by);
            case "reverse" -> reverse(d, params, by);
            default -> d;
        };
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        if (!config.bool(CoPriceChange.CFG_ENABLED, d.companyCode())) throw new PlatformException.Conflict("Standard price change on stock is switched off (" + CoPriceChange.CFG_ENABLED + ").");
        InventoryRevaluation port = port();   // fail closed before anything is read or changed
        Map<String, Object> pv = preview(d.companyCode(), Data.str(d.data(), "plant"), d.docDate());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) (List<?>) pv.get("lines");
        if (lines.isEmpty()) throw new PlatformException.Invalid("No stock needs a price change at " + d.docDate() + ".");
        List<Object> docs = new ArrayList<>();
        for (Map<String, Object> l : lines)
            docs.add(Data.mapOf("material", Data.str(l, "material"), "document", port.revalue(new InventoryRevaluation.Request(d.companyCode(), Data.str(l, "material"), Data.str(d.data(), "plant"), Data.lng(l, "newUnit"), Data.lng(l, "qtyMilli"), Data.lng(l, "amount"), d.docDate(), "co", CoPriceChange.DOC, d.number() + "-" + Data.str(l, "material"), "Standard price change " + d.number(), by.username())).documentNumber()));
        return d.put("total", Data.lng(pv, "total")).put("priceChangeLines", new ArrayList<Object>(lines)).put("revaluationDocuments", docs);
    }

    @SuppressWarnings("unchecked")
    private Doc reverse(Doc d, Map<String, Object> params, Principal by) {
        InventoryRevaluation port = port();
        String reason = Data.str(params, "reason");
        if (d.data().get("priceChangeLines") instanceof List<?> l) for (Object o : l) port.reverse(d.companyCode(), "co", CoPriceChange.DOC, d.number() + "-" + Data.str((Map<String, Object>) o, "material"), LocalDate.now(clock), reason, by.username());
        return d.put("reversalReason", reason);
    }
}
