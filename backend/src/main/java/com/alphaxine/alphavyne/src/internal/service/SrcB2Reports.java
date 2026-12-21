package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.SrcB2;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Wave B2 reports of Sourcing: spend with and without a purchase order (SRC-040) and the services catalogue (SRC-059). */
@Component
public class SrcB2Reports {
    private final SrcCore core;
    private final ProcurementFacts procurement;

    public SrcB2Reports(SrcCore core, ProcurementFacts procurement) { this.core = core; this.procurement = procurement; }

    private static long[] cell(Map<String, long[]> m, String k) { return m.computeIfAbsent(k, x -> new long[2]); }

    /** Spend by vendor (and by month) from released purchase orders and from posted invoices without a purchase order, per currency; category comes from the vendor profile. */
    public Map<String, Object> spend(LocalDate from, LocalDate to, String groupBy) {
        Map<String, long[]> groups = new LinkedHashMap<>();
        String by = groupBy == null ? "VENDOR" : groupBy;
        if (!List.of("VENDOR", "MONTH", "CATEGORY", "EXPENSE_CATEGORY").contains(by)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Group by VENDOR, MONTH, CATEGORY or EXPENSE_CATEGORY.");
        for (ProcurementFacts.OrderLine l : procurement.orderLines(from, to)) cell(groups, key(by, l.vendor(), l.orderDate(), l.currency(), null))[0] += l.value();
        for (ProcurementFacts.NonPoInvoice n : procurement.nonPoInvoices(from, to)) cell(groups, key(by, n.vendor(), n.date(), n.currency(), n.expenseCategory()))[1] += n.amount();
        List<Map<String, Object>> rows = new ArrayList<>();
        long po = 0, nonPo = 0;
        for (Map.Entry<String, long[]> e : groups.entrySet()) {
            String[] k = e.getKey().split("\\|", 2);
            long a = e.getValue()[0], b = e.getValue()[1];
            rows.add(Data.mapOf("group", k[1], "currency", k[0], "poSpend", a, "nonPoSpend", b, "total", a + b, "nonPoShareBp", SrcCore.bp(b, a + b)));
            po += a; nonPo += b;
        }
        rows.sort(Comparator.comparingLong((Map<String, Object> r) -> -Data.lng(r, "total")).thenComparing(r -> String.valueOf(r.get("group"))));
        return Data.mapOf("groupBy", by, "rows", rows, "poSpend", po, "nonPoSpend", nonPo, "note", "Amounts are summed per currency row; they are not converted. Non-PO spend is the net of posted invoices without a purchase order.");
    }

    private String key(String by, String vendor, LocalDate date, String ccy, String expenseCategory) {
        String g = switch (by) {
            case "MONTH" -> date == null ? "?" : date.toString().substring(0, 7);
            case "CATEGORY" -> core.profile(vendor).map(p -> Data.str(p.data(), "category")).orElse("(none)");
            case "EXPENSE_CATEGORY" -> expenseCategory == null ? "(purchase orders)" : expenseCategory;
            default -> vendor;
        };
        return ccy + "|" + g;
    }

    /** The services catalogue with the rate of the contract that prices each service, where one is named. */
    public List<Map<String, Object>> serviceCatalogue() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc s : core.refs(SrcB2.R_SVC)) {
            Map<String, Object> m = Data.mapOf("code", s.number(), "name", Data.str(s.data(), "name"), "uom", Data.str(s.data(), "uom"), "indicativeRate", s.data().get("indicativeRate"),
                    "contract", Data.str(s.data(), "contract"), "approver", Data.str(s.data(), "approver"), "requiresCostObject", Data.bool(s.data(), "requiresCostObject"));
            String c = Data.str(s.data(), "contract");
            if (c != null) core.store().find(com.alphaxine.alphavyne.src.api.SrcDocTypes.CONTRACT, c).ifPresent(ct -> {
                m.put("contractStatus", ct.status());
                for (Map<String, Object> l : Data.lines(ct.data())) if (Data.str(s.data(), "name").equalsIgnoreCase(String.valueOf(Data.str(l, "description")))) m.put("contractRate", l.get("price"));
            });
            out.add(m);
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("code"))));
        return out;
    }
}
