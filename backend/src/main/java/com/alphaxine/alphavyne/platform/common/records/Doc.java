package com.alphaxine.alphavyne.platform.common.records;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A business document or reference record held in a module's own schema ({@code <schema>.record}). The header columns are what
 * lists, scoping and reports need; everything else (header fields, lines) lives in {@code data} (jsonb). Money is always an
 * integer in minor units, both in {@code amount} and inside {@code data}; there are no floating-point numbers.
 *
 * @param kind   document type or reference kind (e.g. PO, GR, ref.MATERIAL_TYPE)
 * @param number business key, unique per kind (document number from a number range, or the code of a reference record)
 */
public record Doc(long id, String kind, String number, String companyCode, String status, String partnerId, LocalDate docDate,
                  String currency, long amount, Map<String, Object> data, String createdBy, Instant createdAt, String updatedBy,
                  Instant updatedAt, long version) {
    public Doc {
        data = data == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data);
    }

    public Doc withStatus(String s) { return new Doc(id, kind, number, companyCode, s, partnerId, docDate, currency, amount, data, createdBy, createdAt, updatedBy, updatedAt, version); }

    public Doc withData(Map<String, Object> d) { return new Doc(id, kind, number, companyCode, status, partnerId, docDate, currency, amount, d, createdBy, createdAt, updatedBy, updatedAt, version); }

    public Doc withCurrency(String c) { return new Doc(id, kind, number, companyCode, status, partnerId, docDate, c, amount, data, createdBy, createdAt, updatedBy, updatedAt, version); }

    public Doc withAmount(long a) { return new Doc(id, kind, number, companyCode, status, partnerId, docDate, currency, a, data, createdBy, createdAt, updatedBy, updatedAt, version); }

    public Doc withPartner(String p) { return new Doc(id, kind, number, companyCode, status, p, docDate, currency, amount, data, createdBy, createdAt, updatedBy, updatedAt, version); }

    public Doc withNumber(String n) { return new Doc(id, kind, n, companyCode, status, partnerId, docDate, currency, amount, data, createdBy, createdAt, updatedBy, updatedAt, version); }

    /** A copy of this document with one data field set. */
    public Doc put(String key, Object value) {
        Map<String, Object> d = new LinkedHashMap<>(data);
        d.put(key, value);
        return withData(d);
    }

    public DocRef ref() { return new DocRef(kind, number); }

    public record DocRef(String kind, String number) {}
}
