package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Explicit write-off of a TDS receivable (TDSWRITEOFF). Never automatic: it is a document that a person with the SEPARATE permission {@code fi.tds.writeoff} posts (manage does not imply it),
 * with a reason and an approver who is a different person from the one who posts it. Posts only through PostingApi (event TDS_RECEIVABLE_WRITEOFF, account keys by determination).
 */
@Service
public class TdsWriteoffService {
    private final RecordStores stores;
    private final PostingApi posting;
    private final ConfigApi config;
    private final TdsReceivableService receivable;
    private final AuditLog audit;
    private final Clock clock;

    public TdsWriteoffService(RecordStores stores, PostingApi posting, ConfigApi config, TdsReceivableService receivable, AuditLog audit, Clock clock) {
        this.stores = stores;
        this.posting = posting;
        this.config = config;
        this.receivable = receivable;
        this.audit = audit;
        this.clock = clock;
    }

    private RecordStore store() { return stores.of("fi"); }

    private Doc entry(Doc w) {
        String n = Data.str(w.data(), "tdsEntry");
        return store().find(FiTds.TDSENTRY, n).orElseThrow(() -> new PlatformException.Invalid("TDS entry " + n + " does not exist."));
    }

    private static long open(Doc entry) { return Data.lng(entry.data(), "deductedMinor") - Data.lng(entry.data(), "writtenOffMinor"); }

    Doc beforeSave(Doc w) {
        List<String> errors = new ArrayList<>();
        Doc e = entry(w);
        if (!FiTds.RECEIVABLE.equals(Data.str(e.data(), "direction"))) errors.add("Only a TDS receivable can be written off.");
        if (!FiTds.S_OPEN.equals(e.status())) errors.add("TDS entry " + e.number() + " is " + e.status() + "; only an OPEN entry can be written off.");
        if (!e.companyCode().equals(w.companyCode())) errors.add("The entry belongs to company code " + e.companyCode() + ".");
        long amount = Data.lng(w.data(), "amountMinor");
        if (amount <= 0 || amount > open(e)) errors.add("The amount must be between 1 and what is still open on the entry (" + open(e) + " minor units).");
        if (!e.currency().equals(w.currency())) errors.add("The currency must be " + e.currency() + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return w;
    }

    Doc post(Doc w, Principal by) {
        String company = w.companyCode();
        if (config.bool(FiTds.CFG_AUTO_WRITEOFF, company))
            throw new PlatformException.Conflict("Setting " + FiTds.CFG_AUTO_WRITEOFF + " is ON. Automatic write-off is not supported and the setting must stay false; a write-off is only ever posted by a person.");
        String approver = Data.str(w.data(), "approvedBy");
        if (approver == null || approver.equalsIgnoreCase(by.username()) || approver.equalsIgnoreCase(w.createdBy()))
            throw new PlatformException.Invalid("The approver must be a person other than the one who prepared and the one who posts this write-off.");
        beforeSave(w);
        Doc e = store().findForUpdate(FiTds.TDSENTRY, Data.str(w.data(), "tdsEntry")).orElseThrow();
        long amount = Data.lng(w.data(), "amountMinor");
        if (amount > open(e) || !FiTds.S_OPEN.equals(e.status())) throw new PlatformException.Conflict("TDS entry " + e.number() + " changed; reload the write-off.");
        Doc code = store().find("ref." + FiTds.TDSCODE, Data.str(e.data(), "tdsCode")).orElseThrow(() -> new PlatformException.Invalid("TDS code " + Data.str(e.data(), "tdsCode") + " does not exist."));
        String key = TdsService.determinationValue(code, FiTds.RECEIVABLE);
        PostingResult r = posting.post(new PostingRequest(FiTds.EVENT_RECEIVABLE_WRITEOFF, company, w.docDate(), w.currency(), "fi", "TDSWRITEOFF", w.number(), null,
                "TDS receivable written off on " + e.number() + ": " + Data.str(w.data(), "reason"), e.number(), Map.of(), List.of(new PostingRequest.Item("AMOUNT", amount, Map.of("taxCode", key), "Write-off of TDS entry " + e.number())), List.of(), by.username()));
        long written = Data.lng(e.data(), "writtenOffMinor") + amount;
        Map<String, Object> m = new LinkedHashMap<>(e.data());
        m.put("writtenOffMinor", written);
        String status = written == Data.lng(e.data(), "deductedMinor") ? FiTds.S_WRITTEN_OFF : e.status();
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        if (!store().update(new Doc(e.id(), e.kind(), e.number(), e.companyCode(), status, e.partnerId(), e.docDate(), e.currency(), e.amount(), m, e.createdBy(), e.createdAt(), by.username(), at, e.version())))
            throw new PlatformException.Conflict("TDS entry " + e.number() + " was changed by someone else; retry.");
        audit.record(AuditEvent.of(by.username(), "fi", "TDS_WRITTEN_OFF", FiTds.TDSENTRY, e.number()).withDetail(amount + " written off by " + w.number() + " (approved by " + approver + "): " + Data.str(w.data(), "reason") + "; FI " + r.documentNumber()));
        return w.put("fiNumber", r.documentNumber());
    }
}
