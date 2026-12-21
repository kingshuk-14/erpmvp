package com.alphaxine.alphavyne.gapa1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.hcm.internal.service.HcmExportGuard;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.CsvOut;
import com.alphaxine.alphavyne.platform.records.api.RecordExportGuard;
import com.alphaxine.alphavyne.platform.records.internal.RecordExportService;
import com.alphaxine.alphavyne.platform.records.internal.RecordsConfigKeys;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** PLATFORM-059: generic list export to CSV: off by default, permission as the list, guards of modules with their own rules, row cap, formula neutralising. Same scenario on PostgreSQL (PostgresGapA1Test). */
public class RecordExportTest {
    public static void scenario(ErpEnv e) {
        var cfg = e.p.config();
        for (var k : new RecordsConfigKeys().keys()) cfg.values.put(k.key(), k.defaultValue());
        RecordExportService svc = new RecordExportService(e.engine, cfg, e.p.audit(), List.of(new HcmExportGuard()));
        String vendor = e.partner("VENDOR");
        assertThrows(PlatformException.Forbidden.class, () -> svc.export("mm", "PO", null, null, null, e.user), "off by default");
        cfg.values.put(RecordsConfigKeys.EXPORT, true);
        Map<String, Object> r = svc.export("mm", "PO", null, null, null, e.user);
        assertTrue(((String) r.get("csv")).startsWith("﻿number,status,companyCode"), "header first, with the byte order mark Excel needs");
        assertEquals("mm-po.csv", r.get("filename"));
        assertThrows(PlatformException.Forbidden.class, () -> svc.export("hcm", "EMPLOYEE", null, null, null, e.user), "HR data goes through the employee report");
        assertThrows(PlatformException.Forbidden.class, () -> svc.export("mm", "PO", null, null, null, new com.alphaxine.alphavyne.platform.security.Principal("u", "nobody", "n", java.util.Set.of(), Map.of())), "no read permission, no export");
        cfg.values.put(RecordsConfigKeys.MAX_ROWS, 1L);
        RecordExportGuard deny = (m, k, p) -> Optional.of("no");
        assertThrows(PlatformException.Forbidden.class, () -> new RecordExportService(e.engine, cfg, e.p.audit(), List.of(deny)).export("mm", "PO", null, null, null, e.user), "any guard may refuse");
        assertEquals("'=cmd", CsvOut.cell("=cmd"), "formulas are neutralised");
    }

    @Test void exportInMemory() { scenario(ErpEnv.inMemory()); }
}
