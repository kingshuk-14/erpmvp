package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.qm.api.InstrumentRegister;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Calibration of test and measurement instruments (QM-006), synchronised with the PM asset register (PM-005) through {@link InstrumentRegister}. A calibration record lists
 * calibration points with nominal value, permitted deviation, as-found and as-left readings; the result is IN_TOLERANCE (as found within tolerance), ADJUSTED (as found out,
 * as left within) or FAILED (as left out of tolerance, or out and not re-measured). The result and next due date are written to the register. When the instrument was found
 * out of tolerance, every inspection lot with a result recorded on it since the previous calibration is flagged and one non-conformance report is raised listing them.
 * A measurement cannot be recorded on an instrument that failed its calibration, or (config qm.calibration.block_overdue) that is overdue or was never calibrated.
 */
@Service
public class CalibrationService {
    private final RecordStores stores;
    private final InstrumentRegister register;
    private final ConfigApi config;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;

    public CalibrationService(RecordStores stores, InstrumentRegister register, ConfigApi config, NumberingApi numbering, AuditLog audit, Clock clock) {
        this.stores = stores; this.register = register; this.config = config; this.numbering = numbering; this.audit = audit; this.clock = clock;
    }

    private RecordStore store() { return stores.of("qm"); }

    private static boolean within(long nominal, long tol, long v) { return Math.abs(v - nominal) <= tol; }

    public Doc beforeSave(Doc d, String actor) {
        InstrumentRegister.Instrument inst = register.find(Data.str(d.data(), "equipment")).orElseThrow(() -> new PlatformException.Invalid("Equipment " + Data.str(d.data(), "equipment") + " is not in the asset register."));
        List<String> errors = new ArrayList<>();
        if (!inst.calibrationRequired()) errors.add("Equipment " + inst.equipment() + " is not flagged as an instrument that needs calibration (set it on the equipment).");
        if (!inst.active()) errors.add("Equipment " + inst.equipment() + " is out of service.");
        LocalDate on = LocalDate.parse(Data.str(d.data(), "performedOn")), today = LocalDate.now(clock);
        if (on.isAfter(today)) errors.add("The calibration date is in the future.");
        LocalDate next = Data.str(d.data(), "nextDueDate") == null ? on.plusDays(inst.intervalDays()) : LocalDate.parse(Data.str(d.data(), "nextDueDate"));
        if (!next.isAfter(on)) errors.add("The next due date must be after the calibration date.");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("List at least one calibration point.");
        boolean foundOut = false, leftOut = false;
        int i = 0;
        for (Map<String, Object> l : lines) {
            i++;
            long nominal = Qty.milli(l.get("nominal")), tol = Qty.milli(l.get("tolerance")), found = Qty.milli(l.get("asFound"));
            if (tol < 0) errors.add("Point " + i + ": the permitted deviation cannot be negative.");
            boolean foundOk = within(nominal, tol, found);
            boolean hasLeft = l.get("asLeft") != null;
            boolean leftOk = hasLeft ? within(nominal, tol, Qty.milli(l.get("asLeft"))) : foundOk;
            l.put("nominalMilli", nominal); l.put("toleranceMilli", tol); l.put("asFoundMilli", found); if (hasLeft) l.put("asLeftMilli", Qty.milli(l.get("asLeft")));
            l.put("foundWithinTolerance", foundOk); l.put("leftWithinTolerance", leftOk);
            if (!foundOk) foundOut = true;
            if (!leftOk) leftOut = true;
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String result = leftOut ? "FAILED" : foundOut ? "ADJUSTED" : "IN_TOLERANCE";
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("result", result); m.put("nextDue", next.toString()); m.put("previousCalibration", inst.lastCalibratedOn() == null ? null : inst.lastCalibratedOn().toString());
        List<String> affected = new ArrayList<>();
        if (foundOut) {
            String alert = "Instrument " + inst.equipment() + " was out of tolerance as found on " + on + " (calibration " + d.number() + "); results recorded on it since " + (inst.lastCalibratedOn() == null ? "the start" : inst.lastCalibratedOn()) + " need review.";
            for (Doc lot : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
                boolean used = false;
                for (Map<String, Object> l : Data.lines(lot.data())) {
                    if (!inst.equipment().equals(Data.str(l, "instrument")) || Data.str(l, "recordedAt") == null) continue;
                    LocalDate rec = Instant.parse(Data.str(l, "recordedAt")).atZone(java.time.ZoneOffset.UTC).toLocalDate();
                    if ((inst.lastCalibratedOn() == null || !rec.isBefore(inst.lastCalibratedOn())) && !rec.isAfter(on)) used = true;
                }
                if (!used) continue;
                affected.add(lot.number());
                Doc locked = store().findForUpdate(QmDocTypes.LOT, lot.number()).orElseThrow();
                Map<String, Object> lm = new LinkedHashMap<>(locked.data());
                lm.put("calibrationAlert", alert);
                store().update(locked.withData(lm));
                audit.record(AuditEvent.of(actor, "qm", "INSPLOT_CALIBRATION_ALERT", "QM_" + QmDocTypes.LOT, lot.number()).withDetail(alert));
            }
            if (!affected.isEmpty()) {
                Instant at = Instant.now(clock);
                Map<String, Object> n = Data.mapOf("title", "Out-of-tolerance instrument " + inst.equipment() + " affects " + affected.size() + " inspection lot(s)", "severity", "MAJOR",
                        "description", alert + " Lots: " + String.join(", ", affected) + ".", "calibration", d.number());
                Doc ncr = store().insert(new Doc(0, QmDocTypes.NCR, numbering.next("QM_" + QmDocTypes.NCR, "*", 0), null, "OPEN", null, null, null, 0, n, actor, at, actor, at, 0));
                audit.record(AuditEvent.of(actor, "qm", QmDocTypes.NCR + "_CREATED", "QM_" + QmDocTypes.NCR, ncr.number()).withAfter(Data.mapOf("number", ncr.number(), "status", "OPEN")).withDetail("Raised from calibration " + d.number()));
                m.put("ncr", ncr.number());
            }
        }
        m.put("affectedLots", affected);
        register.calibrated(inst.equipment(), on, next, result, d.number(), actor);
        return d.withData(m);
    }

    /** Refuses a measurement on an instrument that must not be used. */
    public void requireUsable(String equipment) {
        InstrumentRegister.Instrument i = register.find(equipment).orElseThrow(() -> new PlatformException.Invalid("Instrument " + equipment + " is not in the asset register."));
        if (!i.calibrationRequired()) return;
        if ("LOCKED_OUT".equals(i.state())) throw new PlatformException.Invalid("Instrument " + equipment + " failed its last calibration (" + i.lastRecord() + ") and cannot be used for measurements until it is calibrated again.");
        if (config.bool(QmConfig.Keys.BLOCK_OVERDUE, null) && ("OVERDUE".equals(i.state()) || "NOT_CALIBRATED".equals(i.state())))
            throw new PlatformException.Invalid("Instrument " + equipment + " is " + (i.state().equals("OVERDUE") ? "overdue for calibration (due " + i.nextDue() + ")" : "not calibrated yet") + "; calibrate it before recording measurements (config " + QmConfig.Keys.BLOCK_OVERDUE + ").");
    }

    public List<InstrumentRegister.Instrument> schedule() { return register.instruments(); }

    /** Inspection lots with a result recorded on the instrument, newest first. */
    public List<Map<String, Object>> usage(String equipment) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc lot : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000)))
            for (Map<String, Object> l : Data.lines(lot.data()))
                if (equipment.equals(Data.str(l, "instrument"))) out.add(Data.mapOf("lot", lot.number(), "status", lot.status(), "characteristic", Data.str(l, "characteristic"), "recordedAt", Data.str(l, "recordedAt"), "alert", Data.str(lot.data(), "calibrationAlert")));
        out.sort((a, b) -> String.valueOf(b.get("recordedAt")).compareTo(String.valueOf(a.get("recordedAt"))));
        return out;
    }
}
