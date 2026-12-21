package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.ServiceEntryBooker;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Books an approved Projects service entry sheet (PS-051) as a service receipt: a goods receipt against the SERVICE purchase order line the sheet names, posted through the normal receipt path (expense against GR/IR and an
 * actual on the cost object, as in WP-05). It lives in the wiring package because Projects already depends on Materials, so Materials may not import the Projects api (module cycle); the wiring package may use both api packages. Behind {@code mm.ps_ses.booking_enabled} (default off): while it is off, or when
 * the order line is not a released SERVICE line, the price differs from the order, or the quantity exceeds what the order allows, nothing is booked and the sheet stays approved.
 */
@Component
public class PsServiceEntryBooker implements ServiceEntryBooker {
    private final java.util.function.Supplier<DocEngine> engines;
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    @Autowired
    public PsServiceEntryBooker(@Lazy DocEngine engine, RecordStores stores, ConfigApi config, Clock clock) { this(() -> engine, stores, config, clock); }

    public PsServiceEntryBooker(java.util.function.Supplier<DocEngine> engines, RecordStores stores, ConfigApi config, Clock clock) { this.engines = engines; this.stores = stores; this.config = config; this.clock = clock; }

    @Override
    public String book(String companyCode, String purchaseOrder, long poLine, String sheet, List<Line> lines, String by) {
        if (!config.bool(MmW2.CFG_PS_SES_BOOK, null)) throw new PlatformException.Conflict("Booking a service entry sheet as a service receipt is switched off (configuration " + MmW2.CFG_PS_SES_BOOK + "); the sheet stays approved.");
        if (purchaseOrder == null || purchaseOrder.isBlank()) throw new PlatformException.Invalid("The sheet names no purchase order.");
        Doc po = stores.of("mm").find(MmDocTypes.PO, purchaseOrder).orElseThrow(() -> new PlatformException.NotFound("Purchase order " + purchaseOrder + " not found."));
        if (!po.companyCode().equals(companyCode)) throw new PlatformException.Invalid("Purchase order " + purchaseOrder + " belongs to company code " + po.companyCode() + ", the sheet to " + companyCode + ".");
        if (!"RELEASED".equals(po.status()) && !"PARTIALLY_RECEIVED".equals(po.status())) throw new PlatformException.Conflict("Purchase order " + purchaseOrder + " is " + po.status() + "; a service can no longer be received against it.");
        Map<String, Object> pl = Data.lines(po.data()).stream().filter(l -> Data.lng(l, "lineNo") == poLine).findFirst().orElseThrow(() -> new PlatformException.Invalid("Purchase order " + purchaseOrder + " has no line " + poLine + "."));
        if (!"SERVICE".equals(Data.str(pl, "lineKind"))) throw new PlatformException.Invalid("Purchase order line " + poLine + " is not a SERVICE line.");
        if (lines == null || lines.isEmpty()) throw new PlatformException.Invalid("The sheet has no lines.");
        long unit = Data.lng(pl, "unitPrice"), qty = 0;
        for (Line l : lines) {
            if (l.unitPrice() != unit) throw new PlatformException.Conflict("A sheet line is priced at " + l.unitPrice() + " but the order line is priced at " + unit + " (minor units); change the order first, a receipt books at the order price.");
            qty += l.qtyMilli();
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", companyCode); h.put("plant", Data.str(po.data(), "plant")); h.put("po", purchaseOrder); h.put("docDate", LocalDate.now(clock).toString()); h.put("deliveryNote", "PS service entry sheet " + sheet);
        Map<String, Object> gl = new LinkedHashMap<>();
        gl.put("poLine", poLine); gl.put("qty", Qty.of(qty));
        Principal who = new Principal(by, by, "Service entry sheet " + sheet, Set.of("mm.gr.create", "mm.gr.read", MmDocTypes.P_GR_POST), Map.of(Principal.SCOPE_COMPANY_CODE, Set.of(companyCode), "PLANT", Set.of("*")));
        DocEngine e = engines.get();
        Doc gr = e.create("mm", MmDocTypes.GR, h, List.of(gl), who);
        return e.transition("mm", MmDocTypes.GR, gr.number(), "post", Map.of(), who).number();
    }
}
