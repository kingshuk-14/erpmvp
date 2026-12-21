package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Material movements: goods issue to a cost object, inventory count / initial stock, transfer between storage locations. Corrections are counter-movements. */
@Service
public class MovementService {
    public static final String SOURCE_MOVE = "MM_MOVE";
    private final StockService stock;
    private final PostingApi posting;
    private final ReservationService reservations;

    private final java.util.List<com.alphaxine.alphavyne.mm.api.CostObjectBooking> bookings;

    public MovementService(StockService stock, PostingApi posting, ReservationService reservations) { this(stock, posting, reservations, java.util.List.of()); }

    @org.springframework.beans.factory.annotation.Autowired
    public MovementService(StockService stock, PostingApi posting, ReservationService reservations, java.util.List<com.alphaxine.alphavyne.mm.api.CostObjectBooking> bookings) {
        this.bookings = bookings;
        this.stock = stock;
        this.posting = posting;
        this.reservations = reservations;
    }

    /** The same service with cost-object bookings (a test or a composition that is not wired by Spring). */
    public MovementService withBookings(java.util.List<com.alphaxine.alphavyne.mm.api.CostObjectBooking> b) { return new MovementService(stock, posting, reservations, b); }

    Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String type = Data.str(d.data(), "movementType");
        if (type.equals("TRANSFER_SLOC")) {
            String to = Data.str(d.data(), "toStorageLocation");
            if (to == null || to.isBlank()) errors.add("A transfer needs the target storage location.");
            else if (to.equals(Data.str(d.data(), "storageLocation"))) errors.add("From and to storage location are the same.");
        }
        String resv = Data.str(d.data(), "reservation");
        Map<String, Object> header = new LinkedHashMap<>(d.data());
        if (resv != null && !type.equals("ISSUE_COST_OBJECT")) errors.add("A reservation can only be named on a goods issue.");
        if (resv != null && type.equals("ISSUE_COST_OBJECT")) {
            var r = reservations.store().find(com.alphaxine.alphavyne.mm.api.MmDocTypes.RESV, resv);
            if (r.isPresent() && Data.str(header, "costObject") == null) header.put("costObject", Data.str(r.get().data(), "costObject"));
            if (r.isPresent() && Data.str(header, "costObjectType") == null && Data.str(r.get().data(), "costObjectType") != null) header.put("costObjectType", Data.str(r.get().data(), "costObjectType"));
            if (r.isPresent() && Data.str(header, "wbs") == null && Data.str(r.get().data(), "wbs") != null) header.put("wbs", Data.str(r.get().data(), "wbs"));
        }
        if (type.equals("ISSUE_COST_OBJECT") && Data.str(header, "costObject") == null) errors.add("A goods issue needs the cost object it is charged to.");
        String objType = Data.str(header, "costObjectType");
        if (type.equals("ISSUE_COST_OBJECT") && objType != null && errors.isEmpty()) {
            try { bookings.stream().filter(b -> b.type().equals(objType)).findFirst().ifPresent(b -> b.precheck(d.companyCode(), Data.str(header, "costObject"), Data.str(header, "wbs"))); }
            catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            if (!seen.add(m + "|" + Data.str(l, "batch") + "|" + Data.str(l, "serials"))) errors.add("Material " + m + " appears twice on this document (for the same batch).");
            if (resv != null && type.equals("ISSUE_COST_OBJECT") && errors.isEmpty()) {
                try { reservations.checkIssue(resv, Data.str(d.data(), "plant"), Data.str(header, "costObject"), m, Qty.milli(l, "qty"), d.companyCode()); }
                catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
            }
            long q = Qty.milli(l, "qty");
            if (type.equals("STOCK_ADJUSTMENT") || type.equals("INITIAL_STOCK") ? q < 0 : q <= 0) errors.add("Material " + m + ": quantity must be " + (type.equals("STOCK_ADJUSTMENT") || type.equals("INITIAL_STOCK") ? "zero or more." : "greater than zero."));
            if (type.equals("INITIAL_STOCK") && (l.get("unitPrice") == null || Data.lng(l, "unitPrice") <= 0)) errors.add("Material " + m + ": initial stock needs a unit value.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withData(header);
    }

    Doc onTransition(Doc d, String action, Principal by) {
        if (!action.equals("post")) return d;
        String type = Data.str(d.data(), "movementType"), plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        String src = SOURCE_MOVE + ":" + d.number();
        Map<String, Long> value = new LinkedHashMap<>(), gain = new LinkedHashMap<>(), loss = new LinkedHashMap<>(), issuedByMaterial = new LinkedHashMap<>();
        String resv = Data.str(d.data(), "reservation");
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            long q = Qty.milli(l, "qty");
            long price = l.get("unitPrice") == null ? 0 : Data.lng(l, "unitPrice");
            var track = Tracking.Track.of(l);
            switch (type) {
                case "ISSUE_COST_OBJECT" -> { var r = stock.issueInternal(m, plant, sloc, q, src, by.username(), track, resv); value.merge(r.valuationClass(), r.inventoryValue(), Long::sum); issuedByMaterial.merge(m, q, Long::sum); }
                case "STOCK_ADJUSTMENT", "INITIAL_STOCK" -> {
                    var r = stock.adjust(m, plant, sloc, q, price, type.equals("INITIAL_STOCK"), src, by.username(), track);
                    if (r.inventoryValue() > 0) gain.merge(r.valuationClass(), r.inventoryValue(), Long::sum); else loss.merge(r.valuationClass(), -r.inventoryValue(), Long::sum);
                }
                case "TRANSFER_SLOC" -> stock.transfer(m, plant, sloc, Data.str(d.data(), "toStorageLocation"), q, src, by.username(), track);
                default -> throw new PlatformException.Invalid("Unknown movement type " + type + ".");
            }
        }
        if (resv != null) reservations.consume(resv, issuedByMaterial, d.number(), by.username());
        Map<String, Object> out = new LinkedHashMap<>(d.data());
        PostingResult r = null;
        if (!value.isEmpty()) {
            List<PostingRequest.Item> items = new ArrayList<>();
            value.forEach((c, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", c), "Issue to " + Data.str(d.data(), "costObject"))); });
            if (!items.isEmpty()) r = posting.post(request("PRODUCTION_ORDER".equals(Data.str(d.data(), "costObjectType")) ? BusinessEvents.GI_PRODUCTION : BusinessEvents.GI_COST_OBJECT, d, date, "Goods issue " + d.number() + " to " + Data.str(d.data(), "costObject"), items, by));
        } else if (!gain.isEmpty() || !loss.isEmpty()) {
            List<PostingRequest.Item> items = new ArrayList<>();
            gain.forEach((c, v) -> items.add(new PostingRequest.Item("GAIN", v, Map.of("materialGroup", c), "Quantity gain")));
            loss.forEach((c, v) -> items.add(new PostingRequest.Item("LOSS", v, Map.of("materialGroup", c), "Quantity loss")));
            r = posting.post(request(BusinessEvents.INVENTORY_ADJUSTMENT, d, date, (type.equals("INITIAL_STOCK") ? "Initial stock " : "Inventory difference ") + d.number(), items, by));
        }
        if (r != null) { out.put("fiDocument", r.documentId()); out.put("fiNumber", r.documentNumber()); }
        // actual cost on the cost object (MM-014): the owner of the cost object type books it; an issue to a type nobody books stays an accounting posting only
        String objType = Data.str(d.data(), "costObjectType");
        if (type.equals("ISSUE_COST_OBJECT") && objType != null && !value.isEmpty()) {
            long total = value.values().stream().mapToLong(Long::longValue).sum();
            var booker = bookings.stream().filter(b -> b.type().equals(objType)).findFirst();
            if (total > 0 && booker.isPresent()) {
                booker.get().book(new com.alphaxine.alphavyne.mm.api.CostObjectBooking.Booking(d.companyCode(), date, Data.str(d.data(), "currency"), Data.str(d.data(), "costObject"), Data.str(d.data(), "wbs"), total, d.number(), "Goods issue " + d.number()), by);
                out.put("costBooked", total); out.put("costBookedTo", objType + " " + Data.str(d.data(), "costObject"));
            }
        }
        return d.withData(out);
    }

    private PostingRequest request(String event, Doc d, LocalDate date, String text, List<PostingRequest.Item> items, Principal by) {
        // A-1300: an issue to a cost object carries it as ledger dimensions (ignored while fi.ledger.dimensions.enabled is off)
        com.alphaxine.alphavyne.fi.api.LineDimensions ld = BusinessEvents.GI_COST_OBJECT.equals(event) ? ServiceAccrual.costObjectDimensions(Data.str(d.data(), "costObjectType"), Data.str(d.data(), "costObject"), Data.str(d.data(), "wbs")) : null;
        return new PostingRequest(event, d.companyCode(), date, Data.str(d.data(), "currency"), "mm", SOURCE_MOVE, d.number(), null, text, null, Map.of(), items, List.of(), by.username()).withLedgerDimensions(ld);
    }
}
