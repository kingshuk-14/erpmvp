package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Sales facts for profitability analysis (CO-004): revenue of posted billing documents, cost of goods of the delivered quantity billed (the cost value stamped on the delivery line at goods
 * issue, pro rata), credit memos as negative revenue with the cost of the returned quantity credited back, and posted project invoices as revenue of their project. Channel is the sales
 * order's channel (DIRECT when blank).
 */
@Component
public class SalesProfitabilitySource implements ProfitabilitySource {
    private final RecordStores stores;

    public SalesProfitabilitySource(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of("sd"); }

    private static boolean in(LocalDate d, LocalDate from, LocalDate to) { return d != null && (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)); }

    private String channel(String order) {
        if (order == null) return "DIRECT";
        String c = store().find(SdDocTypes.ORDER, order).map(o -> Data.str(o.data(), "channel")).orElse(null);
        return c == null || c.isBlank() ? "DIRECT" : c;
    }

    private static Map<Long, Map<String, Object>> byNo(Doc d, String key) {
        Map<Long, Map<String, Object>> m = new HashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) m.put(Data.lng(l, key), l);
        return m;
    }

    /** Unit cost per 1000 (milli) of the delivery line behind a billing line, applied to a quantity in milli. */
    private static long cost(Map<String, Object> dlLine, long qtyMilli) {
        long q = dlLine == null ? 0 : Data.lng(dlLine, "qtyMilli");
        return q <= 0 ? 0 : Math.round(Data.lng(dlLine, "costValue") * (double) qtyMilli / q);
    }

    @Override
    public List<Fact> facts(String company, LocalDate from, LocalDate to) {
        List<Fact> out = new ArrayList<>();
        Map<String, Doc> billings = new HashMap<>();
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.BILLING).company(company).limit(100_000))) billings.put(b.number(), b);
        for (Doc b : billings.values()) {
            if (!"POSTED".equals(b.status()) || !in(b.docDate(), from, to)) continue;
            Doc dl = store().find(SdDocTypes.DELIVERY, Data.str(b.data(), "delivery")).orElse(null);
            Map<Long, Map<String, Object>> dll = dl == null ? Map.of() : byNo(dl, "lineNo");
            String ch = channel(Data.str(b.data(), "salesOrder"));
            for (Map<String, Object> l : Data.lines(b.data())) {
                String mat = Data.str(l, "material");
                out.add(new Fact("SD", Kind.REVENUE, b.number(), b.docDate(), b.currency(), mat, b.partnerId(), ch, null, Data.lng(l, "netAmount")));
                out.add(new Fact("SD", Kind.COGS, b.number(), b.docDate(), b.currency(), mat, b.partnerId(), ch, null, cost(dll.get(Data.lng(l, "dlLine")), Data.lng(l, "qtyMilli"))));
            }
        }
        for (Doc c : store().list(RecordStore.Query.of(SdDocTypes.CREDIT_MEMO).company(company).status("POSTED").limit(100_000))) {
            if (!in(c.docDate(), from, to)) continue;
            Doc b = billings.get(Data.str(c.data(), "billing"));
            if (b == null) { Doc rt = store().find(SdDocTypes.RETURN, Data.str(c.data(), "returnDoc")).orElse(null); b = rt == null ? null : billings.get(Data.str(rt.data(), "billing")); }
            Doc dl = b == null ? null : store().find(SdDocTypes.DELIVERY, Data.str(b.data(), "delivery")).orElse(null);
            Map<Long, Map<String, Object>> bl = b == null ? Map.of() : byNo(b, "lineNo"), dll = dl == null ? Map.of() : byNo(dl, "lineNo");
            String ch = b == null ? "DIRECT" : channel(Data.str(b.data(), "salesOrder"));
            for (Map<String, Object> l : Data.lines(c.data())) {
                Map<String, Object> billLine = bl.get(Data.lng(l, "billingLine"));
                String mat = Data.str(l, "material");
                out.add(new Fact("SD", Kind.REVENUE, c.number(), c.docDate(), c.currency(), mat, c.partnerId(), ch, null, -Data.lng(l, "netAmount")));
                out.add(new Fact("SD", Kind.COGS, c.number(), c.docDate(), c.currency(), mat, c.partnerId(), ch, null, -cost(billLine == null ? null : dll.get(Data.lng(billLine, "dlLine")), Data.lng(l, "qtyMilli"))));
            }
        }
        for (Doc p : store().list(RecordStore.Query.of(SdDocTypes.PROJBILL).company(company).status("POSTED").limit(100_000)))
            if (in(p.docDate(), from, to)) out.add(new Fact("SD", Kind.REVENUE, p.number(), p.docDate(), p.currency(), "(project billing)", p.partnerId(), "PROJECT", Data.str(p.data(), "project"), Data.lng(p.data(), "net")));
        return out;
    }
}
