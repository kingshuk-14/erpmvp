package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.AwardTerms;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating documents from other documents (requisition or contract to order, order to receipt and invoice) through the DocEngine, as the caller. */
@Service
public class PurchasingFlows {
    private final DocEngine engine;
    private final ContractPricing contracts;
    private final AwardTerms awards;
    private final Clock clock;

    public PurchasingFlows(DocEngine engine, ContractPricing contracts, AwardTerms awards, Clock clock) {
        this.engine = engine;
        this.contracts = contracts;
        this.awards = awards;
        this.clock = clock;
    }

    // ---- conversion: requisition / contract to order ------------------------------------------------------------------------------------------

    public record PoFromPr(String requisition, String vendor, Map<String, Object> prices, String paymentTerms) {}

    /** Creates a draft purchase order from an approved requisition (prices: the line's estimate unless given per line number) and marks the requisition converted. */
    @Transactional
    public Doc createOrderFromRequisition(PoFromPr in, Principal by) {
        Doc pr = engine.get("mm", MmDocTypes.PR, in.requisition(), by);
        if (!"APPROVED".equals(pr.status())) throw new PlatformException.Conflict("Requisition " + pr.number() + " is " + pr.status() + "; only an approved requisition can be converted.");
        if (in.vendor() == null || in.vendor().isBlank()) throw new PlatformException.Invalid("Choose the vendor of the order.");
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(pr.data())) {
            long no = Data.lng(l, "lineNo");
            Object given = in.prices() == null ? null : in.prices().get(String.valueOf(no));
            Object price = given != null ? given : l.get("estimatedPrice");
            if (price == null) { errors.add("Line " + no + ": no price; give a unit price for this line."); continue; }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", l.get("material")); o.put("qty", l.get("qty")); o.put("uom", l.get("uom")); o.put("unitPrice", price);
            if (l.get("requiredDate") != null) o.put("deliveryDate", l.get("requiredDate"));
            for (String k : List.of("costObjectType", "costObject", "wbs", "internalOrder")) if (l.get(k) != null) o.put(k, l.get(k));   // wave W1: the requisition's cost object follows the line into the order, so the commitment does not vanish at conversion
            lines.add(o);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", pr.companyCode()); h.put("plant", Data.str(pr.data(), "plant")); h.put("vendor", in.vendor()); h.put("docDate", LocalDate.now(clock).toString());
        h.put("currency", pr.currency()); h.put("requisition", pr.number());
        if (in.paymentTerms() != null && !in.paymentTerms().isBlank()) h.put("paymentTerms", in.paymentTerms());
        Doc po = engine.create("mm", MmDocTypes.PO, h, lines, by);
        engine.transition("mm", MmDocTypes.PR, pr.number(), "convert", Map.of("po", po.number()), by);
        engine.follow(pr, "MM_PO", po.number(), pr.companyCode(), by.username());
        return po;
    }

    public record PoFromContract(String contract, String plant, List<Map<String, Object>> lines) {}

    /** Draft purchase order priced from an active sourcing contract (SRC-013: no re-keying of the awarded prices). */
    @Transactional
    public Doc createOrderFromContract(PoFromContract in, Principal by) {
        ContractPricing.Contract c = contracts.contract(in.contract()).orElseThrow(() -> new PlatformException.Invalid("Contract " + in.contract() + " does not exist."));
        if (!"ACTIVE".equals(c.status())) throw new PlatformException.Conflict("Contract " + c.number() + " is " + c.status() + ", not ACTIVE.");
        if (in.lines() == null || in.lines().isEmpty()) throw new PlatformException.Invalid("Name at least one material and quantity.");
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : in.lines()) {
            String material = Data.str(l, "material");
            long price = contracts.priceFor(c.number(), c.vendor(), material, today);
            ContractPricing.ContractLine cl = c.lines().stream().filter(x -> x.material().equals(material)).findFirst().orElseThrow();
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", material); o.put("qty", l.get("qty")); o.put("uom", cl.uom()); o.put("unitPrice", price); o.put("contract", c.number());
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", c.companyCode()); h.put("plant", in.plant()); h.put("vendor", c.vendor()); h.put("docDate", today.toString()); h.put("currency", c.currency());
        h.put("note", "From contract " + c.number());
        Doc po = engine.create("mm", MmDocTypes.PO, h, lines, by);
        return po;
    }

    /**
     * Draft purchase order from an awarded sourcing event (SRC-013): vendor, awarded prices and quantities, payment terms and the contract come from the award; the delivery
     * date is today plus the lead time of the winning bid. The plant comes from the event (or the caller when the event has none). Raising a second order from the same
     * award is allowed (call-offs); each is linked to the event.
     */
    @Transactional
    public Doc createOrderFromAward(String event, String plantOverride, Principal by) {
        AwardTerms.Award a = awards.award(event).orElseThrow(() -> new PlatformException.Conflict("Event " + event + " has no award (it must be in status AWARDED)."));
        String plant = a.plant() != null && !a.plant().isBlank() ? a.plant() : plantOverride;
        if (plant == null || plant.isBlank()) throw new PlatformException.Invalid("The event has no plant; name the plant of the order.");
        if (!by.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (AwardTerms.Line l : a.lines()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("material", l.material()); o.put("qty", Qty.of(l.qtyMilli())); o.put("uom", l.uom()); o.put("unitPrice", l.unitPrice());
            o.put("deliveryDate", today.plusDays(a.leadTimeDays()).toString());
            if (a.contract() != null) o.put("contract", a.contract());
            lines.add(o);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", a.companyCode()); h.put("plant", plant); h.put("vendor", a.vendor()); h.put("docDate", today.toString()); h.put("currency", a.currency());
        h.put("note", "From award of " + a.event() + " (bid " + a.bid() + ")");
        if (a.paymentTerms() != null && !a.paymentTerms().isBlank()) h.put("paymentTerms", a.paymentTerms());
        Doc po = engine.create("mm", MmDocTypes.PO, h, lines, by);
        engine.follow(engine.get("src", "RFQ", a.event(), by), "MM_PO", po.number(), a.companyCode(), by.username());
        return po;
    }

    // ---- order to receipt / invoice -------------------------------------------------------------------------------------------------------------

    /** Draft goods receipt for everything still open on a released order (ordered minus received), to be adjusted before posting. */
    @Transactional
    public Doc createReceiptFromOrder(String poNumber, String storageLocation, Principal by) {
        Doc po = engine.get("mm", MmDocTypes.PO, poNumber, by);
        boolean blank = storageLocation == null || storageLocation.isBlank(), stock = false;
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(po.data())) {
            long open = Qty.milli(l, "qty") - Data.lng(l, "receivedMilli");
            if (open <= 0) continue;
            if (!ServiceAccrual.isService(l)) stock = true;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("poLine", Data.lng(l, "lineNo")); o.put("qty", Qty.of(open));
            lines.add(o);
        }
        if (lines.isEmpty()) throw new PlatformException.Conflict("Nothing is open on purchase order " + po.number() + ".");
        if (blank && stock) throw new PlatformException.Invalid("Choose the storage location the goods go to.");   // A-766: optional only when every open line is a service
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", po.companyCode()); h.put("plant", Data.str(po.data(), "plant")); if (!blank) h.put("storageLocation", storageLocation); h.put("po", po.number()); h.put("docDate", LocalDate.now(clock).toString());
        return engine.create("mm", MmDocTypes.GR, h, lines, by);
    }

    /** Draft vendor invoice for everything received and not yet invoiced, at the order price, tax left for the clerk to enter as printed. */
    @Transactional
    public Doc createInvoiceFromOrder(String poNumber, String invoiceNumber, String invoiceDate, Object taxAmount, Principal by) {
        Doc po = engine.get("mm", MmDocTypes.PO, poNumber, by);
        if (invoiceNumber == null || invoiceNumber.isBlank()) throw new PlatformException.Invalid("Enter the vendor's invoice number.");
        List<Map<String, Object>> lines = new ArrayList<>();
        long net = 0;
        for (Map<String, Object> l : Data.lines(po.data())) {
            long open = Data.lng(l, "receivedMilli") - Data.lng(l, "invoicedMilli");
            if (open <= 0) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("poLine", Data.lng(l, "lineNo")); o.put("qty", Qty.of(open)); o.put("unitPrice", l.get("unitPrice"));
            net += Qty.value(open, Data.lng(l, "unitPrice"));
            lines.add(o);
        }
        if (lines.isEmpty()) throw new PlatformException.Conflict("Nothing is received and uninvoiced on purchase order " + po.number() + ".");
        long tax = taxAmount == null || taxAmount.toString().isBlank() ? 0 : Data.lng(Map.of("t", taxAmount), "t");
        if (tax > 0) lines.get(0).put("taxAmount", tax);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", po.companyCode()); h.put("po", po.number()); h.put("vendor", Data.str(po.data(), "vendor")); h.put("invoiceNumber", invoiceNumber);
        h.put("invoiceDate", invoiceDate == null || invoiceDate.isBlank() ? LocalDate.now(clock).toString() : invoiceDate); h.put("docDate", LocalDate.now(clock).toString());
        h.put("currency", Data.str(po.data(), "currency")); h.put("grossAmount", net + tax);
        return engine.create("mm", MmDocTypes.IV, h, lines, by);
    }
}
