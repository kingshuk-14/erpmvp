package com.alphaxine.alphavyne.platform.common.records;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small OData-style query over document lists (PLATFORM-110): {@code $filter} (eq ne gt ge lt le, contains(), startswith(), joined by and), {@code $orderby}, {@code $top}, {@code $skip}.
 * It is evaluated on the documents the caller may already see, so it can never reveal more than the list does. Only {@code and} is supported (no or, no functions beyond the two named).
 */
public final class DocQuery {
    private DocQuery() {}

    private static final Pattern TERM = Pattern.compile("\\s*(?:(contains|startswith)\\(\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*,\\s*'((?:[^']|'')*)'\\s*\\)|([A-Za-z_][A-Za-z0-9_.]*)\\s+(eq|ne|gt|ge|lt|le)\\s+('(?:[^']|'')*'|-?[0-9]+(?:\\.[0-9]+)?|true|false|null))\\s*");

    private record Term(String fn, String field, String op, Object value) {}

    public static final int MAX_TERMS = 10, MAX_TOP = 1000;

    static Object valueOf(Doc d, String field) {
        return switch (field) {
            case "number" -> d.number();
            case "status" -> d.status();
            case "companyCode" -> d.companyCode();
            case "partnerId" -> d.partnerId();
            case "currency" -> d.currency();
            case "amount" -> d.amount();
            case "docDate" -> d.docDate() == null ? null : d.docDate().toString();
            case "createdBy" -> d.createdBy();
            default -> d.data().get(field);
        };
    }

    private static List<Term> parse(String filter) {
        List<Term> out = new ArrayList<>();
        if (filter == null || filter.isBlank()) return out;
        for (String part : filter.split("(?i)\\s+and\\s+(?=(?:[^']*'[^']*')*[^']*$)")) {
            Matcher m = TERM.matcher(part);
            if (!m.matches()) throw new PlatformException.BadRequest("Cannot read the filter near: " + part.trim());
            if (m.group(1) != null) out.add(new Term(m.group(1).toLowerCase(Locale.ROOT), m.group(2), null, m.group(3).replace("''", "'")));
            else {
                String v = m.group(6);
                Object val = v.equals("null") ? null : v.equals("true") ? Boolean.TRUE : v.equals("false") ? Boolean.FALSE : v.startsWith("'") ? v.substring(1, v.length() - 1).replace("''", "'") : new BigDecimal(v);
                out.add(new Term(null, m.group(4), m.group(5), val));
            }
            if (out.size() > MAX_TERMS) throw new PlatformException.BadRequest("At most " + MAX_TERMS + " conditions.");
        }
        return out;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int compare(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return new BigDecimal(x.toString()).compareTo(new BigDecimal(y.toString()));
        if (a instanceof Number x && b instanceof String s) { try { return new BigDecimal(x.toString()).compareTo(new BigDecimal(s)); } catch (NumberFormatException e) { return String.valueOf(a).compareTo(s); } }
        if (a instanceof Comparable c && a.getClass().equals(b.getClass())) return c.compareTo(b);
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static boolean matches(Doc d, Term t) {
        Object v = valueOf(d, t.field());
        if (t.fn() != null) {
            String s = v == null ? "" : String.valueOf(v).toLowerCase(Locale.ROOT), x = String.valueOf(t.value()).toLowerCase(Locale.ROOT);
            return t.fn().equals("contains") ? s.contains(x) : s.startsWith(x);
        }
        if (t.value() == null) return t.op().equals("eq") ? v == null : t.op().equals("ne") && v != null;
        if (v == null) return t.op().equals("ne");
        int c = compare(v, t.value());
        return switch (t.op()) { case "eq" -> c == 0; case "ne" -> c != 0; case "gt" -> c > 0; case "ge" -> c >= 0; case "lt" -> c < 0; default -> c <= 0; };
    }

    /** Applies filter, order, skip and top; {@code total} of the filtered list is returned by {@link #count}. */
    public static List<Doc> apply(List<Doc> docs, String filter, String orderby, Integer top, Integer skip) {
        List<Term> terms = parse(filter);
        List<Doc> out = new ArrayList<>();
        for (Doc d : docs) { boolean ok = true; for (Term t : terms) if (!matches(d, t)) { ok = false; break; } if (ok) out.add(d); }
        if (orderby != null && !orderby.isBlank()) {
            Comparator<Doc> cmp = null;
            for (String part : orderby.split(",")) {
                String[] p = part.trim().split("\\s+");
                if (p.length < 1 || p.length > 2 || !p[0].matches("[A-Za-z_][A-Za-z0-9_.]*") || (p.length == 2 && !p[1].equalsIgnoreCase("asc") && !p[1].equalsIgnoreCase("desc"))) throw new PlatformException.BadRequest("Cannot read $orderby near: " + part.trim());
                String f = p[0];
                Comparator<Doc> c = (a, b) -> { Object x = valueOf(a, f), y = valueOf(b, f); return x == null ? (y == null ? 0 : -1) : y == null ? 1 : compare(x, y); };
                if (p.length == 2 && p[1].equalsIgnoreCase("desc")) c = c.reversed();
                cmp = cmp == null ? c : cmp.thenComparing(c);
            }
            if (cmp != null) out.sort(cmp);
        }
        return out;
    }

    public static List<Doc> page(List<Doc> docs, Integer top, Integer skip) {
        int s = Math.max(0, skip == null ? 0 : skip), t = Math.max(1, Math.min(top == null ? 100 : top, MAX_TOP));
        if (s >= docs.size()) return List.of();
        return new ArrayList<>(docs.subList(s, Math.min(docs.size(), s + t)));
    }
}
