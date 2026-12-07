package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.service.InventoryInsights;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools of Materials: all read-only, all run as the asking user (company and plant scope, document permissions). */
public final class MmAiTools {
    private MmAiTools() {}

    private static String s(Map<String, Object> a, String k) { return a.get(k) instanceof String v && !v.isBlank() ? v.trim() : null; }

    @Component
    public static class SearchPurchaseOrders implements AiTool {
        private final DocEngine engine;
        public SearchPurchaseOrders(DocEngine engine) { this.engine = engine; }
        @Override public String name() { return "mm.search_purchase_orders"; }
        @Override public String description() { return "Search purchase orders by status, vendor number or text; returns number, vendor, status, amount and receipt/invoice progress."; }
        @Override public String requiredPermission() { return PO_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("status", "string", "DRAFT, RELEASED, PARTIALLY_RECEIVED, RECEIVED, CLOSED or CANCELLED", false), new Param("vendor", "string", "Vendor business partner number", false), new Param("text", "string", "Free text", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            RecordStore.Query q = RecordStore.Query.of(MmDocTypes.PO).limit(25);
            if (s(args, "status") != null) q = q.status(s(args, "status").toUpperCase());
            if (s(args, "vendor") != null) q = q.partner(s(args, "vendor"));
            if (s(args, "text") != null) q = q.text(s(args, "text"));
            List<Object> rows = new ArrayList<>();
            for (Doc d : engine.list("mm", MmDocTypes.PO, q, caller)) {
                long ordered = 0, received = 0, invoiced = 0;
                for (Map<String, Object> l : Data.lines(d.data())) { ordered += Qty.milli(l, "qty"); received += Data.lng(l, "receivedMilli"); invoiced += Data.lng(l, "invoicedMilli"); }
                rows.add(Data.mapOf("number", d.number(), "vendor", Data.str(d.data(), "vendor"), "status", d.status(), "amount", d.amount(), "currency", d.currency(), "ordered", Qty.text(ordered), "received", Qty.text(received), "invoiced", Qty.text(invoiced)));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("orders", (long) rows.size()); out.put("rows", rows);
            return out;
        }
    }

    static final String PO_READ = "mm.po.read";

    @Component
    public static class ExplainInvoiceException implements AiTool {
        private final DocEngine engine;
        private final InvoiceService invoices;
        public ExplainInvoiceException(DocEngine engine, InvoiceService invoices) { this.engine = engine; this.invoices = invoices; }
        @Override public String name() { return "mm.explain_invoice_exception"; }
        @Override public String description() { return "Explain the three-way match of a vendor invoice: per line the ordered, received and invoiced quantity and price, the differences and which tolerance was exceeded."; }
        @Override public String requiredPermission() { return MmPermissions.MATCH_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("invoice", "string", "Invoice document number, e.g. INV-0000012", true)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            String no = s(args, "invoice");
            if (no == null) return Map.of("error", "Give the invoice document number.");
            Doc iv = engine.get("mm", MmDocTypes.IV, no, caller);
            Map<String, Object> m;
            try { m = invoices.view(iv); } catch (RuntimeException e) { return Map.of("invoice", iv.number(), "status", iv.status(), "error", e.getMessage()); }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("invoice", iv.number()); out.put("status", iv.status()); out.put("po", Data.str(iv.data(), "po")); out.put("clean", m.get("clean")); out.put("exceptions", m.get("exceptions")); out.put("variance", m.get("variance"));
            out.put("tolerances", m.get("tolerances"));
            return out;
        }
    }

    @Component
    public static class GetStock implements AiTool {
        private final StockService stock;
        public GetStock(StockService stock) { this.stock = stock; }
        @Override public String name() { return "mm.get_stock"; }
        @Override public String description() { return "Stock on hand and valuation per material, plant and storage location."; }
        @Override public String requiredPermission() { return MmPermissions.STOCK_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", false), new Param("plant", "string", "Plant", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            List<Object> rows = new ArrayList<>();
            long total = 0;
            for (StockService.StockRow r : stock.overview(s(args, "material"), s(args, "plant"))) {
                if (!caller.canAccess(Principal.SCOPE_PLANT, r.plant())) continue;
                if (rows.size() < 25) rows.add(Data.mapOf("material", r.material(), "plant", r.plant(), "storageLocation", r.storageLocation(), "quantity", Qty.text(r.qtyMilli()), "valuationClass", r.valuationClass(),
                        "priceControl", r.priceControl(), "plantValue", r.valuePlant(), "unitPrice", r.unitPrice()));
                total += r.qtyMilli();
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("rows", rows); out.put("count", (long) rows.size()); out.put("totalQuantity", Qty.text(total));
            return out;
        }
    }

    @Component
    public static class ReorderProposals implements AiTool {
        private final InventoryInsights insights;
        public ReorderProposals(InventoryInsights insights) { this.insights = insights; }
        @Override public String name() { return "mm.reorder_proposals"; }
        @Override public String description() { return "Materials at or below their reorder point with stock, reservations, open orders and requisitions and the suggested order quantity. Read-only: creating requisitions is done by the user in the Reorder screen."; }
        @Override public String requiredPermission() { return MmPermissions.STOCK_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("plant", "string", "Plant", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            List<Map<String, Object>> rows = insights.reorder(s(args, "plant"), caller);
            return Data.mapOf("count", (long) rows.size(), "rows", rows.size() > 25 ? rows.subList(0, 25) : rows);
        }
    }

    @Component
    public static class StockAgeing implements AiTool {
        private final InventoryInsights insights;
        public StockAgeing(InventoryInsights insights) { this.insights = insights; }
        @Override public String name() { return "mm.stock_ageing"; }
        @Override public String description() { return "Stock value by days since the last movement and the stock that is prone to obsolescence."; }
        @Override public String requiredPermission() { return MmPermissions.STOCK_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("plant", "string", "Plant", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            Map<String, Object> a = new LinkedHashMap<>(insights.ageing(s(args, "plant"), caller));
            a.remove("rows");
            return a;
        }
    }

    @Component
    public static class ExpiringBatches implements AiTool {
        private final InventoryInsights insights;
        public ExpiringBatches(InventoryInsights insights) { this.insights = insights; }
        @Override public String name() { return "mm.expiring_batches"; }
        @Override public String description() { return "Batches that have expired or expire within the warning period (default from configuration)."; }
        @Override public String requiredPermission() { return MmPermissions.STOCK_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("plant", "string", "Plant", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            List<Map<String, Object>> rows = insights.expiring(s(args, "plant"), null, caller);
            return Data.mapOf("count", (long) rows.size(), "rows", rows.size() > 25 ? rows.subList(0, 25) : rows);
        }
    }

    @Component
    public static class TraceBatchOrSerial implements AiTool {
        private final InventoryInsights insights;
        public TraceBatchOrSerial(InventoryInsights insights) { this.insights = insights; }
        @Override public String name() { return "mm.trace_batch_or_serial"; }
        @Override public String description() { return "Where a batch or serial number of a material came from (receipt, purchase order, vendor) and every movement since, plus where it is now."; }
        @Override public String requiredPermission() { return MmPermissions.MATDOC_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", true), new Param("batch", "string", "Batch number", false), new Param("serial", "string", "Serial number", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            try { return insights.trace(s(args, "material"), s(args, "batch"), s(args, "serial"), caller); }
            catch (RuntimeException e) { return Map.of("error", String.valueOf(e.getMessage())); }
        }
    }
}
