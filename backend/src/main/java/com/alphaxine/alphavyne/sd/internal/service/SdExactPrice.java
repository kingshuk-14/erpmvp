package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * SD-034 and SD-039 without the unit rounding: the value of a line priced per N units or on a graduated scale, worked out once from the pricing steps and rounded half up to the minor unit at the end (A-1757).
 * A line keeps the exact value for its whole ordered quantity ({@code lineValueExact}, {@code exactBasisMilli}); a part of the quantity takes the same share of it ({@link #of}).
 */
public final class SdExactPrice {
    private SdExactPrice() {}

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000), BP = BigDecimal.valueOf(10_000);

    /** The exact line value for {@code qtyMilli} from the steps of a price, or null when the price is not per N units or graduated, or has a step this calculation does not know (then the rounded unit price stands). */
    public static Long lineValue(List<Map<String, Object>> steps, long qtyMilli) {
        BigDecimal unit = null, total = null;
        boolean exact = false;
        BigDecimal qty = BigDecimal.valueOf(qtyMilli).divide(THOUSAND);
        for (Map<String, Object> s : steps) {
            String step = Data.str(s, "step");
            switch (step) {
                case "PRICE" -> unit = BigDecimal.valueOf(Data.lng(s, "unitPrice"));
                case "PRICE_UNIT" -> { unit = BigDecimal.valueOf(Data.lng(s, "pricePerUnits")).divide(BigDecimal.valueOf(Data.lng(s, "perUnits")), 12, RoundingMode.HALF_UP); exact = true; }
                case "GRADUATED_PRICE" -> { total = BigDecimal.valueOf(Data.lng(s, "exactValue")); unit = null; exact = true; }
                case "DISCOUNT_PCT", "MANUAL_DISCOUNT_PCT", "HEADER_DISCOUNT_PCT" -> { BigDecimal f = BigDecimal.ONE.subtract(BigDecimal.valueOf(Data.lng(s, "basisPoints")).divide(BP, 12, RoundingMode.HALF_UP)); if (total != null) total = total.multiply(f); else unit = unit.multiply(f); }
                case "SURCHARGE_PCT" -> { BigDecimal f = BigDecimal.ONE.add(BigDecimal.valueOf(Data.lng(s, "basisPoints")).divide(BP, 12, RoundingMode.HALF_UP)); if (total != null) total = total.multiply(f); else unit = unit.multiply(f); }
                case "DISCOUNT_AMT", "SURCHARGE_AMT", "MANUAL_SURCHARGE_AMT" -> { BigDecimal a = BigDecimal.valueOf(Data.lng(s, "unitAmount")); if (total != null) total = total.add(a.multiply(qty)); else unit = unit.add(a); }
                default -> { return null; }   // ROUNDING, MIN_PRICE, FX_CONVERTED, MANUAL_PRICE, NO_PRICE: the unit price rounded by those steps stands
            }
        }
        if (!exact || (unit == null && total == null)) return null;
        BigDecimal v = total != null ? total : unit.multiply(qty);
        return v.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** The value of {@code qtyMilli} of a line: the share of its exact value when it has one, else quantity times unit price. */
    public static long of(Map<String, Object> line, long qtyMilli) {
        if (line.get("lineValueExact") != null && line.get("exactBasisMilli") != null && Data.lng(line, "exactBasisMilli") > 0) {
            long basis = Data.lng(line, "exactBasisMilli");
            if (qtyMilli == basis) return Data.lng(line, "lineValueExact");
            return BigDecimal.valueOf(Data.lng(line, "lineValueExact")).multiply(BigDecimal.valueOf(qtyMilli)).divide(BigDecimal.valueOf(basis), 0, RoundingMode.HALF_UP).longValueExact();
        }
        return Qty.value(qtyMilli, Data.lng(line, "unitPrice"));
    }

    /** Copies the exact-value keys of one line to the next document's line. */
    public static void carry(Map<String, Object> from, Map<String, Object> to) {
        if (from.get("lineValueExact") != null) { to.put("lineValueExact", from.get("lineValueExact")); to.put("exactBasisMilli", from.get("exactBasisMilli")); }
    }
}
