package com.alphaxine.alphavyne.platform.common.output;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Output determination (SD-071, MM-034): rules kept as reference data say which medium a document kind gets, for every partner or one partner, above an optional value. The most specific rule wins: a rule for the
 * partner beats a general one, then the higher value threshold, then the lower sequence, then the code. Pure functions, no state, shared by Sales and Materials.
 */
public final class OutputRules {
    private OutputRules() {}

    public record Rule(String code, String docKind, String medium, String partner, long minAmount, long sequence, String title) {}

    /** The active rules of one document kind, read from reference documents with data keys docKind, medium, customer or vendor (partner), minAmount, sequence, title. */
    public static List<Rule> of(List<Doc> refs, String docKind, String partnerKey) {
        return refs.stream().filter(d -> "ACTIVE".equals(d.status()) && docKind.equals(Data.str(d.data(), "docKind")))
                .map(d -> new Rule(d.number(), docKind, Data.str(d.data(), "medium"), Data.str(d.data(), partnerKey), d.data().get("minAmount") == null ? 0 : Data.lng(d.data(), "minAmount"), d.data().get("sequence") == null ? 0 : Data.lng(d.data(), "sequence"), Data.str(d.data(), "title"))).toList();
    }

    /** The rule that applies to this partner and value for the medium, if any. */
    public static Optional<Rule> pick(List<Rule> rules, String medium, String partner, long amount) {
        return rules.stream().filter(r -> medium.equals(r.medium()) && (r.partner() == null || r.partner().equals(partner)) && amount >= r.minAmount())
                .min(Comparator.comparing((Rule r) -> r.partner() == null).thenComparing(Comparator.comparingLong(Rule::minAmount).reversed()).thenComparingLong(Rule::sequence).thenComparing(Rule::code));
    }
}
