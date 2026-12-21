package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.DocQuery;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-110: the OData-style filter, order and paging over a list of documents. */
class W1DocQueryTest {
    static Doc d(String n, String status, long amount, String date, String vendor) {
        return new Doc(0, "PO", n, "1000", status, null, LocalDate.parse(date), "INR", amount, Map.of("vendor", vendor, "note", "it's"), "u", Instant.EPOCH, "u", Instant.EPOCH, 0);
    }

    final List<Doc> docs = List.of(d("PO-1", "OPEN", 500, "2026-11-01", "Acme"), d("PO-2", "CLOSED", 1500, "2026-11-05", "Beta"), d("PO-3", "OPEN", 2500, "2026-11-09", "Acme Metals"));

    private List<String> nums(List<Doc> l) { return l.stream().map(Doc::number).toList(); }

    @Test void filtersByHeaderAndDataFieldsWithAnd() {
        assertEquals(List.of("PO-1", "PO-3"), nums(DocQuery.apply(docs, "status eq 'OPEN'", null, null, null)));
        assertEquals(List.of("PO-3"), nums(DocQuery.apply(docs, "status eq 'OPEN' and amount gt 1000", null, null, null)));
        assertEquals(List.of("PO-1", "PO-3"), nums(DocQuery.apply(docs, "contains(vendor,'acme')", null, null, null)));
        assertEquals(List.of("PO-3"), nums(DocQuery.apply(docs, "startswith(vendor,'Acme M') and docDate ge '2026-11-09'", null, null, null)));
        assertEquals(List.of("PO-1", "PO-2", "PO-3"), nums(DocQuery.apply(docs, "note eq 'it''s'", null, null, null)));
        assertEquals(List.of("PO-2"), nums(DocQuery.apply(docs, "amount le 1500 and status ne 'OPEN'", null, null, null)));
    }

    @Test void ordersAndPages() {
        assertEquals(List.of("PO-3", "PO-2", "PO-1"), nums(DocQuery.apply(docs, null, "amount desc", null, null)));
        assertEquals(List.of("PO-2", "PO-1", "PO-3"), nums(DocQuery.apply(docs, null, "status asc, amount asc", null, null)));
        List<Doc> all = DocQuery.apply(docs, null, "number", null, null);
        assertEquals(List.of("PO-2"), nums(DocQuery.page(all, 1, 1)));
        assertEquals(List.of(), nums(DocQuery.page(all, 5, 10)));
        List<Doc> many = new ArrayList<>();
        for (int i = 0; i < 1500; i++) many.add(d("N" + i, "OPEN", i, "2026-11-01", "x"));
        assertEquals(1000, DocQuery.page(many, 100000, null).size(), "$top is capped");
    }

    @Test void badInputIsRefusedNotIgnored() {
        assertThrows(PlatformException.BadRequest.class, () -> DocQuery.apply(docs, "status = 'OPEN'", null, null, null));
        assertThrows(PlatformException.BadRequest.class, () -> DocQuery.apply(docs, "status eq 'OPEN' or amount gt 1", null, null, null));
        assertThrows(PlatformException.BadRequest.class, () -> DocQuery.apply(docs, null, "amount sideways", null, null));
        assertThrows(PlatformException.BadRequest.class, () -> DocQuery.apply(docs, "a eq 1 and b eq 1 and c eq 1 and d eq 1 and e eq 1 and f eq 1 and g eq 1 and h eq 1 and i eq 1 and j eq 1 and k eq 1", null, null, null));
    }
}
