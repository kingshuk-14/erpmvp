package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Management view of production orders against their due dates (gap wave 4): scheduled finish after the due date, open orders already past due, and quantity received against ordered. Read only. */
@Service
public class PpReportService {
    private final RecordStores stores;
    private final Clock clock;

    public PpReportService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private static LocalDate d(String s) { try { return s == null ? null : LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s); } catch (RuntimeException e) { return null; } }

    public Map<String, Object> scheduleAdherence(String plant) {
        LocalDate today = LocalDate.now(clock);
        long withDue = 0, onTime = 0, lateScheduled = 0, pastDue = 0, ordered = 0, received = 0;
        List<Object> late = new ArrayList<>();
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).limit(100000))) {
            if (plant != null && !plant.equals(Data.str(o.data(), "plant"))) continue;
            if ("CANCELLED".equals(o.status())) continue;
            ordered += Data.lng(o.data(), "qtyMilli"); received += Data.lng(o.data(), "receivedMilli");
            LocalDate due = d(Data.str(o.data(), "dueDate"));
            if (due == null) continue;
            withDue++;
            boolean open = List.of("CREATED", "RELEASED", "IN_PROGRESS").contains(o.status());
            LocalDate fin = d(Data.str(o.data(), "scheduledFinish"));
            String why = null;
            if (open && due.isBefore(today)) { pastDue++; why = "PAST_DUE"; }
            else if (fin != null && fin.isAfter(due)) { lateScheduled++; why = "SCHEDULED_AFTER_DUE"; }
            else onTime++;
            if (why != null) late.add(Data.mapOf("order", o.number(), "material", Data.str(o.data(), "material"), "status", o.status(), "dueDate", due.toString(), "scheduledFinish", fin == null ? null : fin.toString(), "reason", why));
        }
        return Data.mapOf("plant", plant, "asOf", today.toString(), "ordersWithDueDate", withDue, "onTrack", onTime, "scheduledAfterDue", lateScheduled, "openPastDue", pastDue,
                "adherenceBp", withDue == 0 ? 0 : onTime * 10_000 / withDue, "orderedMilli", ordered, "receivedMilli", received, "yieldBp", ordered == 0 ? 0 : received * 10_000 / ordered, "orders", late);
    }
}
