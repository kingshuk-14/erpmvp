package com.alphaxine.alphavyne.sd.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdPermissions;
import com.alphaxine.alphavyne.sd.internal.service.BillingService;
import com.alphaxine.alphavyne.sd.internal.service.PricingService;
import com.alphaxine.alphavyne.sd.internal.service.SalesOrderService;
import com.alphaxine.alphavyne.sd.internal.service.SdFlows;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sd")
public class SdController {
    public record FromQuotation(String quotation, String storageLocation) {}
    public record FromOrder(String order, String storageLocation, Map<String, Object> quantities) {}
    public record FromDelivery(String delivery, Object taxAmount) {}
    public record FromReturn(String returnDoc, Object taxAmount) {}

    private final SdFlows flows;
    private final PricingService pricing;
    private final SalesOrderService orders;
    private final BillingService billing;
    private final DocEngine engine;

    public SdController(SdFlows flows, PricingService pricing, SalesOrderService orders, BillingService billing, DocEngine engine) {
        this.flows = flows;
        this.pricing = pricing;
        this.orders = orders;
        this.billing = billing;
        this.engine = engine;
    }

    @PostMapping("/orders/from-quotation")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(SdDocTypes.P_FROM)
    public Doc orderFromQuotation(@RequestBody FromQuotation r) { return flows.orderFromQuotation(r.quotation(), r.storageLocation(), CurrentUser.require()); }

    @PostMapping("/deliveries/from-order")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(SdDocTypes.P_FROM)
    public Doc deliveryFromOrder(@RequestBody FromOrder r) { return flows.deliveryFromOrder(r.order(), r.storageLocation(), r.quantities(), CurrentUser.require()); }

    @PostMapping("/billings/from-delivery")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(SdDocTypes.P_FROM)
    public Doc billingFromDelivery(@RequestBody FromDelivery r) { return flows.billingFromDelivery(r.delivery(), r.taxAmount(), CurrentUser.require()); }

    @PostMapping("/credit-memos/from-return")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(SdDocTypes.P_FROM)
    public Doc creditMemoFromReturn(@RequestBody FromReturn r) { return flows.creditMemoFromReturn(r.returnDoc(), r.taxAmount(), CurrentUser.require()); }

    /** Payment status of a billing document (open amount of its customer receivable). */
    @GetMapping("/billings/{number}/payment-status")
    @RequirePermission(SdPermissions.MODULE_ACCESS)
    public Map<String, Object> paymentStatus(@PathVariable("number") String number) { return billing.paymentStatus(engine.get("sd", SdDocTypes.BILLING, number, CurrentUser.require())); }

    @GetMapping("/pricing/simulate")
    @RequirePermission(SdPermissions.PRICE_READ)
    public Map<String, Object> simulate(@RequestParam("material") String material, @RequestParam("customer") String customer, @RequestParam("qty") String qty,
                                        @RequestParam(name = "date", required = false) String date) {
        try { return pricing.simulate(material, customer, qty, date == null || date.isBlank() ? LocalDate.now() : LocalDate.parse(date), null); }
        catch (IllegalArgumentException | java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Check the quantity (at most 3 decimals) and the date (YYYY-MM-DD)."); }
    }

    /** When a quantity can be promised: now, on the date open supply arrives, or when production could make it. */
    @GetMapping("/atp")
    @RequirePermission(SdPermissions.ATP_READ)
    public Map<String, Object> atp(@RequestParam("material") String material, @RequestParam("plant") String plant, @RequestParam("qty") String qty,
                                   @RequestParam(name = "requestedDate", required = false) String requestedDate, @RequestParam(name = "company", required = false) String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        try {
            var r = orders.promise(material, plant, com.alphaxine.alphavyne.platform.common.records.Qty.milli(qty), requestedDate == null || requestedDate.isBlank() ? null : LocalDate.parse(requestedDate), null, company == null || company.isBlank() ? null : company);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", r.status()); out.put("date", r.date() == null ? null : r.date().toString()); out.put("freeNowMilli", r.freeNowMilli()); out.put("source", r.source());
            return out;
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) { throw new PlatformException.Invalid("Check the quantity (at most 3 decimals) and the date (YYYY-MM-DD)."); }
    }

    @GetMapping("/credit/{customer}")
    @RequirePermission(SdPermissions.CREDIT_READ)
    public SalesOrderService.CreditView credit(@PathVariable("customer") String customer, @RequestParam("company") String company) {
        Principal p = CurrentUser.require();
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        return orders.credit(company, customer, 0, null);
    }

    /** Open order backlog: order lines with undelivered or unbilled quantity, within the caller's company and plant scope. */
    @GetMapping("/open-orders")
    @RequirePermission(SdPermissions.OPEN_ORDERS_READ)
    public List<Map<String, Object>> openOrders() {
        Principal p = CurrentUser.require();
        List<Map<String, Object>> out = new ArrayList<>();
        for (String st : new String[] {"OPEN", "PARTIALLY_DELIVERED", "DELIVERED"}) {
            for (Doc o : engine.list("sd", SdDocTypes.ORDER, RecordStore.Query.of(SdDocTypes.ORDER).status(st).limit(500), p)) {
                long toDeliver = 0, toBill = 0;
                for (Map<String, Object> l : Data.lines(o.data())) { toDeliver += Data.lng(l, "qtyMilli") - Data.lng(l, "deliveredMilli"); toBill += Data.lng(l, "deliveredMilli") - Data.lng(l, "billedMilli"); }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("number", o.number()); m.put("status", o.status()); m.put("customer", o.partnerId()); m.put("amount", o.amount()); m.put("currency", o.currency());
                m.put("toDeliverMilli", toDeliver); m.put("toBillMilli", toBill); m.put("creditBlocked", Data.bool(o.data(), "creditBlocked"));
                out.add(m);
            }
        }
        return out;
    }
}
