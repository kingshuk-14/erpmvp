package com.alphaxine.alphavyne.platform.ai.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Replaces sensitive patterns in text BEFORE it leaves the system. Rules are ordered; the product defaults are starting points, not a guarantee. */
public final class Redactor {
    public record Rule(String name, String pattern, String replacement, boolean enabled) {}

    public record Result(String text, int count) {}

    public static final List<Rule> DEFAULTS = List.of(
            new Rule("email", "[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+", "[EMAIL]", true),
            new Rule("iban", "\\b[A-Z]{2}\\d{2}[A-Z0-9]{11,30}\\b", "[IBAN]", true),
            new Rule("card-number", "(?<![\\d-])(?:\\d[ -]?){13,19}(?![\\d-])", "[NUMBER]", true),
            new Rule("india-pan", "\\b[A-Z]{5}\\d{4}[A-Z]\\b", "[PAN]", true),
            new Rule("phone", "(?<![\\w])\\+?\\d[\\d\\s-]{8,14}\\d(?!\\w)", "[PHONE]", true));

    private final List<Rule> rules;
    private final List<Pattern> compiled = new ArrayList<>();

    public Redactor(List<Rule> rules) {
        this.rules = rules;
        for (Rule r : rules) if (r.enabled()) compiled.add(Pattern.compile(r.pattern()));
        // keep indexes aligned with enabled rules only
    }

    public static String validate(Rule r) {
        if (r.name() == null || !r.name().matches("[a-z][a-z0-9-]{1,39}")) return "Rule name must be lower-case letters, digits and dashes.";
        if (r.pattern() == null || r.pattern().isBlank() || r.pattern().length() > 300) return "Pattern is required (max 300 characters).";
        if (r.replacement() == null || r.replacement().length() > 40 || r.replacement().contains("$") || r.replacement().contains("\\")) return "Replacement must be short plain text.";
        try { Pattern.compile(r.pattern()); } catch (PatternSyntaxException e) { return "Pattern is not a valid regular expression."; }
        return null;
    }

    public Result apply(String text) {
        if (text == null || text.isEmpty()) return new Result(text, 0);
        String out = text;
        int n = 0, i = 0;
        for (Rule r : rules) {
            if (!r.enabled()) continue;
            Matcher m = compiled.get(i++).matcher(out);
            StringBuilder sb = new StringBuilder();
            while (m.find()) { n++; m.appendReplacement(sb, Matcher.quoteReplacement(r.replacement())); }
            m.appendTail(sb);
            out = sb.toString();
        }
        return new Result(out, n);
    }
}
