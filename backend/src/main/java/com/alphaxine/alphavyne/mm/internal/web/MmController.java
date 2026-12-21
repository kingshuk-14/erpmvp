package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmPermissions;
import com.alphaxine.alphavyne.mm.internal.service.InventoryInsights;
import com.alphaxine.alphavyne.mm.internal.service.InvoiceService;
import com.alphaxine.alphavyne.mm.internal.service.ReservationService;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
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
@RequestMapping("/api/mm")
public class MmController {
    public record FromRequisition(String requisition, String vendor, Map<String, Object> prices, String paymentTerms) {}
    public record FromAward(String event, String plant) {}

    public record FromContract(String contract, String plant, List<Map<String, Object>> lines) {}
    public record ReorderRequest(String plant, List<String> materials) {}
    public record ReceiptFromOrder(String po, String storageLocation) {}
    public record InvoiceFromOrder(String po, String invoiceNumber, String invoiceDate, Object taxAmount) {}

    private final StockService stock;
    private final InvoiceService invoices;
    private final PurchasingFlows flows;
    private final DocEngine engine;
    private final InventoryInsights insights;
    private final ReservationService reservations;

    public MmController(StockService stock, InvoiceService invoices, PurchasingFlows flows, DocEngine engine, InventoryInsights insights, ReservationService reservations) {
        this.insights = insights;
        this.reservations = reservations;
        this.stock = stock;
        this.invoices = invoices;
        this.flows = flows;
        this.engine = engine;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    /** Stock and valuation per material, plant and storage location; plants outside the caller's scope are left out. */
    @GetMapping("/stock")
    @RequirePermission(MmPermissions.STOCK_READ)
    public List<StockService.StockRow> stock(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "plant", required = false) String plant) {
        Principal p = CurrentUser.require();
        return stock.overview(blank(material), blank(plant)).stream().filter(r -> p.canAccess(Principal.SCOPE_PLANT, r.plant())).toList();
    }

    /** Material document history (every stock movement), newest first. */
    @GetMapping("/matdocs")
    @RequirePermission(MmPermissions.MATDOC_READ)
    public List<Doc> history(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "plant", required = false) String plant,
                             @RequestParam(name = "limit", required = false, defaultValue = "50") int limit) {
        Principal p = CurrentUser.require();
        return stock.history(blank(material), blank(plant), Math.min(Math.max(limit, 1), 200)).stream().filter(d -> p.canAccess(Principal.SCOPE_PLANT, String.valueOf(d.data().get("plant")))).toList();
    }

    /** Three-way match of an invoice against the order and receipts (fresh for draft and blocked invoices, as stored for posted ones). */
    @GetMapping("/invoices/{number}/match")
    @RequirePermission(MmPermissions.MATCH_READ)
    public Map<String, Object> match(@PathVariable("number") String number) {
        Doc iv = engine.get("mm", MmDocTypes.IV, number, CurrentUser.require());
        return invoices.view(iv);
    }

    /**
     * Invoice review queue (FI-002): every draft and blocked vendor invoice the caller may see with its current three-way match, oldest first. Read-only; the actions (post, block,
     * release, reject) are the document's own transitions and keep their permissions and approval chain.
     */
    @GetMapping("/invoice-review")
    @RequirePermission(MmPermissions.MATCH_READ)
    public Map<String, Object> invoiceReview(@RequestParam(name = "company", required = false) String company) {
        Principal p = CurrentUser.require();
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        long blocked = 0, clean = 0, different = 0, broken = 0, blockedGross = 0;
        for (String st : List.of("BLOCKED", "DRAFT")) {
            for (Doc iv : engine.list("mm", MmDocTypes.IV, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.IV).status(st).limit(500), p)) {
                if (company != null && !company.isBlank() && !company.equals(iv.companyCode())) continue;
                Map<String, Object> r = invoices.reviewRow(iv);
                rows.add(r);
                if ("BLOCKED".equals(st)) { blocked++; blockedGross += iv.amount(); }
                if (r.get("error") != null) broken++; else if (Boolean.TRUE.equals(r.get("clean"))) clean++; else different++;
            }
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("rows", rows); out.put("blocked", blocked); out.put("blockedGross", blockedGross); out.put("clean", clean); out.put("withDifferences", different); out.put("cannotMatch", broken);
        out.put("note", "A review queue: nothing is posted here. Post, block, release and reject are the invoice's own actions and keep their permissions and approval chain. OCR capture is not part of the product (A-407).");
        return out;
    }

    @PostMapping("/orders/from-requisition")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmPermissions.CREATE_FROM)
    public Doc fromRequisition(@RequestBody FromRequisition r) {
        return flows.createOrderFromRequisition(new PurchasingFlows.PoFromPr(r.requisition(), r.vendor(), r.prices(), r.paymentTerms()), CurrentUser.require());
    }

    @PostMapping("/orders/from-contract")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmPermissions.CREATE_FROM)
    public Doc fromContract(@RequestBody FromContract r) {
        Principal p = CurrentUser.require();
        if (r.plant() == null || !p.canAccess(Principal.SCOPE_PLANT, r.plant())) throw new PlatformException.Forbidden("You have no access to plant " + r.plant() + ".");
        return flows.createOrderFromContract(new PurchasingFlows.PoFromContract(r.contract(), r.plant(), r.lines()), p);
    }

    @PostMapping("/orders/from-award")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmPermissions.CREATE_FROM)
    public Doc fromAward(@RequestBody FromAward r) { return flows.createOrderFromAward(r.event(), r.plant(), CurrentUser.require()); }

    @PostMapping("/receipts/from-order")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmPermissions.CREATE_FROM)
    public Doc receipt(@RequestBody ReceiptFromOrder r) { return flows.createReceiptFromOrder(r.po(), r.storageLocation(), CurrentUser.require()); }

    @PostMapping("/invoices/from-order")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmPermissions.CREATE_FROM)
    public Doc invoice(@RequestBody InvoiceFromOrder r) { return flows.createInvoiceFromOrder(r.po(), r.invoiceNumber(), r.invoiceDate(), r.taxAmount(), CurrentUser.require()); }

    /** Materials at or below their reorder point, with the position that led to it. */
    @GetMapping("/reorder")
    @RequirePermission(MmPermissions.STOCK_READ)
    public List<Map<String, Object>> reorder(@RequestParam(name = "plant", required = false) String plant) { return insights.reorder(blank(plant), CurrentUser.require()); }

    /** Draft purchase requisitions for the reorder proposals (one per company and plant). */
    @PostMapping("/reorder/requisitions")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission("mm.pr.create")
    public List<Doc> reorderRequisitions(@RequestBody ReorderRequest r) { return insights.createRequisitions(blank(r.plant()), r.materials(), CurrentUser.require()); }

    @GetMapping("/ageing")
    @RequirePermission(MmPermissions.STOCK_READ)
    public Map<String, Object> ageing(@RequestParam(name = "plant", required = false) String plant) { return insights.ageing(blank(plant), CurrentUser.require()); }

    @GetMapping("/expiry")
    @RequirePermission(MmPermissions.STOCK_READ)
    public List<Map<String, Object>> expiry(@RequestParam(name = "plant", required = false) String plant, @RequestParam(name = "days", required = false) Long days) { return insights.expiring(blank(plant), days, CurrentUser.require()); }

    /** Batches with their stock. */
    @GetMapping("/batches")
    @RequirePermission(MmPermissions.STOCK_READ)
    public List<Map<String, Object>> batches(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "plant", required = false) String plant) {
        return insights.batches(blank(material), blank(plant), CurrentUser.require());
    }

    /** Serial numbers with their status and location. */
    @GetMapping("/serials")
    @RequirePermission(MmPermissions.STOCK_READ)
    public List<Map<String, Object>> serials(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "status", required = false) String status) {
        return insights.serials(blank(material), blank(status), CurrentUser.require());
    }

    @GetMapping("/trace")
    @RequirePermission(MmPermissions.MATDOC_READ)
    public Map<String, Object> trace(@RequestParam(name = "material") String material, @RequestParam(name = "batch", required = false) String batch, @RequestParam(name = "serial", required = false) String serial) {
        return insights.trace(blank(material), blank(batch), blank(serial), CurrentUser.require());
    }

    /** Open reservations and whether the stock covers them. */
    @GetMapping("/reservations/open")
    @RequirePermission("mm.resv.read")
    public List<Map<String, Object>> openReservations(@RequestParam(name = "plant", required = false) String plant, @RequestParam(name = "material", required = false) String material) {
        Principal p = CurrentUser.require();
        return reservations.open(blank(plant), blank(material)).stream().filter(r -> p.canAccess(Principal.SCOPE_PLANT, String.valueOf(r.get("plant")))).toList();
    }
}
