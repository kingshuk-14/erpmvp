package com.alphaxine.alphavyne.fi.internal.domain;

import java.util.List;

/** A business event (posting template): which lines it produces and which amount component feeds each. */
public record PostingEvent(String code, String description, boolean active, List<EventLine> lines) {

    /** @param side "D" or "C"; @param subledger "AP" / "AR" when the line is a sub-ledger line (partner required, open item created). */
    public record EventLine(int lineNo, String side, String accountKey, String component, String subledger, boolean optional) {
        public boolean debit() { return "D".equals(side); }
    }

    /** Events without template lines are internal (e.g. FX_REVALUATION): their rules exist, but PostingApi cannot post them. */
    public boolean postable() { return !lines.isEmpty(); }
}
