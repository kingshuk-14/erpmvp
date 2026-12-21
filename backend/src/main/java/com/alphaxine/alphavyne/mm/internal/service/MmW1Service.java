package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Wave W1 purchasing rules: cost objects on requisition lines, order types with a validity and a value limit, and the checks of an invoice against a limit order. Each is behind its own switch (off). */
@Service
public class MmW1Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final ServiceAccrual accrual;

    public MmW1Service(RecordStores stores, ConfigApi config, ServiceAccrual accrual) { this.stores = stores; this.config = config; this.accrual = accrual; }

    RecordStore store() { return stores.of("mm"); }

    public List<String> checkPr(Doc d) { return accrual.validateRequisition(d.companyCode(), Data.lines(d.data())); }

    private Doc type(String code) { return code == null ? null : store().find("ref." + MmW1.PO_TYPE, code).filter(r -> "ACTIVE".equals(r.status())).orElse(null); }

    /** Order type, validity and value limit of an order. */
    public List<String> checkPo(Doc d) {
        List<String> errors = new ArrayList<>();
        String co = d.companyCode(), t = Data.str(d.data(), "poType");
        boolean any = t != null || Data.str(d.data(), "validFrom") != null || Data.str(d.data(), "validTo") != null || d.data().get("valueLimit") != null;
        if (!any) return errors;
        if (!config.bool(MmW1.CFG_PO_TYPES, co)) { errors.add("An order type, validity or value limit needs " + MmW1.CFG_PO_TYPES + "."); return errors; }
        Doc ty = type(t);
        if (t != null && ty == null) { errors.add("Order type " + t + " does not exist or is not active."); return errors; }
        String kind = ty == null ? "STANDARD" : Data.str(ty.data(), "orderKind");
        String from = Data.str(d.data(), "validFrom"), to = Data.str(d.data(), "validTo");
        if ("STANDARD".equals(kind)) { if (from != null || to != null || d.data().get("valueLimit") != null) errors.add("A standard order has no validity and no value limit; use a LIMIT or BLANKET type."); return errors; }
        long limit = d.data().get("valueLimit") == null ? 0 : Data.lng(d.data(), "valueLimit");
        if (from == null || to == null) errors.add("A " + kind + " order needs 'valid from' and 'valid to'.");
        else {
            if (LocalDate.parse(to).isBefore(LocalDate.parse(from))) errors.add("'Valid to' is before 'valid from'.");
            long maxDays = ty.data().get("maxValidityDays") == null ? 0 : Data.lng(ty.data(), "maxValidityDays");
            if (maxDays > 0 && java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)) > maxDays) errors.add("The validity is longer than the " + maxDays + " days allowed for order type " + t + ".");
        }
        if (limit <= 0) errors.add("A " + kind + " order needs a value limit greater than zero.");
        else if (d.amount() > limit) errors.add("The order total " + d.amount() + " exceeds the value limit " + limit + ".");
        return errors;
    }

    /** An invoice against a LIMIT or BLANKET order: dated inside the validity, and the invoices of the order together within the limit. */
    public List<String> checkInvoice(Doc iv) {
        List<String> errors = new ArrayList<>();
        Doc po = store().find(MmDocTypes.PO, Data.str(iv.data(), "po")).orElse(null);
        if (po == null || !config.bool(MmW1.CFG_PO_TYPES, iv.companyCode())) return errors;
        Doc ty = type(Data.str(po.data(), "poType"));
        if (ty == null || "STANDARD".equals(Data.str(ty.data(), "orderKind"))) return errors;
        String from = Data.str(po.data(), "validFrom"), to = Data.str(po.data(), "validTo"), date = Data.str(iv.data(), "docDate");
        if (date != null && from != null && LocalDate.parse(date).isBefore(LocalDate.parse(from))) errors.add("The invoice date is before the order's validity starts (" + from + ").");
        if (date != null && to != null && LocalDate.parse(date).isAfter(LocalDate.parse(to))) errors.add("The invoice date is after the order's validity ended (" + to + ").");
        long limit = po.data().get("valueLimit") == null ? 0 : Data.lng(po.data(), "valueLimit"), sum = net(iv);
        for (Doc o : store().list(RecordStore.Query.of(MmDocTypes.IV).data("po", po.number()).limit(10_000))) if (!o.number().equals(iv.number()) && List.of("DRAFT", "POSTED", "BLOCKED").contains(o.status())) sum += net(o);
        if (limit > 0 && sum > limit) errors.add("The invoices of order " + po.number() + " (" + sum + ") would exceed its value limit " + limit + ".");
        return errors;
    }

    private static long net(Doc iv) {
        long s = 0;
        for (Map<String, Object> l : Data.lines(iv.data())) s += l.get("netAmount") != null ? Data.lng(l, "netAmount") : Qty.value(Qty.milli(l, "qty"), Data.lng(l, "unitPrice"));
        return s;
    }

    /** Orders of a type LIMIT or BLANKET that end within {@code days}, and draft orders older than {@code reminderDays}: for the job. */
    public Map<String, List<Doc>> due(String company, LocalDate today, long days, long reminderDays) {
        List<Doc> ending = new ArrayList<>(), drafts = new ArrayList<>();
        if (days > 0) for (String st : List.of("RELEASED", "PARTIALLY_RECEIVED")) for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).company(company).status(st).limit(20_000))) {
            String to = Data.str(po.data(), "validTo");
            if (to != null && !LocalDate.parse(to).isBefore(today) && !LocalDate.parse(to).isAfter(today.plusDays(days))) ending.add(po);
        }
        if (reminderDays > 0) for (Doc po : store().list(RecordStore.Query.of(MmDocTypes.PO).company(company).status("DRAFT").limit(20_000))) if (po.docDate() != null && po.docDate().plusDays(reminderDays).isBefore(today)) drafts.add(po);
        return Map.of("ending", ending, "drafts", drafts);
    }
}
