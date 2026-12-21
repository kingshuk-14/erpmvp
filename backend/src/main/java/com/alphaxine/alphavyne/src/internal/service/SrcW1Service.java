package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.src.api.ProcurementFacts;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW1;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Wave W1 rules and reads of Sourcing: alternates (SRC-003), the technical-only bid view (SRC-007), the award optimiser (SRC-011), supplier survey scores (SRC-025), rate-card consumption (SRC-037) and spend by cost object (SRC-040). */
@Component
public class SrcW1Service {
    private final SrcCore core;
    private final SrcB2Service b2;
    private final ProcurementFacts facts;

    public SrcW1Service(SrcCore core, SrcB2Service b2, ProcurementFacts facts) { this.core = core; this.b2 = b2; this.facts = facts; }

    private Doc rfq(String number) { return core.store().find(SrcDocTypes.RFQ, number).orElseThrow(() -> new PlatformException.NotFound("Event " + number + " not found.")); }

    // ---- alternates (SRC-003) ---------------------------------------------------------------------------------------------------------------

    /** An alternate line names another line of the same event (not itself, not another alternate). */
    static List<String> checkAlternates(List<Map<String, Object>> lines) {
        List<String> errors = new ArrayList<>();
        Map<Long, Map<String, Object>> byNo = new LinkedHashMap<>();
        long n = 0;
        for (Map<String, Object> l : lines) { n++; byNo.put(l.get("lineNo") == null ? n : Data.lng(l, "lineNo"), l); }
        n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            if (l.get("alternateOf") == null) continue;
            long no = l.get("lineNo") == null ? n : Data.lng(l, "lineNo"), alt = Data.lng(l, "alternateOf");
            Map<String, Object> base = byNo.get(alt);
            if (alt == no) errors.add("Line " + no + " cannot be an alternative to itself.");
            else if (base == null) errors.add("Line " + no + " is an alternative to line " + alt + ", which does not exist.");
            else if (base.get("alternateOf") != null) errors.add("Line " + no + " is an alternative to line " + alt + ", which is itself an alternative.");
        }
        return errors;
    }

    // ---- technical view (SRC-007) -----------------------------------------------------------------------------------------------------------

    /** The submitted bids of a two-envelope sealed event without any price, once the technical envelope is opened by enough people: what evaluators score from while the commercial envelope is still closed. */
    public Map<String, Object> technicalView(String rfqNumber) {
        Doc rfq = rfq(rfqNumber);
        if (!b2.sealedActive(rfq) || !Data.bool(rfq.data(), "twoEnvelope")) throw new PlatformException.Invalid("Event " + rfqNumber + " is not a sealed two-envelope event; its bids follow the normal rules.");
        if (!b2.technicalOpened(rfq)) throw new PlatformException.Conflict("The technical envelope of event " + rfqNumber + " has not been opened by enough different people yet.");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfqNumber)) {
            if (!"SUBMITTED".equals(b.status()) || b2.superseded(b, rfq)) continue;
            rows.add(Data.mapOf("bid", b.number(), "vendor", Data.str(b.data(), "vendor"), "leadTimeDays", b.data().get("leadTimeDays"), "paymentTerms", Data.str(b.data(), "paymentTerms"), "technicalScore", b.data().get("technicalScore"),
                    "lines", Data.lines(b.data()).size()));
        }
        return Data.mapOf("rfq", rfqNumber, "commercialOpened", b2.opened(rfq), "bids", rows, "note", "Prices, totals, freight and other cost are not shown here; they are visible only after the commercial opening.");
    }

    // ---- award optimiser (SRC-011) -----------------------------------------------------------------------------------------------------------

    /**
     * A proposal that spreads each line of a closed event over the cheapest bidders within two limits: the largest share of one line a single supplier may get (basis points) and the largest number of suppliers in all (0 = no limit).
     * Greedy and explainable: line by line, cheapest price first, a new supplier only while the supplier limit allows. Proposes; creates no award. The rows are in the form of a split award's lines.
     */
    public Map<String, Object> optimise(String rfqNumber, long maxShareBp, long maxSuppliers) {
        Doc rfq = rfq(rfqNumber);
        if (!List.of("CLOSED", "AWARDED").contains(rfq.status())) throw new PlatformException.Invalid("Event " + rfqNumber + " is " + rfq.status() + "; optimise a closed event.");
        b2.requireOpened(rfq);
        if (maxShareBp <= 0 || maxShareBp > 10_000) throw new PlatformException.Invalid("The largest share is 1 to 10000 basis points.");
        if (maxSuppliers < 0) throw new PlatformException.Invalid("The largest number of suppliers is 0 (no limit) or more.");
        List<Doc> bids = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfqNumber)) if ("SUBMITTED".equals(b.status()) && !b2.superseded(b, rfq)) bids.add(b);
        Set<String> chosen = new LinkedHashSet<>();
        List<Map<String, Object>> rows = new ArrayList<>(), unallocated = new ArrayList<>(), split = new ArrayList<>();
        long total = 0, baseline = 0;
        long n = 0;
        for (Map<String, Object> line : Data.lines(rfq.data())) {
            n++;
            long no = line.get("lineNo") == null ? n : Data.lng(line, "lineNo"), qty = Qty.milli(line, "qty");
            List<Object[]> cands = new ArrayList<>();   // {price, bid}
            for (Doc b : bids) for (Map<String, Object> bl : Data.lines(b.data())) if (Data.lng(bl, "rfqLine") == no && Data.lng(bl, "unitPrice") > 0) cands.add(new Object[] {Data.lng(bl, "unitPrice"), b});
            cands.sort(Comparator.<Object[], Long>comparing(c -> (Long) c[0]).thenComparing(c -> ((Doc) c[1]).number()));
            if (!cands.isEmpty()) baseline += Qty.value(qty, (Long) cands.get(0)[0]);
            long remaining = 10_000;
            for (Object[] c : cands) {
                if (remaining <= 0) break;
                Doc b = (Doc) c[1];
                String vendor = Data.str(b.data(), "vendor");
                if (!chosen.contains(vendor) && maxSuppliers > 0 && chosen.size() >= maxSuppliers) continue;
                long share = Math.min(remaining, maxShareBp);
                chosen.add(vendor);
                remaining -= share;
                long value = Qty.value(qty * share / 10_000, (Long) c[0]);
                total += value;
                rows.add(Data.mapOf("rfqLine", no, "bid", b.number(), "vendor", vendor, "shareBp", share, "unitPrice", c[0], "value", value));
                split.add(Data.mapOf("rfqLine", no, "bid", b.number(), "shareBp", share));
            }
            if (remaining > 0) unallocated.add(Data.mapOf("rfqLine", no, "unallocatedBp", remaining));
        }
        return Data.mapOf("rfq", rfqNumber, "maxShareBp", maxShareBp, "maxSuppliers", maxSuppliers, "rows", rows, "suppliers", new ArrayList<>(chosen), "totalValue", total, "cheapestEverywhereValue", baseline,
                "costOfLimits", total - baseline, "unallocated", unallocated, "splitAwardLines", split, "note", "A proposal only. Check the unallocated shares, then create a split award from the lines.");
    }

    // ---- supplier surveys (SRC-025) --------------------------------------------------------------------------------------------------------------

    /** Average score per criterion and overall for the submitted surveys of a vendor (or of every vendor when none is given). */
    public Map<String, Object> surveyScores(String vendor) {
        Map<String, long[]> byCrit = new LinkedHashMap<>();
        long surveys = 0, sum = 0, cnt = 0;
        for (Doc s : core.all(SrcW1.SURVEY, "SUBMITTED")) {
            if (vendor != null && !vendor.equals(Data.str(s.data(), "vendor"))) continue;
            surveys++;
            for (Map<String, Object> l : Data.lines(s.data())) {
                long sc = Data.lng(l, "score");
                long[] c = byCrit.computeIfAbsent(Data.str(l, "criterion"), k -> new long[2]);
                c[0] += sc; c[1]++; sum += sc; cnt++;
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        byCrit.forEach((k, v) -> rows.add(Data.mapOf("criterion", k, "answers", v[1], "average", (v[0] * 10 + v[1] / 2) / v[1])));   // average in tenths of a point
        return Data.mapOf("vendor", vendor, "surveys", surveys, "rows", rows, "overallAverage", cnt == 0 ? null : (sum * 10 + cnt / 2) / cnt, "note", "Averages are in tenths of a point (853 = 85.3).");
    }

    // ---- rate-card consumption (SRC-037) ---------------------------------------------------------------------------------------------------------

    /** Per rate-card line of a contract: ordered and delivered quantity (hours or days), the ordered value, and what remains of the maximum. Order lines match by service type to the line's description (the role), or by material. */
    public Map<String, Object> contractConsumption(String contractNumber) {
        Doc c = core.store().find(SrcDocTypes.CONTRACT, contractNumber).orElseThrow(() -> new PlatformException.NotFound("Contract " + contractNumber + " not found."));
        List<ProcurementFacts.CostLine> orders = facts.costLines(null, null).stream().filter(l -> contractNumber.equals(l.contract())).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        long n = 0, ordered = 0;
        Set<String> used = new LinkedHashSet<>();
        for (Map<String, Object> l : Data.lines(c.data())) {
            n++;
            long no = l.get("lineNo") == null ? n : Data.lng(l, "lineNo");
            String role = Data.str(l, "description"), mat = Data.str(l, "material");
            long qty = 0, recv = 0, val = 0;
            for (ProcurementFacts.CostLine o : orders) {
                boolean match = (mat != null && mat.equals(o.material())) || (role != null && role.equalsIgnoreCase(o.serviceType() == null ? "" : o.serviceType()));
                if (!match) continue;
                used.add(o.po() + "/" + o.line());
                qty += o.qtyMilli(); recv += o.receivedMilli(); val += o.value();
            }
            long max = l.get("maxQty") == null ? 0 : Qty.milli(l, "maxQty");
            ordered += val;
            rows.add(Data.mapOf("line", no, "role", role == null ? mat : role, "uom", Data.str(l, "uom"), "price", Data.lng(l, "price"), "maxQtyMilli", max > 0 ? max : null, "orderedMilli", qty, "deliveredMilli", recv, "orderedValue", val,
                    "remainingMilli", max > 0 ? Math.max(0, max - qty) : null, "utilisationBp", max > 0 ? SrcCore.bp(qty, max) : null));
        }
        long unmatched = orders.stream().filter(o -> !used.contains(o.po() + "/" + o.line())).count();
        return Data.mapOf("contract", contractNumber, "vendor", c.partnerId(), "valueCap", c.data().get("valueCap"), "orderedValue", ordered, "rows", rows, "orderLinesNotOnTheRateCard", unmatched);
    }

    // ---- spend by cost object (SRC-040) ----------------------------------------------------------------------------------------------------------

    /** Order lines grouped by cost object (type and object), or, when {@code costObject} is given, the lines of that object (the drill-down). Open value = value of the part not yet received. */
    public Map<String, Object> costObjectSpend(LocalDate from, LocalDate to, String type, String costObject) {
        Map<String, long[]> groups = new LinkedHashMap<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (ProcurementFacts.CostLine l : facts.costLines(from, to)) {
            String key = l.costObjectType() != null && l.costObject() != null ? l.costObjectType() + "|" + l.costObject() : l.internalOrder() != null ? "INTERNAL_ORDER|" + l.internalOrder() : null;
            if (key == null) continue;
            if (type != null && !key.startsWith(type + "|")) continue;
            if (costObject != null && !key.endsWith("|" + costObject)) continue;
            long recvVal = l.qtyMilli() <= 0 ? 0 : Math.min(l.value(), Qty.value(l.receivedMilli(), l.unitPrice()));
            long[] g = groups.computeIfAbsent(key + "|" + l.currency(), k -> new long[4]);
            g[0]++; g[1] += l.value(); g[2] += recvVal; g[3] += Math.max(0, l.value() - recvVal);
            if (costObject != null) lines.add(Data.mapOf("po", l.po(), "line", l.line(), "vendor", l.vendor(), "material", l.material(), "serviceType", l.serviceType(), "orderDate", String.valueOf(l.orderDate()), "value", l.value(), "received", recvVal, "open", Math.max(0, l.value() - recvVal), "poStatus", l.poStatus()));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        groups.forEach((k, v) -> { String[] p = k.split("\\|"); rows.add(Data.mapOf("costObjectType", p[0], "costObject", p[1], "currency", p[2], "lines", v[0], "ordered", v[1], "received", v[2], "open", v[3])); });
        rows.sort(Comparator.comparingLong((Map<String, Object> r) -> -Data.lng(r, "ordered")).thenComparing(r -> String.valueOf(r.get("costObject"))));
        Map<String, Object> out = Data.mapOf("rows", rows);
        if (costObject != null) out.put("lines", lines);
        return out;
    }
}
