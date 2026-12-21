package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Wave B2 billing (SD-055, SD-056): the billing due list (deliveries with goods issued and quantity not yet billed), a collective billing run that creates one invoice per due delivery (a draft; posted only when
 * sd.billing.run_post is on), and the pro forma invoice of a delivery. Reads change nothing. The run uses the same billing documents and checks as a manual invoice, so tax, GST, FX and blocks apply unchanged.
 */
@Service
public class SdB2Billing implements DueList {
    private final RecordStores stores;
    private final ConfigApi config;
    private final SdFlows flows;
    private final DocEngine engine;

    public SdB2Billing(RecordStores stores, ConfigApi config, SdFlows flows, DocEngine engine) { this.stores = stores; this.config = config; this.flows = flows; this.engine = engine; }

    private RecordStore store() { return stores.of("sd"); }

    private static long open(Map<String, Object> dlLine) { return Data.lng(dlLine, "qtyMilli") - Data.lng(dlLine, "billedMilli"); }

    /** Deliveries of a company with something left to bill. A delivery whose order has a billing block is listed as BLOCKED (and is not billed by the run); one that already has an invoice in draft is listed as IN_DRAFT. */
    @Override public Map<String, Object> dueList(String company, LocalDate asOf, String customer) {
        List<Object> rows = new ArrayList<>();
        Map<String, long[]> perCustomer = new java.util.TreeMap<>();
        long total = 0;
        boolean blocksOn = config.bool(SdB2.CFG_BLOCKS, company);
        for (Doc dl : store().list(RecordStore.Query.of(SdDocTypes.DELIVERY).company(company).status("POSTED").limit(50_000))) {
            if (asOf != null && dl.docDate() != null && dl.docDate().isAfter(asOf)) continue;
            Doc so = store().find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null);
            String cust = so == null ? null : so.partnerId();
            if (customer != null && !customer.isBlank() && !customer.equals(cust)) continue;
            long value = 0, lines = 0;
            for (Map<String, Object> l : Data.lines(dl.data())) { long o = open(l); if (o > 0) { value += SdExactPrice.of(l, o); lines++; } }
            if (lines == 0) continue;
            String status = "DUE";
            if (blocksOn && so != null && Data.bool(so.data(), "billingBlockActive")) status = "BLOCKED";
            else if (hasInvoiceInDraft(dl.number())) status = "IN_DRAFT";
            rows.add(Data.mapOf("delivery", dl.number(), "order", so == null ? null : so.number(), "customer", cust, "goodsIssueDate", dl.docDate() == null ? null : dl.docDate().toString(), "currency", dl.currency(), "lines", lines, "openValue", value, "status", status,
                    "blockReason", "BLOCKED".equals(status) ? Data.str(so.data(), "billingBlock") : null));
            if ("DUE".equals(status)) { long[] c = perCustomer.computeIfAbsent(cust + "|" + dl.currency(), k -> new long[2]); c[0]++; c[1] += value; total += value; }
        }
        List<Object> byCustomer = new ArrayList<>();
        perCustomer.forEach((k, v) -> byCustomer.add(Data.mapOf("customer", k.substring(0, k.indexOf('|')), "currency", k.substring(k.indexOf('|') + 1), "deliveries", v[0], "dueValue", v[1])));
        return Data.mapOf("company", company, "asOf", asOf == null ? null : asOf.toString(), "rows", rows, "byCustomer", byCustomer, "dueValueAllCurrencies", total,
                "note", "Open value is quantity not yet billed at the order price, before tax. BLOCKED = the order has a billing block; IN_DRAFT = an invoice for it already exists as a draft. Values are in each delivery's currency; the total adds them as entered.");
    }

    private boolean hasInvoiceInDraft(String delivery) {
        for (Doc b : store().list(RecordStore.Query.of(SdDocTypes.BILLING).status("DRAFT").data("delivery", delivery).limit(5))) return true;
        return false;
    }

    /**
     * The collective billing run. {@code preview} lists what would be billed and creates nothing. Each due delivery is billed on its own, so one that fails (a missing tax code, a block raised meanwhile) is reported and
     * the run goes on; re-running creates nothing twice because billed quantities and drafts are checked.
     */
    public Map<String, Object> run(String company, LocalDate asOf, String customer, boolean preview, Principal by) {
        long max = config.number(SdB2.CFG_RUN_MAX, company);
        if (max <= 0) max = 200;
        boolean post = config.bool(SdB2.CFG_RUN_POST, company);
        List<Object> results = new ArrayList<>();
        long created = 0, posted = 0, failed = 0, skipped = 0;
        @SuppressWarnings("unchecked") List<Map<String, Object>> due = (List<Map<String, Object>>) (List<?>) dueList(company, asOf, customer).get("rows");
        for (Map<String, Object> r : due) {
            String dl = String.valueOf(r.get("delivery")), status = String.valueOf(r.get("status"));
            if (!"DUE".equals(status)) { skipped++; results.add(Data.mapOf("delivery", dl, "result", "SKIPPED", "reason", status)); continue; }
            if (created + failed >= max) { skipped++; results.add(Data.mapOf("delivery", dl, "result", "SKIPPED", "reason", "run limit " + max + " reached")); continue; }
            if (preview) { created++; results.add(Data.mapOf("delivery", dl, "result", "WOULD_BILL", "value", r.get("openValue"))); continue; }
            try {
                Doc b = flows.billingFromDelivery(dl, null, by);
                created++;
                String res = "DRAFT";
                if (post) { b = engine.transition("sd", SdDocTypes.BILLING, b.number(), "post", Map.of(), by); posted++; res = b.status(); }
                results.add(Data.mapOf("delivery", dl, "result", res, "billing", b.number(), "value", r.get("openValue")));
            } catch (RuntimeException e) {
                failed++; results.add(Data.mapOf("delivery", dl, "result", "FAILED", "reason", e.getMessage()));
            }
        }
        return Data.mapOf("company", company, "preview", preview, "created", created, "posted", posted, "failed", failed, "skipped", skipped, "posting", post ? "on: the run posts the invoices it creates" : "off: the invoices are drafts for a person to post", "results", results);
    }

    /** What invoicing the delivery now would print: its not yet billed lines at the order price, before tax. Nothing is created. */
    public Map<String, Object> proForma(String delivery) {
        Doc dl = store().find(SdDocTypes.DELIVERY, delivery).orElseThrow(() -> new PlatformException.NotFound("Delivery " + delivery + " does not exist."));
        if (!"POSTED".equals(dl.status())) throw new PlatformException.Invalid("Delivery " + delivery + " is " + dl.status() + "; a pro forma is made from a delivery with goods issue posted.");
        Doc so = store().find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null);
        List<Object> lines = new ArrayList<>();
        long net = 0;
        for (Map<String, Object> l : Data.lines(dl.data())) {
            long o = open(l);
            if (o <= 0) continue;
            long price = Data.lng(l, "unitPrice"), value = SdExactPrice.of(l, o);
            lines.add(Data.mapOf("line", Data.lng(l, "lineNo"), "material", l.get("material"), "uom", l.get("uom"), "qtyMilli", o, "unitPrice", price, "net", value));
            net += value;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("delivery", delivery); out.put("order", so == null ? null : so.number()); out.put("customer", so == null ? null : so.partnerId()); out.put("currency", dl.currency()); out.put("goodsIssueDate", dl.docDate() == null ? null : dl.docDate().toString());
        out.put("lines", lines); out.put("net", net);
        out.put("billingBlock", so != null && Data.bool(so.data(), "billingBlockActive") ? Data.str(so.data(), "billingBlock") : null);
        out.put("note", "PRO FORMA - not an invoice and not posted. Tax is worked out when the invoice is created.");
        return out;
    }

    @SuppressWarnings("unchecked")
    public byte[] proFormaPdf(Map<String, Object> p, String name, String footer) {
        TablePdf pdf = new TablePdf(name, "PRO FORMA INVOICE (not an invoice)", "Delivery " + p.get("delivery") + "  |  order " + p.get("order") + "  |  customer " + p.get("customer") + "  |  " + p.get("currency"), footer);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> l : (List<Map<String, Object>>) p.get("lines"))
            rows.add(List.of(String.valueOf(l.get("line")), String.valueOf(l.get("material")), String.valueOf(l.get("uom")), Qty.text(((Number) l.get("qtyMilli")).longValue()), m(l.get("unitPrice")), m(l.get("net"))));
        rows.add(List.of("", "Net total", "", "", "", m(p.get("net"))));
        pdf.table(List.of("Line", "Material", "Unit", "Quantity", "Unit price", "Net"), new double[] {1, 4, 1, 2, 2, 2}, new boolean[] {false, false, false, true, true, true}, rows);
        pdf.note((String) p.get("note"));
        return pdf.build();
    }

    private static String m(Object v) { return IndianMoney.group(v instanceof Number n ? n.longValue() : 0, 2); }
}
