package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Map;
import org.springframework.stereotype.Component;

public final class AwardHandoffHooks {
    private AwardHandoffHooks() {}

    /** A price condition ends after it starts, has a positive price and quantity scales that are positive and not repeated. */
    @Component
    public static class PriceConditionHook implements DocHook {
        @Override public String module() { return "mm"; }
        @Override public String kind() { return MmAwardTypes.PRICECOND; }
        @Override public Doc beforeSave(Doc d, Principal by, boolean creating) {
            if (LocalDate.parse(Data.str(d.data(), "validTo")).isBefore(LocalDate.parse(Data.str(d.data(), "validFrom")))) throw new PlatformException.Invalid("The condition ends before it starts.");
            if (Data.lng(d.data(), "unitPrice") <= 0) throw new PlatformException.Invalid("The unit price must be positive.");
            HashSet<Long> seen = new HashSet<>();
            for (Map<String, Object> s : Data.lines(d.data())) {
                long f = Qty.milli(s, "fromQty");
                if (f <= 0 || Data.lng(s, "unitPrice") <= 0) throw new PlatformException.Invalid("A scale needs a positive quantity and price.");
                if (!seen.add(f)) throw new PlatformException.Invalid("Two scales start at the same quantity.");
            }
            if (creating && Data.str(d.data(), "source") == null) { Map<String, Object> m = new java.util.LinkedHashMap<>(d.data()); m.put("source", "MANUAL"); return d.withData(m); }
            return d;
        }
    }
}
