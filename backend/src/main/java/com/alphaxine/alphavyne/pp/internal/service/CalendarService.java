package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpConfigKeys;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Builds the working calendar of a plant from its holidays (reference data SHOP_HOLIDAY) and the Saturday setting (PP-003 shop calendar). */
@Service
public class CalendarService {
    private final RecordStores stores;
    private final ConfigApi config;

    public CalendarService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    public PlantCalendar of(String plant) {
        Set<LocalDate> days = new HashSet<>();
        for (Doc h : stores.of("pp").list(RecordStore.Query.of("ref." + PpDocTypes.SHOP_HOLIDAY).limit(10000))) {
            if (!"ACTIVE".equals(h.status())) continue;
            String p = Data.str(h.data(), "plant"), d = Data.str(h.data(), "date");
            if (d == null || (p != null && !p.isBlank() && !p.equals(plant))) continue;
            try { days.add(LocalDate.parse(d)); } catch (RuntimeException ignore) { /* a malformed date is refused when it is entered; an old one is ignored here */ }
        }
        return new PlantCalendar(days, config.bool(PpConfigKeys.SATURDAY_WORKING, null));
    }
}
