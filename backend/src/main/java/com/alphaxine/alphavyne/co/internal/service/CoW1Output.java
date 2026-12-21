package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Wave 1 printable and downloadable Controlling output: the FI-CO reconciliation as a CSV file (CO-003) and the printable cost estimate (CO-079). Read only. */
@Service
public class CoW1Output {
    private final ReconciliationService recon;
    private final RecordStores stores;

    public CoW1Output(ReconciliationService recon, RecordStores stores) { this.recon = recon; this.stores = stores; }

    /** The CSV text of a cell: quotes doubled, and a leading formula character neutralised so a spreadsheet does not run it. */
    public static String cellForTest(Object o) { return cell(o); }

    static String cell(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 && !s.matches("-?[0-9]+")) s = "'" + s;
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    /** One row per account and month with the ledger amount, the Controlling amount and the difference; unmapped cost elements follow as their own rows. Amounts in minor units. */
    @SuppressWarnings("unchecked")
    public String reconciliationCsv(String company, LocalDate from, LocalDate to) {
        Map<String, Object> r = recon.reconcile(company, from, to);
        StringBuilder sb = new StringBuilder("account,name,period,ledger,controlling,difference,status\n");
        for (Map<String, Object> a : (List<Map<String, Object>>) r.get("rows")) {
            List<Map<String, Object>> months = (List<Map<String, Object>>) a.get("months");
            if (months == null || months.isEmpty()) sb.append(cell(a.get("account"))).append(',').append(cell(a.get("name"))).append(",,").append(a.get("ledger")).append(',').append(a.get("controlling")).append(',').append(a.get("difference")).append(',').append(cell(a.get("status"))).append('\n');
            else for (Map<String, Object> m : months) sb.append(cell(a.get("account"))).append(',').append(cell(a.get("name"))).append(',').append(cell(m.get("period"))).append(',').append(m.get("ledger")).append(',').append(m.get("controlling")).append(',').append(m.get("difference")).append(',').append(cell(a.get("status"))).append('\n');
        }
        Object un = r.get("unmappedCostElements");
        if (un instanceof List<?> l) for (Object o : l) { Map<String, Object> u = (Map<String, Object>) o; sb.append("UNMAPPED,").append(cell(u.get("costElement"))).append(",,0,").append(u.get("amount")).append(',').append(-Data.lng(u, "amount")).append(",UNMAPPED\n"); }
        return sb.toString();
    }

    /** The calculated cost estimate of a product as a PDF: header, then the components and operations with material and activity cost per unit, then the totals. A draft estimate has nothing to print. */
    @SuppressWarnings("unchecked")
    public byte[] estimatePdf(Doc est, String name, String footer) {
        if (est == null || !CoDocTypes.ESTIMATE.equals(est.kind())) throw new PlatformException.NotFound("There is no such cost estimate.");
        if ("DRAFT".equals(est.status())) throw new PlatformException.Invalid("Calculate the estimate first: a draft has no result to print.");
        Map<String, Object> d = est.data();
        TablePdf pdf = new TablePdf(name, "Cost estimate " + est.number(), "Product " + Data.str(d, "material") + "  |  plant " + Data.str(d, "plant") + "  |  costing date " + Data.str(d, "costingDate") + "  |  status " + est.status() + "  |  amounts per unit, " + est.currency(), footer);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d)) rows.add(List.of(String.valueOf(l.get("kind")), String.valueOf(l.get("item")), l.get("qtyPerUnit") != null ? String.valueOf(l.get("qtyPerUnit")) : l.get("minutesPerUnit") != null ? l.get("minutesPerUnit") + " min" : "",
                String.valueOf(Data.lng(l, "materialCost")), String.valueOf(Data.lng(l, "activityCost"))));
        rows.add(List.of("Total", "", "", String.valueOf(Data.lng(d, "materialUnit")), String.valueOf(Data.lng(d, "activityUnit"))));
        pdf.table(List.of("Kind", "Item", "Quantity or time", "Material (minor units)", "Activity (minor units)"), new double[] {1.5, 3, 2, 2, 2}, new boolean[] {false, false, true, true, true}, rows);
        pdf.note("Total cost per unit " + Data.lng(d, "totalUnit") + " (minor units). Bill of materials " + String.valueOf(d.get("bom")) + (d.get("routing") == null ? "" : ", routing " + d.get("routing")) + ". Management information.");
        return pdf.build();
    }

    public Doc estimate(String number) { return stores.of("co").find(CoDocTypes.ESTIMATE, number).orElseThrow(() -> new PlatformException.NotFound("There is no cost estimate " + number + ".")); }
}
