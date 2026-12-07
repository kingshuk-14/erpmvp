package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Currency;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.ExchangeRate;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Uom;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataStore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Seeds the same reference currencies / units as the migration. */
public class InMemoryMasterDataStore implements MasterDataStore {
    private final Map<String, Currency> currencies = new LinkedHashMap<>();
    private final Map<String, Uom> uoms = new LinkedHashMap<>();
    private final Map<String, BusinessPartner> partners = new LinkedHashMap<>();
    private final Map<String, Material> materials = new LinkedHashMap<>();

    public InMemoryMasterDataStore() {
        for (String[] c : new String[][] {{"INR", "Indian rupee", "2"}, {"USD", "US dollar", "2"}, {"EUR", "Euro", "2"}, {"JPY", "Japanese yen", "0"}}) {
            currencies.put(c[0], new Currency(c[0], c[1], Integer.parseInt(c[2]), true));
        }
        for (String[] u : new String[][] {{"EA", "Each", "COUNT"}, {"KG", "Kilogram", "MASS"}, {"HR", "Hour", "TIME"}, {"L", "Litre", "VOLUME"}}) {
            uoms.put(u[0], new Uom(u[0], u[1], u[2], true));
        }
    }

    @Override public synchronized List<Currency> currencies() { return new ArrayList<>(currencies.values()); }
    @Override public synchronized Optional<Currency> currency(String c) { return Optional.ofNullable(currencies.get(c)); }
    @Override public synchronized void insertCurrency(Currency c) { currencies.put(c.code(), c); }
    @Override public synchronized List<Uom> uoms() { return new ArrayList<>(uoms.values()); }
    @Override public synchronized Optional<Uom> uom(String c) { return Optional.ofNullable(uoms.get(c)); }
    @Override public synchronized void insertUom(Uom u) { uoms.put(u.code(), u); }

    @Override public synchronized List<BusinessPartner> searchPartners(String q, String role, int limit) {
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        return partners.values().stream()
                .filter(p -> needle == null || p.name().toLowerCase(Locale.ROOT).contains(needle) || p.number().startsWith(needle.toUpperCase(Locale.ROOT)))
                .filter(p -> role == null || role.isBlank() || p.roles().contains(role))
                .sorted(Comparator.comparing(BusinessPartner::active).reversed().thenComparing(BusinessPartner::number)).limit(limit).toList();
    }
    @Override public synchronized Optional<BusinessPartner> partner(String n) { return Optional.ofNullable(partners.get(n)); }
    @Override public synchronized void insertPartner(BusinessPartner p) { if (partners.putIfAbsent(p.number(), p) != null) throw new IllegalStateException("duplicate"); }
    @Override public synchronized boolean updatePartner(BusinessPartner p) {
        BusinessPartner c = partners.get(p.number());
        if (c == null || c.version() != p.version()) return false;
        partners.put(p.number(), new BusinessPartner(p.number(), c.kind(), p.name(), p.taxId(), p.country(), p.email(), p.phone(), p.city(), p.address(), p.active(), p.roles(), c.createdAt(), c.createdBy(), p.updatedAt(), p.updatedBy(), c.version() + 1));
        return true;
    }

    @Override public synchronized List<Material> materials(String q, int limit) {
        String needle = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        return materials.values().stream().filter(m -> needle == null || m.description().toLowerCase(Locale.ROOT).contains(needle) || m.number().startsWith(needle.toUpperCase(Locale.ROOT)))
                .sorted(Comparator.comparing(Material::number)).limit(limit).toList();
    }
    @Override public synchronized Optional<Material> material(String n) { return Optional.ofNullable(materials.get(n)); }
    @Override public synchronized void insertMaterial(Material m) { if (materials.putIfAbsent(m.number(), m) != null) throw new IllegalStateException("duplicate"); }
    @Override public synchronized boolean updateMaterial(Material m) {
        Material c = materials.get(m.number());
        if (c == null || c.version() != m.version()) return false;
        materials.put(m.number(), new Material(m.number(), m.description(), c.materialType(), c.baseUom(), m.active(), c.createdAt(), c.createdBy(), m.updatedAt(), m.updatedBy(), c.version() + 1));
        return true;
    }


    private final List<ExchangeRate> rates = new ArrayList<>();

    @Override public synchronized List<ExchangeRate> rates(String from, String to, String type, int limit) {
        return rates.stream().filter(r -> (from == null || r.fromCurrency().equals(from)) && (to == null || r.toCurrency().equals(to)) && (type == null || r.rateType().equals(type)))
                .sorted(Comparator.comparing(ExchangeRate::validFrom).reversed()).limit(limit).toList();
    }
    @Override public synchronized Optional<ExchangeRate> rateOn(String from, String to, String type, java.time.LocalDate on) {
        return rates.stream().filter(r -> r.fromCurrency().equals(from) && r.toCurrency().equals(to) && r.rateType().equals(type) && !r.validFrom().isAfter(on))
                .max(Comparator.comparing(ExchangeRate::validFrom));
    }
    @Override public synchronized boolean insertRate(ExchangeRate r) {
        boolean dup = rates.stream().anyMatch(x -> x.fromCurrency().equals(r.fromCurrency()) && x.toCurrency().equals(r.toCurrency()) && x.rateType().equals(r.rateType()) && x.validFrom().equals(r.validFrom()));
        if (dup) return false;
        rates.add(r);
        return true;
    }
}
