package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Read-only GST reports from the tax register (A-1303): input tax credit workings (eligible, ineligible, blocked, reversals) and the tax liability register by period. Every register record
 * gives a CLAIM event on its document date and, if the document was cancelled, a REVERSAL event (negative) on the cancellation date, so a period shows what was booked in it and what was undone
 * in it. These are workings for the tax adviser, not a return: nothing here is filed or formatted for a portal (Phase 2).
 */
@Service
public class GstReportService {
    public static final String LABEL = "Workings from the tax register of documents posted with GST determination (approval A-1303). Not a GST return: nothing is prepared or filed (Phase 2, A-701).";
    private final RecordStores stores;

    public GstReportService(RecordStores stores) { this.stores = stores; }

    public record Event(String type, String period, LocalDate date, String direction, String sourceKind, String sourceNumber, String fiNumber, String partner, String hsn, String component, long rateBp,
                        long base, long tax, String itcStatus, String itcReason, boolean reverseCharge, String scope, String placeOfSupply) {}

    List<Event> events(String company, LocalDate from, LocalDate to, String direction) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
        List<Event> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of(FiGst.GSTREG).company(company).limit(1_000_000))) {
            Map<String, Object> m = d.data();
            if (direction != null && !direction.equals(Data.str(m, "direction"))) continue;
            LocalDate date = d.docDate();
            long tax = Data.lng(m, "tax"), base = Data.lng(m, "base");
            if (!date.isBefore(from) && !date.isAfter(to)) out.add(ev("CLAIM", date, 1, d));
            String v = Data.str(m, "voidedOn");
            if (v != null) { LocalDate vd = LocalDate.parse(v); if (!vd.isBefore(from) && !vd.isAfter(to)) out.add(ev("REVERSAL", vd, -1, d)); }
        }
        out.sort(Comparator.comparing(Event::date).thenComparing(Event::sourceNumber).thenComparing(Event::type));
        return out;
    }

    private static Event ev(String type, LocalDate date, int f, Doc d) {
        Map<String, Object> m = d.data();
        String s = Data.str(m, "itcStatus");
        return new Event(type, date.toString().substring(0, 7), date, Data.str(m, "direction"), Data.str(m, "sourceKind"), Data.str(m, "sourceNumber"), Data.str(m, "fiNumber"), d.partnerId(), Data.str(m, "hsn"), Data.str(m, "component"),
                Data.lng(m, "rateBp"), f * Data.lng(m, "base"), f * Data.lng(m, "tax"), s, Data.str(m, "itcReason"), Data.bool(m, "reverseCharge"), Data.str(m, "scope"), Data.str(m, "placeOfSupply"));
    }

    // ---- ITC workings -------------------------------------------------------------------------------------------------------------------------

    public record ItcRow(String status, String component, boolean reverseCharge, long claimed, long reversed, long net) {}

    public record Itc(String companyCode, LocalDate from, LocalDate to, String label, List<ItcRow> rows, Map<String, Long> netByStatus, long netEligible, List<Event> details) {}

    public Itc itc(String company, LocalDate from, LocalDate to) {
        List<Event> ev = events(company, from, to, FiTax.INPUT).stream().filter(e -> e.itcStatus() != null && !e.itcStatus().isEmpty()).toList();
        Map<String, long[]> g = new TreeMap<>();
        for (Event e : ev) {
            long[] a = g.computeIfAbsent(e.itcStatus() + "|" + e.component() + "|" + e.reverseCharge(), k -> new long[2]);
            if (e.type().equals("CLAIM")) a[0] += e.tax(); else a[1] += -e.tax();
        }
        List<ItcRow> rows = new ArrayList<>();
        Map<String, Long> by = new LinkedHashMap<>();
        for (String s : List.of(FiGst.ELIGIBLE, FiGst.INELIGIBLE, FiGst.BLOCKED)) by.put(s, 0L);
        g.forEach((k, a) -> { String[] p = k.split("\\|", -1); rows.add(new ItcRow(p[0], p[1], Boolean.parseBoolean(p[2]), a[0], a[1], a[0] - a[1])); by.merge(p[0], a[0] - a[1], Long::sum); });
        return new Itc(company, from, to, LABEL, rows, by, by.get(FiGst.ELIGIBLE), ev);
    }

    public String itcCsv(Itc r) {
        StringBuilder sb = new StringBuilder("company,from,to,section,status,component,reverse_charge,claimed,reversed,net\n");
        String pre = csv(r.companyCode()) + "," + r.from() + "," + r.to() + ",";
        for (ItcRow x : r.rows()) sb.append(pre).append("SUMMARY,").append(csv(x.status())).append(',').append(csv(x.component())).append(',').append(x.reverseCharge()).append(',').append(x.claimed()).append(',').append(x.reversed()).append(',').append(x.net()).append('\n');
        r.netByStatus().forEach((k, v) -> sb.append(pre).append("TOTAL,").append(csv(k)).append(",,,,,").append(v).append('\n'));
        sb.append("\nevent,date,document_kind,document,fi_document,partner,hsn,component,rate_bp,base,tax,itc_status,reason,reverse_charge\n");
        for (Event e : r.details()) sb.append(e.type()).append(',').append(e.date()).append(',').append(csv(e.sourceKind())).append(',').append(csv(e.sourceNumber())).append(',').append(csv(e.fiNumber())).append(',').append(csv(e.partner())).append(',')
                .append(csv(e.hsn())).append(',').append(csv(e.component())).append(',').append(e.rateBp()).append(',').append(e.base()).append(',').append(e.tax()).append(',').append(csv(e.itcStatus())).append(',').append(csv(e.itcReason())).append(',').append(e.reverseCharge()).append('\n');
        return sb.toString();
    }

    // ---- tax liability register ---------------------------------------------------------------------------------------------------------------

    public record LiabilityRow(String period, String component, long outputTax, long reverseChargeTax, long creditEligible, long netPayable) {}

    public record Liability(String companyCode, LocalDate from, LocalDate to, String label, List<LiabilityRow> rows, long outputTax, long reverseChargeTax, long creditEligible, long netPayable) {}

    /** Per period and component: output tax + tax payable on reverse charge - eligible input tax credit. Credit documents and cancellations reduce the period they happen in. */
    public Liability liability(String company, LocalDate from, LocalDate to) {
        Map<String, long[]> g = new TreeMap<>();
        for (Event e : events(company, from, to, null)) {
            if (e.component() == null || e.component().equals("-")) continue;
            long[] a = g.computeIfAbsent(e.period() + "|" + e.component(), k -> new long[3]);
            if (FiTax.OUTPUT.equals(e.direction())) a[0] += e.tax();
            else {
                if (e.reverseCharge()) a[1] += e.tax();
                if (FiGst.ELIGIBLE.equals(e.itcStatus())) a[2] += e.tax();
            }
        }
        List<LiabilityRow> rows = new ArrayList<>();
        long o = 0, r = 0, c = 0;
        for (Map.Entry<String, long[]> x : g.entrySet()) {
            String[] p = x.getKey().split("\\|", 2);
            long[] a = x.getValue();
            rows.add(new LiabilityRow(p[0], p[1], a[0], a[1], a[2], a[0] + a[1] - a[2]));
            o += a[0]; r += a[1]; c += a[2];
        }
        return new Liability(company, from, to, LABEL, rows, o, r, c, o + r - c);
    }

    public String liabilityCsv(Liability r) {
        StringBuilder sb = new StringBuilder("company,from,to,period,component,output_tax,reverse_charge_tax,eligible_credit,net_payable\n");
        String pre = csv(r.companyCode()) + "," + r.from() + "," + r.to() + ",";
        for (LiabilityRow x : r.rows()) sb.append(pre).append(csv(x.period())).append(',').append(csv(x.component())).append(',').append(x.outputTax()).append(',').append(x.reverseChargeTax()).append(',').append(x.creditEligible()).append(',').append(x.netPayable()).append('\n');
        sb.append(pre).append("TOTAL,,").append(r.outputTax()).append(',').append(r.reverseChargeTax()).append(',').append(r.creditEligible()).append(',').append(r.netPayable()).append('\n');
        return sb.toString();
    }

    private static String csv(String s) { return LedgerDimensionReportService.csv(s); }
}
