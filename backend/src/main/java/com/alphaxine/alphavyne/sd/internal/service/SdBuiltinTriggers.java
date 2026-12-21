package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.SdApprovalTrigger;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The approval triggers of Sales itself (SD-030): document value and discount depth against the list price. Every limit is configuration; 0 switches a trigger off. */
@Component
public class SdBuiltinTriggers implements SdApprovalTrigger {
    private final ConfigApi config;

    public SdBuiltinTriggers(ConfigApi config) { this.config = config; }

    @Override
    public List<String> reasons(String kind, String action, Doc d) {
        List<String> out = new ArrayList<>();
        boolean order = "ORDER".equals(kind);
        long min = config.number(order ? SdA1Config.APPROVAL_ORDER_VALUE : SdA1Config.APPROVAL_QUOTE_VALUE, d.companyCode());
        if (min > 0 && d.amount() >= min) out.add("Value " + d.amount() + " is at least " + min + ".");
        long bp = config.number(SdA1Config.APPROVAL_DISCOUNT_BP, d.companyCode());
        if (bp > 0) {
            for (Map<String, Object> l : Data.lines(d.data())) {
                long list = l.get("listUnitPrice") == null ? 0 : Data.lng(l, "listUnitPrice"), net = Data.lng(l, "unitPrice");
                if (list > 0 && net < list && (list - net) * 10_000 > list * bp) out.add("Line " + Data.lng(l, "lineNo") + " is " + ((list - net) * 10_000 / list) + " bp below its list price (limit " + bp + ").");
            }
        }
        return out;
    }
}
