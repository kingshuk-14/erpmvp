package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Stock transfer order (MM-005, WM-001 routing between warehouses): goods go from a storage location (warehouse) of one plant to a storage location
 * of the same or another plant of the same company in two steps. Ship moves them to the in-transit location of the shipping plant (not available to
 * promise, cannot be issued) and receive books them into the target. Between plants the value travels with the goods, so no accounting entry is
 * created; differences in valuation between the plants are refused (see {@link StockService#receiveTransfer}). A WM-managed shipping
 * location needs the goods staged in its issue bin (pick first); a WM-managed target gets put-away tasks. Batches keep their expiry, serial numbers follow.
 */
@Service
public class TransferOrderService {
    public static final String SOURCE_STO = "MM_STO";
    private final StockService stock;
    private final OrgDirectory org;

    public TransferOrderService(StockService stock, OrgDirectory org) {
        this.stock = stock;
        this.org = org;
    }

    Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String fp = Data.str(d.data(), "fromPlant"), tp = Data.str(d.data(), "toPlant"), fs = Data.str(d.data(), "fromStorageLocation"), ts = Data.str(d.data(), "toStorageLocation");
        if (fp != null && !org.plantExists(fp)) errors.add("Plant " + fp + " does not exist.");
        if (tp != null && !org.plantExists(tp)) errors.add("Plant " + tp + " does not exist.");
        if (fp != null && fp.equals(tp) && fs != null && fs.equals(ts)) errors.add("The shipping and the receiving storage location are the same.");
        for (String s : new String[] {fs, ts}) {
            if (s == null) continue;
            if (s.equals(stock.transitSloc()) || s.equals(stock.qualitySloc()) || s.equals(stock.blockedSloc()))
                errors.add("Storage location " + s + " is reserved (in transit, quality inspection or blocked stock) and cannot be a source or target of a transfer order.");
        }
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            if (!seen.add(m + "|" + Data.str(l, "batch") + "|" + Data.str(l, "serials"))) errors.add("Material " + m + " appears twice on this order (for the same batch).");
            if (Qty.milli(l, "qty") <= 0) errors.add("Material " + m + ": quantity must be greater than zero.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    Doc onTransition(Doc d, String action, Principal by) {
        String fp = Data.str(d.data(), "fromPlant"), tp = Data.str(d.data(), "toPlant"), fs = Data.str(d.data(), "fromStorageLocation"), ts = Data.str(d.data(), "toStorageLocation");
        String src = SOURCE_STO + ":" + d.number();
        Map<String, Object> out = new LinkedHashMap<>(d.data());
        switch (action) {
            case "ship" -> {
                for (Map<String, Object> l : Data.lines(d.data())) stock.ship(Data.str(l, "material"), fp, fs, Qty.milli(l, "qty"), src, by.username(), Tracking.Track.of(l));
                out.put("shippedBy", by.username());
            }
            case "receive" -> {
                if (!by.canAccess(Principal.SCOPE_PLANT, tp)) throw new PlatformException.Forbidden("You have no access to the receiving plant " + tp + ".");
                for (Map<String, Object> l : Data.lines(d.data())) stock.receiveTransfer(Data.str(l, "material"), fp, tp, ts, Qty.milli(l, "qty"), src, by.username(), Tracking.Track.of(l));
                out.put("receivedBy", by.username());
            }
            default -> { }
        }
        return d.withData(out);
    }
}
