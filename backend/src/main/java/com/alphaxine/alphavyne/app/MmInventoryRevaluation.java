package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.co.api.InventoryRevaluation;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Gives Controlling the revaluation of stock already held when a standard cost estimate changes the standard price (CO-073) on top of the Materials revaluation document (MM-066, document REVALUATION in mode PRICE).
 * Materials owns the stock valuation and posts the difference through the Finance event named in {@code mm.revaluation.event} (components REVAL_UP and REVAL_DOWN, accounts mapped by the owner, approval A-2231);
 * it lives in the wiring package because Controlling cannot import Materials' services and Materials cannot import Controlling. The price change of CO and the revaluation of MM are one transaction.
 *
 * <p>FAILS CLOSED: {@link #available()} is false while {@code mm.revaluation.enabled} is off; a missing or unmapped event, a FIFO material, an unknown material and a result that differs from the amount Controlling
 * calculated by more than one minor unit (rounding) refuse and roll back the whole price change, so stock value and ledger never part. A posted price change is NOT reversed here: stock has moved since, so the old
 * value cannot be restored by a reversal; {@link #reverse} refuses and the owner revalues again with a new estimate (KNOWN_LIMITATIONS).
 */
@Component
public class MmInventoryRevaluation implements InventoryRevaluation {
    static final String LINK_TYPE = "CO_PRICE_CHANGE", RVL_TYPE = "MM_REVALUATION";
    private final java.util.function.Supplier<DocEngine> engines;
    private final RecordStores stores;
    private final ConfigApi config;
    private final OrgDirectory org;
    private final DocumentLinks links;
    private final StockApi stock;

    @Autowired
    public MmInventoryRevaluation(@Lazy DocEngine engine, RecordStores stores, ConfigApi config, OrgDirectory org, DocumentLinks links, StockApi stock) { this(() -> engine, stores, config, org, links, stock); }

    public MmInventoryRevaluation(java.util.function.Supplier<DocEngine> engines, RecordStores stores, ConfigApi config, OrgDirectory org, DocumentLinks links, StockApi stock) {
        this.engines = engines; this.stores = stores; this.config = config; this.org = org; this.links = links; this.stock = stock;
    }

    @Override public boolean available() { return config.bool(MmW3.CFG_REVAL, null); }

    @Override
    public Result revalue(Request r) {
        if (!available()) throw new PlatformException.Conflict("Revaluation of stock is switched off (configuration " + MmW3.CFG_REVAL + "); nothing was posted or changed.");
        String ref = r.sourceModule() + ":" + r.sourceType() + ":" + r.sourceId();
        for (DocumentLinks.Link l : links.flow(new DocumentRef(LINK_TYPE, ref), 20))
            if (l.source().equals(new DocumentRef(LINK_TYPE, ref)) && RVL_TYPE.equals(l.target().type())) return new Result(l.target().id());   // idempotent per source
        String currency = org.companyCurrency(r.companyCode()).orElseThrow(() -> new PlatformException.Invalid("Company code " + r.companyCode() + " is not known."));
        if (r.newUnitPrice() < 0) throw new PlatformException.Invalid("The new price must not be negative.");
        if (stock.available(r.material(), r.plant()) != r.qtyMilli())
            throw new PlatformException.Conflict("The stock of " + r.material() + " in plant " + r.plant() + " is " + stock.available(r.material(), r.plant()) + " milli-units, the price change was calculated on " + r.qtyMilli() + ": stock moved since the preview. Nothing was posted or changed; run the price change again.");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", r.companyCode()); h.put("mode", "PRICE"); h.put("plant", r.plant()); h.put("docDate", r.date().toString()); h.put("currency", currency);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("material", r.material()); line.put("newUnitPrice", r.newUnitPrice());
        Principal who = new Principal(r.by(), r.by(), "Standard price change " + r.sourceId(), Set.of("mm.revaluation.create", "mm.revaluation.read", "mm.revaluation.post"), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(r.companyCode()), Principal.SCOPE_PLANT, Set.of("*")));
        DocEngine e = engines.get();
        Doc rvl = e.create("mm", MmW3.REVALUATION, h, List.of(line), who);
        Doc posted = e.transition("mm", MmW3.REVALUATION, rvl.number(), "post", Map.of(), who);
        long change = Data.lng(posted.data(), "postedValue");
        if (Math.abs(change - r.amount()) > 1)
            throw new PlatformException.Conflict("Materials revalued " + r.material() + " by " + change + " but the price change calculated " + r.amount() + " (minor units): the stock changed since the preview. Nothing was kept; run the price change again.");
        links.link(new DocumentRef(LINK_TYPE, ref), new DocumentRef(RVL_TYPE, posted.number()), DocumentLinks.Kind.FOLLOW_ON, r.companyCode(), r.by());
        return new Result(posted.number());
    }

    @Override
    public void reverse(String companyCode, String sourceModule, String sourceType, String sourceId, LocalDate date, String reason, String by) {
        throw new PlatformException.Conflict("A posted standard price change is not reversed: stock has moved since, so the old value cannot be restored by a reversal. Release a new standard cost estimate and run a new price change. Nothing was reversed.");
    }
}
