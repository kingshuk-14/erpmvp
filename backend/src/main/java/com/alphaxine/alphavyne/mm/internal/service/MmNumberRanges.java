package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.fi.api.FiscalPeriods;
import com.alphaxine.alphavyne.mm.api.MmW3;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Number ranges per document type, company code and fiscal year (MM-022). While mm.numbers.ranges_enabled is on, the kinds named in mm.numbers.kinds take their number from the platform range {@code MMR_<KIND>} of the company code
 * and the fiscal year of the document date, instead of the one range of the kind. A kind without such a range is refused (fail closed), never numbered from another range. The ranges are kept in the Admin Console or imported.
 */
@Component
public class MmNumberRanges implements RecordRules {
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final List<FiscalPeriods> fiscal;

    public MmNumberRanges(NumberingApi numbering, ConfigApi config, List<FiscalPeriods> fiscal) { this.numbering = numbering; this.config = config; this.fiscal = fiscal; }

    public static String objectKey(String kind) { return "MMR_" + kind; }

    @Override
    public String externalNumber(String module, String kind, Map<String, Object> data) {
        if (!"mm".equals(module) || !config.bool(MmW3.CFG_NUMBERS, null)) return null;
        String kinds = config.string(MmW3.CFG_NUMBER_KINDS, null);
        if (kinds == null || java.util.Arrays.stream(kinds.split(",")).noneMatch(k -> k.trim().equals(kind))) return null;
        String company = Data.str(data, "companyCode");
        if (company == null) throw new PlatformException.Invalid("A document number from a range needs the company code.");
        String date = Data.str(data, "docDate");
        LocalDate day = date == null ? LocalDate.now() : LocalDate.parse(date);
        int year = fiscal.isEmpty() ? day.getYear() : LocalDate.parse(String.valueOf(fiscal.get(0).of(day).get("yearFrom"))).getYear();
        try {
            return numbering.next(objectKey(kind), company, year);
        } catch (PlatformException e) {
            throw new PlatformException.Conflict("No number range " + objectKey(kind) + " for company code " + company + " and fiscal year " + year + " (MM-022); create it in the Admin Console or switch " + MmW3.CFG_NUMBERS + " off. " + e.getMessage());
        }
    }
}
