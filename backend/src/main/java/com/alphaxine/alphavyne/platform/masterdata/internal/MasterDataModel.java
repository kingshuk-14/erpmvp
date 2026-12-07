package com.alphaxine.alphavyne.platform.masterdata.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

public final class MasterDataModel {
    private MasterDataModel() {}

    public record Currency(String code, String name, int minorUnits, boolean active) {}

    public record Uom(String code, String name, String dimension, boolean active) {}

    public record BusinessPartner(String number, String kind, String name, String taxId, String country, String email,
                           String phone, String city, String address, boolean active, Set<String> roles,
                           Instant createdAt, String createdBy, Instant updatedAt, String updatedBy, int version) {}

    public record Material(String number, String description, String materialType, String baseUom, boolean active,
                    Instant createdAt, String createdBy, Instant updatedAt, String updatedBy, int version) {}

    public record ExchangeRate(String fromCurrency, String toCurrency, String rateType, LocalDate validFrom, BigDecimal rate,
                               Instant createdAt, String createdBy) {}
}
