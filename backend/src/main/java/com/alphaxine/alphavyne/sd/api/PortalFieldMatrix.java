package com.alphaxine.alphavyne.sd.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The field-level exposure matrix of the customer portal (WP-13, CR-09): the ONLY place that decides which fields of which document kind reach an external customer.
 * It is an allow-list, applied as the last step before a response leaves the portal service: whatever a document carries, a field that is not listed here is dropped, so a
 * field added to an order, delivery, invoice or ticket in future is invisible to customers until somebody adds it to this matrix AND to the committed fixture
 * {@code src/test/resources/portal/field-matrix.csv} (a test compares the two, so the change shows up in review).
 * Never listed, by design: credit limit and exposure, costs, margins, list prices and pricing steps, availability sources, valuation, internal notes, attachments.
 * A scalar field whose value is a map or a list is dropped as well; only fields declared with a nested kind may carry structure, and those are projected again.
 */
public final class PortalFieldMatrix {
    private PortalFieldMatrix() {}

    public static final String ME = "ME", ORDER = "ORDER", ORDER_DETAIL = "ORDER_DETAIL", ORDER_LINE = "ORDER_LINE", DELIVERY = "DELIVERY", DELIVERY_LINE = "DELIVERY_LINE", INVOICE = "INVOICE",
            BALANCE = "BALANCE", ACCOUNT = "ACCOUNT", TICKET = "TICKET", TICKET_DETAIL = "TICKET_DETAIL", TICKET_MESSAGE = "TICKET_MESSAGE";

    private static final Map<String, Map<String, String>> MATRIX = new LinkedHashMap<>();

    private static void kind(String kind, String... fields) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String f : fields) {
            int i = f.indexOf('>');
            if (i < 0) m.put(f, ""); else m.put(f.substring(0, i), f.substring(i + 1));
        }
        MATRIX.put(kind, m);
    }

    static {
        kind(ME, "username", "displayName", "customer", "account", "passwordChangeRequired");
        kind(ORDER, "number", "status", "orderDate", "requestedDate", "customerPO", "amount", "currency", "orderedMilli", "deliveredMilli", "billedMilli", "contract");
        kind(ORDER_DETAIL, "number", "status", "orderDate", "requestedDate", "customerPO", "amount", "currency", "orderedMilli", "deliveredMilli", "billedMilli", "contract",
                "lines>" + ORDER_LINE, "deliveries>" + DELIVERY, "invoices>" + INVOICE);
        kind(ORDER_LINE, "lineNo", "material", "uom", "qtyMilli", "unitPrice", "amount", "deliveredMilli", "billedMilli", "promisedDate");
        kind(DELIVERY, "number", "status", "shippedOn", "carrier", "trackingRef", "expectedArrival", "lines>" + DELIVERY_LINE);
        kind(DELIVERY_LINE, "orderLine", "material", "qtyMilli");
        kind(INVOICE, "number", "date", "amount", "currency", "paymentStatus", "open");
        kind(BALANCE, "companyCode", "currency", "openBalance");
        kind(ACCOUNT, "customer", "balances>" + BALANCE, "invoices>" + INVOICE);
        kind(TICKET, "number", "subject", "status", "priority", "openedAt", "resolvedAt", "resolution");
        kind(TICKET_DETAIL, "number", "subject", "status", "priority", "openedAt", "resolvedAt", "resolution", "description", "thread>" + TICKET_MESSAGE);
        kind(TICKET_MESSAGE, "number", "from", "author", "text", "at");
    }

    /** The matrix as rows {@code kind,field,nestedKind} (nestedKind empty for a plain field), in declaration order: what the fixture file must contain. */
    public static List<String> rows() {
        List<String> out = new ArrayList<>();
        MATRIX.forEach((k, fields) -> fields.forEach((f, n) -> out.add(k + "," + f + "," + n)));
        return out;
    }

    public static boolean allowed(String kind, String field) { return MATRIX.containsKey(kind) && MATRIX.get(kind).containsKey(field); }

    /** Keeps only the fields the matrix lists for {@code kind}. An unknown kind is a programming error and fails closed. */
    public static Map<String, Object> project(String kind, Map<String, ?> source) {
        Map<String, String> fields = MATRIX.get(kind);
        if (fields == null) throw new IllegalArgumentException("Unknown portal kind " + kind);
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> f : fields.entrySet()) {
            if (source == null || !source.containsKey(f.getKey())) continue;
            Object v = source.get(f.getKey());
            String nested = f.getValue();
            if (nested.isEmpty()) {
                if (v instanceof Map<?, ?> || v instanceof Collection<?> || (v != null && v.getClass().isArray())) continue;   // a scalar field never carries structure
                out.put(f.getKey(), v);
            } else if (v instanceof Collection<?> c) {
                List<Object> items = new ArrayList<>();
                for (Object o : c) if (o instanceof Map<?, ?> m) items.add(project(nested, castMap(m)));
                out.put(f.getKey(), items);
            } else if (v instanceof Map<?, ?> m) {
                out.put(f.getKey(), project(nested, castMap(m)));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> castMap(Map<?, ?> m) { return (Map<String, ?>) m; }

    public static List<Map<String, Object>> projectAll(String kind, Collection<? extends Map<String, ?>> sources) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, ?> s : sources) out.add(project(kind, s));
        return out;
    }
}
