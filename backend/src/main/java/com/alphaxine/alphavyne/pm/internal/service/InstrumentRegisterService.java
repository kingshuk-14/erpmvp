package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import com.alphaxine.alphavyne.qm.api.InstrumentRegister;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Calibration state of the instruments in the asset register (PM-005 scheduling, QM-006 synchronisation). An instrument is a piece of equipment flagged
 * {@code calibrationRequired} with an interval in days; Quality writes each calibration result back through {@link #calibrated}. The state is derived on read:
 * NOT_CALIBRATED before the first calibration, OVERDUE after the due date, DUE_SOON within {@code pm.calibration.warn_days} of it, LOCKED_OUT after a failed calibration.
 */
@Service
public class InstrumentRegisterService implements InstrumentRegister {
    private final RecordStores stores;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public InstrumentRegisterService(RecordStores stores, ConfigApi config, AuditLog audit, Clock clock) { this.stores = stores; this.config = config; this.audit = audit; this.clock = clock; }

    private RecordStore store() { return stores.of("pm"); }

    private static LocalDate date(String s) { return s == null ? null : LocalDate.parse(s); }

    Instrument view(Doc eq) {
        boolean req = Data.bool(eq.data(), "calibrationRequired");
        long interval = Data.lng(eq.data(), "calibrationIntervalDays");
        LocalDate last = date(Data.str(eq.data(), "lastCalibratedOn")), next = date(Data.str(eq.data(), "nextCalibrationDue"));
        LocalDate today = LocalDate.now(clock);
        long warn = Math.max(0, config.number(PmModuleConfig.Keys.CAL_WARN, null));
        String state;
        if (!req) state = "NOT_REQUIRED";
        else if (Data.bool(eq.data(), "calibrationLockedOut")) state = "LOCKED_OUT";
        else if (last == null || next == null) state = "NOT_CALIBRATED";
        else if (next.isBefore(today)) state = "OVERDUE";
        else if (!next.minusDays(warn).isAfter(today)) state = "DUE_SOON";
        else state = "VALID";
        return new Instrument(eq.number(), Data.str(eq.data(), "name"), Data.str(eq.data(), "plant"), Data.str(eq.data(), "category"), "ACTIVE".equals(eq.status()), req, interval, last, next,
                Data.str(eq.data(), "calibrationResult"), state, Data.str(eq.data(), "lastCalibrationRecord"));
    }

    @Override public Optional<Instrument> find(String equipment) { return store().find(PmDocTypes.EQUIPMENT, equipment).map(this::view); }

    @Override
    public List<Instrument> instruments() {
        List<Instrument> out = new ArrayList<>();
        for (Doc e : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(100000))) if (Data.bool(e.data(), "calibrationRequired") && "ACTIVE".equals(e.status())) out.add(view(e));
        out.sort(Comparator.comparing((Instrument i) -> i.nextDue() == null ? LocalDate.MIN : i.nextDue()).thenComparing(Instrument::equipment));
        return out;
    }

    @Override
    public void calibrated(String equipment, LocalDate on, LocalDate nextDue, String result, String record, String actor) {
        Doc eq = store().findForUpdate(PmDocTypes.EQUIPMENT, equipment).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>(eq.data());
        long interval = Data.lng(eq.data(), "calibrationIntervalDays");
        m.put("lastCalibratedOn", on.toString()); m.put("nextCalibrationDue", (nextDue != null ? nextDue : on.plusDays(interval)).toString());
        m.put("calibrationResult", result); m.put("calibrationLockedOut", "FAILED".equals(result)); m.put("lastCalibrationRecord", record);
        store().update(new Doc(eq.id(), eq.kind(), eq.number(), eq.companyCode(), eq.status(), eq.partnerId(), eq.docDate(), eq.currency(), eq.amount(), m, eq.createdBy(), eq.createdAt(), actor, Instant.now(clock), eq.version()));
        audit.record(AuditEvent.of(actor, "pm", "EQUIPMENT_CALIBRATED", "PM_EQUIPMENT", equipment).withDetail(result + " on " + on + " (" + record + "), next due " + m.get("nextCalibrationDue")));
    }
}
