package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Supplier claims (QM-003, QM-008): the commercial follow-up of a non-conformance report with a supplier: return to vendor, credit note, replacement or rework at the supplier. A claim is a
 * record of what was asked and what was settled. It does NOT move stock and does NOT post: the return of goods and the credit note stay with Materials Management and Finance (approval A-923);
 * the supplier's reference and the settlement reference are entered by the people who did those steps. Submitting records the claim as submitted; nothing is sent from here (approval A-320).
 */
@Service
public class SupplierClaimService {
    private final RecordStores stores;
    private final Clock clock;

    public SupplierClaimService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private RecordStore store() { return stores.of("qm"); }

    public Doc beforeSave(Doc d) {
        Doc ncr = store().find(QmDocTypes.NCR, Data.str(d.data(), "ncr")).orElseThrow(() -> new PlatformException.Invalid("Non-conformance report " + Data.str(d.data(), "ncr") + " does not exist."));
        List<String> errors = new ArrayList<>();
        String sup = Data.str(d.data(), "supplier"), ncrSup = Data.str(ncr.data(), "supplier");
        if (sup == null) sup = ncrSup;
        if (sup == null) errors.add("Report " + ncr.number() + " names no supplier; a claim goes to the supplier the defect came from.");
        else if (ncrSup != null && !ncrSup.equals(sup)) errors.add("Report " + ncr.number() + " names supplier " + ncrSup + ", not " + sup + ".");
        String type = Data.str(d.data(), "claimType");
        long amount = d.data().get("claimAmount") == null ? 0 : Data.lng(d.data(), "claimAmount");
        if (amount < 0) errors.add("The amount claimed cannot be negative.");
        if ("CREDIT_NOTE".equals(type) && amount <= 0) errors.add("A claim for a credit note states the amount.");
        if (amount > 0 && Data.str(d.data(), "currency") == null) errors.add("Give the currency of the amount claimed.");
        if (("RETURN_TO_VENDOR".equals(type) || "REPLACEMENT".equals(type)) && (d.data().get("quantity") == null || Qty.milli(d.data().get("quantity")) <= 0)) errors.add("A claim to return or replace goods states the quantity.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("supplier", sup);
        if (Data.str(ncr.data(), "lot") != null) m.put("lot", Data.str(ncr.data(), "lot"));
        if (Data.str(ncr.data(), "material") != null) m.put("material", Data.str(ncr.data(), "material"));
        return d.withData(m).withPartner(sup);
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> p, String by) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        for (var e : p.entrySet()) if (e.getValue() != null) m.put(e.getKey(), e.getValue());
        m.put(action + "By", by); m.put(action + "At", Instant.now(clock).toString());
        if ("settle".equals(action) && p.get("settledAmount") != null && Data.lng(p, "settledAmount") < 0) throw new PlatformException.Invalid("The amount settled cannot be negative.");
        return d.withData(m);
    }

    /** Open claims (draft or submitted) of a report, for the report page and the dashboard. */
    public List<Doc> openClaims(String ncr) {
        List<Doc> out = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(QmDocTypes.SUPCLAIM).data("ncr", ncr).limit(1000))) if ("DRAFT".equals(c.status()) || "SUBMITTED".equals(c.status())) out.add(c);
        return out;
    }
}
