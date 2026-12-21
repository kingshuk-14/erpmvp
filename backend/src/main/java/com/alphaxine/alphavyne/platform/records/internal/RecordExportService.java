package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.CsvOut;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RecordExportGuard;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** CSV export of a document list (PLATFORM-059): the same rows the list shows the caller (engine.list applies permission and organisation scope), header fields only, formulas neutralised, audited. */
@Service
public class RecordExportService {
    private final DocEngine engine;
    private final ConfigApi config;
    private final AuditLog audit;
    private final List<RecordExportGuard> guards;

    public RecordExportService(DocEngine engine, ConfigApi config, AuditLog audit, List<RecordExportGuard> guards) {
        this.engine = engine; this.config = config; this.audit = audit; this.guards = guards;
    }

    public boolean enabled() { return config.bool(RecordsConfigKeys.EXPORT, "*"); }

    public Map<String, Object> export(String module, String kind, String company, String status, String text, Principal by) { return export(module, kind, company, status, text, "csv", by); }

    /** {@code format} csv (default) or xlsx (Excel; the file comes back base64 in "xlsxBase64"). */
    public Map<String, Object> export(String module, String kind, String company, String status, String text, String format, Principal by) {
        boolean xlsx = "xlsx".equalsIgnoreCase(format);
        if (format != null && !format.isBlank() && !xlsx && !"csv".equalsIgnoreCase(format)) throw new PlatformException.BadRequest("Format must be csv or xlsx.");
        if (!config.bool(RecordsConfigKeys.EXPORT, "*")) throw new PlatformException.Forbidden("List export is switched off (records.export.enabled).");
        DocType t = engine.type(module, kind);
        for (RecordExportGuard g : guards) {
            var why = g.refuse(module, kind, by);
            if (why.isPresent()) throw new PlatformException.Forbidden(why.get());
        }
        long cap = Math.max(1, config.number(RecordsConfigKeys.MAX_ROWS, "*"));
        RecordStore.Query q = RecordStore.Query.of(kind).company(blank(company)).status(blank(status)).text(blank(text)).limit((int) Math.min(cap + 1, 100_000));
        List<Doc> docs = engine.list(module, kind, q, by);
        boolean truncated = docs.size() > cap;
        List<String> header = new ArrayList<>(List.of("number", "status", "companyCode", "docDate", "partnerId", "currency", "amount"));
        for (DocType.Field f : t.fields()) header.add(f.name());
        List<List<Object>> rows = new ArrayList<>();
        for (Doc d : docs.subList(0, (int) Math.min(cap, docs.size()))) {
            List<Object> r = new ArrayList<>(List.of(nz(d.number()), nz(d.status()), nz(d.companyCode()), nz(d.docDate()), nz(d.partnerId()), nz(d.currency()), d.amount()));
            for (DocType.Field f : t.fields()) r.add(d.data().get(f.name()));
            rows.add(r);
        }
        audit.record(AuditEvent.of(by.username(), module, "LIST_EXPORTED", kind, kind).withDetail(rows.size() + " rows" + (truncated ? " (cut at " + cap + ")" : "")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("filename", module + "-" + kind.toLowerCase(java.util.Locale.ROOT) + (xlsx ? ".xlsx" : ".csv"));
        out.put("rows", (long) rows.size());
        out.put("truncated", truncated);
        if (xlsx) out.put("xlsxBase64", java.util.Base64.getEncoder().encodeToString(com.alphaxine.alphavyne.platform.common.records.XlsxOut.write(header, rows)));
        else out.put("csv", CsvOut.write(header, rows));
        return out;
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static Object nz(Object o) { return o == null ? "" : o; }
}
