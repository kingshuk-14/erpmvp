package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.fi.api.FiscalPeriods;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import com.alphaxine.alphavyne.sd.api.SdW3b;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Number ranges per sales document type, company code and fiscal year (SD-012): the kinds in sd.numbers.kinds take their number from the platform range {@code SDR_<KIND>}. A kind without a range is refused. */
@Component
public class SdNumberRanges implements RecordRules {
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final List<FiscalPeriods> fiscal;
    private final Clock clock;

    public SdNumberRanges(NumberingApi numbering, ConfigApi config, List<FiscalPeriods> fiscal, Clock clock) { this.numbering = numbering; this.config = config; this.fiscal = fiscal; this.clock = clock; }

    public static String objectKey(String kind) { return "SDR_" + kind; }

    @Override
    public String externalNumber(String module, String kind, Map<String, Object> data) {
        if (!"sd".equals(module) || !config.bool(SdW3b.CFG_NUMBERS, null)) return null;
        String kinds = config.string(SdW3b.CFG_NUMBER_KINDS, null);
        if (kinds == null || java.util.Arrays.stream(kinds.split(",")).noneMatch(k -> k.trim().equals(kind))) return null;
        String company = Data.str(data, "companyCode");
        if (company == null) throw new PlatformException.Invalid("A document number from a range needs the company code.");
        String date = Data.str(data, "docDate");
        LocalDate day = date == null ? LocalDate.now(clock) : LocalDate.parse(date);
        int year = fiscal.isEmpty() ? day.getYear() : LocalDate.parse(String.valueOf(fiscal.get(0).of(day).get("yearFrom"))).getYear();
        try {
            return numbering.next(objectKey(kind), company, year);
        } catch (PlatformException e) {
            throw new PlatformException.Conflict("No number range " + objectKey(kind) + " for company code " + company + " and fiscal year " + year + " (SD-012); create it in the Admin Console or switch " + SdW3b.CFG_NUMBERS + " off. " + e.getMessage());
        }
    }
}
