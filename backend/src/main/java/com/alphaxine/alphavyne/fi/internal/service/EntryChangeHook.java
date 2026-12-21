package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Change of a posted entry's text or reference (FI-029). A posted entry is hash-chained and never edited; the change is a four-eyes document that keeps the old and the new value, and the
 * EFFECTIVE text is the original overlaid by the applied changes in order ({@link #effective}). Behind {@code fi.entrychange.enabled} (default off, creation refused while off).
 */
@Component
public class EntryChangeHook implements DocHook {
    private final ConfigApi config;
    private final RecordStores stores;
    private final LedgerStore ledger;

    public EntryChangeHook(ConfigApi config, RecordStores stores, LedgerStore ledger) { this.config = config; this.stores = stores; this.ledger = ledger; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiB1.ENTRY_CHANGE; }

    /** The applied changes of one entry, oldest first. */
    public List<Doc> applied(String company, String number) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of(FiB1.ENTRY_CHANGE).status("APPLIED").limit(5000)))
            if (company.equals(d.companyCode()) && number.equals(Data.str(d.data(), "entryNumber"))) out.add(d);
        out.sort(java.util.Comparator.comparingLong(Doc::id));
        return out;
    }

    /** The text and reference of an entry as they read now, with the original beside them and the log of changes. */
    public Map<String, Object> effective(String company, String number) {
        JournalEntry e = ledger.findEntry(company, number).orElseThrow(() -> new PlatformException.NotFound("Entry " + number + " not found in company code " + company + "."));
        Map<String, Object> out = new LinkedHashMap<>();
        String narration = e.narration(), reference = e.reference();
        List<Map<String, Object>> log = new ArrayList<>();
        for (Doc d : applied(company, number)) {
            String f = Data.str(d.data(), "field"), v = Data.str(d.data(), "newValue");
            if ("NARRATION".equals(f)) narration = v; else if ("REFERENCE".equals(f)) reference = v;
            log.add(Map.of("change", d.number(), "field", f, "oldValue", String.valueOf(Data.str(d.data(), "oldValue")), "newValue", v, "reason", String.valueOf(Data.str(d.data(), "reason")), "appliedBy", String.valueOf(Data.str(d.data(), "appliedBy"))));
        }
        out.put("entry", number); out.put("narration", narration); out.put("reference", reference);
        out.put("originalNarration", e.narration()); out.put("originalReference", e.reference()); out.put("hash", e.hash());
        out.put("changes", log);
        return out;
    }

    private String current(String company, String number, String field) {
        Map<String, Object> m = effective(company, number);
        return String.valueOf("NARRATION".equals(field) ? m.get("narration") : m.get("reference"));
    }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String co = d.companyCode() != null ? d.companyCode() : Data.str(d.data(), "companyCode");
        if (!config.bool(FiB1.CFG_ENTRY_CHANGE, co)) throw new PlatformException.Invalid("Change of a posted entry is not switched on (fi.entrychange.enabled).");
        String number = Data.str(d.data(), "entryNumber"), field = Data.str(d.data(), "field"), nv = Data.str(d.data(), "newValue");
        List<String> errors = new ArrayList<>();
        List<String> allowed = config.stringList(FiB1.CFG_ENTRY_CHANGE_FIELDS, co);
        if (field != null && !allowed.isEmpty() && !allowed.contains(field)) errors.add("The field " + field + " may not be changed (fi.entrychange.fields).");
        if (ledger.findEntry(co, number == null ? "" : number).isEmpty()) errors.add("Entry " + number + " does not exist in company code " + co + ".");
        if (nv == null || nv.isBlank()) { if ("NARRATION".equals(field)) errors.add("The narration cannot be blank."); }
        if (nv != null && nv.length() > 240) errors.add("The new value is at most 240 characters.");
        if (Data.str(d.data(), "reason") == null || Data.str(d.data(), "reason").isBlank()) errors.add("The reason is required.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("oldValue", current(co, number, field));
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if (!"apply".equals(action)) return d;
        if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who raised a change cannot apply it: a second person must (four eyes).");
        String co = d.companyCode(), number = Data.str(d.data(), "entryNumber"), field = Data.str(d.data(), "field");
        if (!config.bool(FiB1.CFG_ENTRY_CHANGE, co)) throw new PlatformException.Invalid("Change of a posted entry is not switched on (fi.entrychange.enabled).");
        if (!String.valueOf(Data.str(d.data(), "oldValue")).equals(current(co, number, field))) throw new PlatformException.Invalid("The entry has been changed since this request was raised; raise a new one.");
        return d.put("appliedBy", by.username());
    }
}
