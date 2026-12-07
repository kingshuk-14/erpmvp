package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdPermissions;
import com.alphaxine.alphavyne.sd.internal.service.PricingService;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools of Sales: read-only, run as the asking user (company and plant scope, document permissions). */
public final class SdAiTools {
    private SdAiTools() {}

    private static String s(Map<String, Object> a, String k) { return a.get(k) instanceof String v && !v.isBlank() ? v.trim() : null; }

    @Component
    public static class SearchOrders implements AiTool {
        private final DocEngine engine;
        public SearchOrders(DocEngine engine) { this.engine = engine; }
        @Override public String name() { return "sd.search_sales_orders"; }
        @Override public String description() { return "Search sales orders by status, customer number or text; returns number, customer, status, amount, delivery and billing progress and any credit block."; }
        @Override public String requiredPermission() { return "sd.order.read"; }
        @Override public List<Param> parameters() { return List.of(new Param("status", "string", "DRAFT, OPEN, PARTIALLY_DELIVERED, DELIVERED, CLOSED or CANCELLED", false), new Param("customer", "string", "Customer business partner number", false), new Param("text", "string", "Free text", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            RecordStore.Query q = RecordStore.Query.of(SdDocTypes.ORDER).limit(25);
            if (s(args, "status") != null) q = q.status(s(args, "status").toUpperCase());
            if (s(args, "customer") != null) q = q.partner(s(args, "customer"));
            if (s(args, "text") != null) q = q.text(s(args, "text"));
            List<Object> rows = new ArrayList<>();
            for (Doc d : engine.list("sd", SdDocTypes.ORDER, q, caller)) {
                long ordered = 0, delivered = 0, billed = 0;
                for (Map<String, Object> l : Data.lines(d.data())) { ordered += Data.lng(l, "qtyMilli"); delivered += Data.lng(l, "deliveredMilli"); billed += Data.lng(l, "billedMilli"); }
                rows.add(Data.mapOf("number", d.number(), "customer", d.partnerId(), "status", d.status(), "amount", d.amount(), "currency", d.currency(), "ordered", Qty.text(ordered), "delivered", Qty.text(delivered), "billed", Qty.text(billed),
                        "creditBlocked", Data.bool(d.data(), "creditBlocked")));
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("orders", (long) rows.size()); out.put("rows", rows);
            return out;
        }
    }

    @Component
    public static class SimulatePrice implements AiTool {
        private final PricingService pricing;
        public SimulatePrice(PricingService pricing) { this.pricing = pricing; }
        @Override public String name() { return "sd.simulate_price"; }
        @Override public String description() { return "Show how the pricing conditions price a material for a customer and quantity: list price, each discount or surcharge step, net unit price and line value."; }
        @Override public String requiredPermission() { return SdPermissions.PRICE_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", true), new Param("customer", "string", "Customer number", true), new Param("qty", "string", "Quantity", true)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            if (s(args, "material") == null || s(args, "customer") == null || args.get("qty") == null) return Map.of("error", "Give material, customer and quantity.");
            try { return pricing.simulate(s(args, "material"), s(args, "customer"), args.get("qty"), LocalDate.now(), null); }
            catch (PlatformException.Invalid e) { return Map.of("error", e.getMessage()); }
        }
    }

    @Component
    public static class CreditExposure implements AiTool {
        private final SalesOrderService orders;
        public CreditExposure(SalesOrderService orders) { this.orders = orders; }
        @Override public String name() { return "sd.get_credit_exposure"; }
        @Override public String description() { return "A customer's credit exposure: open receivables, open orders not yet billed, the credit limit and check mode."; }
        @Override public String requiredPermission() { return SdPermissions.CREDIT_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("customer", "string", "Customer number", true), new Param("companyCode", "string", "Company code", true)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            String c = s(args, "customer"), cc = s(args, "companyCode");
            if (c == null || cc == null) return Map.of("error", "Give the customer and the company code.");
            if (!caller.canAccess(Principal.SCOPE_COMPANY_CODE, cc)) throw new PlatformException.Forbidden("You have no access to company code " + cc + ".");
            SalesOrderService.CreditView v = orders.credit(cc, c, 0, null);
            return Data.mapOf("customer", v.customer(), "hasProfile", v.profile(), "limit", v.limit(), "mode", v.mode() == null ? "" : v.mode(), "onHold", v.hold(), "openReceivables", v.receivables(), "openOrders", v.openOrders(), "exposure", v.exposure());
        }
    }
}
