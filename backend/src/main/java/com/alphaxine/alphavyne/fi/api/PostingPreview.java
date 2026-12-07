package com.alphaxine.alphavyne.fi.api;

import java.util.List;

/** What a posting request would do, without doing it (posting simulator). {@code ok} is false when {@code errors} is not empty. */
public record PostingPreview(boolean ok, List<String> errors, List<Line> lines) {
    public record Line(String side, String accountKey, String component, String account, String accountName, long amount, String currency,
                       Long ruleId, String ruleDescription, String partnerId) {}
}
