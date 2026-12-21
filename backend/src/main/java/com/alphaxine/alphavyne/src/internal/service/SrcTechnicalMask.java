package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW3;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * True technical-stage hiding of bids (SRC-007): in a sealed two-envelope event whose technical envelope is open but whose commercial envelope is not, a bid is readable by those who may score it (permission src.rfq.technical_view),
 * with every price field masked and its amount blank. While src.w3.technical_masking is off nothing changes: the bid stays invisible until the commercial opening, as before.
 */
@Component
public class SrcTechnicalMask implements RecordRules {
    static final Set<String> PRICE_FIELDS = Set.of("unitPrice", "total", "freight", "duty", "otherCost", "amount", "paymentDays");
    private final SrcCore core;
    private final SrcB2Service b2;

    public SrcTechnicalMask(SrcCore core, SrcB2Service b2) { this.core = core; this.b2 = b2; }

    private boolean technicalStage(Doc bid) {
        if (!core.config().bool(SrcW3.CFG_TECH_MASK, null)) return false;
        String r = Data.str(bid.data(), "rfq");
        Doc e = r == null ? null : core.store().find(SrcDocTypes.RFQ, r).orElse(null);
        return e != null && b2.technicalOpened(e) && !b2.opened(e);
    }

    /** Whether the caller may read the bid at the technical stage. */
    boolean technicalReader(Doc bid, Principal by) { return technicalStage(bid) && by.permissions().contains(com.alphaxine.alphavyne.src.api.SrcW1.P_TECH_VIEW); }

    @Override
    public Set<String> maskedFields(String module, String kind, Doc d, Principal by) {
        if (!"src".equals(module) || !SrcDocTypes.BID.equals(kind) || d == null || by.username().equals(d.createdBy())) return Set.of();
        return technicalStage(d) ? PRICE_FIELDS : Set.of();
    }
}
