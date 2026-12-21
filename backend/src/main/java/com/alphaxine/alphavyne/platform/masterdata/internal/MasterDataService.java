package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.Validation;
import com.alphaxine.alphavyne.platform.masterdata.api.BusinessPartnerSearch;
import com.alphaxine.alphavyne.platform.masterdata.api.BusinessPartnerSummary;
import com.alphaxine.alphavyne.platform.masterdata.api.CurrencyMath;
import com.alphaxine.alphavyne.platform.masterdata.api.ExchangeRates;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Currency;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Uom;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MasterDataService implements com.alphaxine.alphavyne.platform.masterdata.api.PartnerContactUpdater, MasterDataDirectory, BusinessPartnerSearch, ExchangeRates, com.alphaxine.alphavyne.platform.masterdata.api.VendorRegistry, com.alphaxine.alphavyne.platform.masterdata.api.TaxIdValidator, com.alphaxine.alphavyne.platform.masterdata.api.PartnerRegistry {
    public static final String BP_RANGE = "BUSINESS_PARTNER";
    public static final String MATERIAL_RANGE = "MATERIAL";
    static final Set<String> KINDS = Set.of("ORGANISATION", "PERSON");
    static final Set<String> BP_ROLES = Set.of("CUSTOMER", "VENDOR", "EMPLOYEE", "BANK");
    static final Set<String> MATERIAL_TYPES = Set.of("RAW", "SEMI", "FINISHED", "TRADED", "SERVICE", "MRO");
    static final Set<String> DIMENSIONS = Set.of("COUNT", "MASS", "VOLUME", "LENGTH", "TIME", "AREA");
    static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    static final Pattern UOM = Pattern.compile("[A-Z0-9]{1,6}");
    static final int MAX_LIMIT = 200;

    private final MasterDataStore store;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;
    private final com.alphaxine.alphavyne.platform.config.api.ConfigApi config;

    /** Without a configuration source (unit tests): the tax-ID check is off. */
    public MasterDataService(MasterDataStore store, NumberingApi numbering, AuditLog audit, Clock clock) { this(store, numbering, audit, clock, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public MasterDataService(MasterDataStore store, NumberingApi numbering, AuditLog audit, Clock clock, com.alphaxine.alphavyne.platform.config.api.ConfigApi config) {
        this.store = store;
        this.numbering = numbering;
        this.audit = audit;
        this.clock = clock;
        this.config = config;
        installImporterValidator();
    }

    private PartnerGovernanceService governance;

    /** Set by the governance service (duplicate detection, change approval); absent in plain unit tests. */
    void setGovernance(PartnerGovernanceService g) { this.governance = g; }

    // ---- tax-ID check (WP-10) --------------------------------------------------------------------------------

    public record TaxIdStatus(boolean enabled, boolean blocking, String kind, boolean ok, List<String> problems) {}

    /** A-814: the importers' GSTIN and PAN tests ARE this validator with the configured codes, whatever the master switch of the partner form says (a bad row is always rejected). */
    private void installImporterValidator() {
        if (config == null) return;
        com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks.configure(new com.alphaxine.alphavyne.platform.migration.api.IdentifierChecks.Validator() {
            @Override public String gstinProblem(String v) { return problem(v, TaxIdCheck.Kind.GSTIN); }
            @Override public String panProblem(String v) { return problem(v, TaxIdCheck.Kind.PAN); }
            private String problem(String v, TaxIdCheck.Kind kind) {
                TaxIdCheck.Result r = taxIdCheck().check(v);
                return r.kind() == kind && r.ok() ? null : "'" + v + "' " + (kind == TaxIdCheck.Kind.GSTIN ? "is not a valid GSTIN: " : "is not a valid PAN: ") + String.join(" ", r.problems());
            }
        });
    }

    private boolean flag(String key) { return config != null && config.bool(key, "*"); }

    private TaxIdCheck taxIdCheck() {
        return new TaxIdCheck(new TreeSet<>(config.stringList(MasterDataConfigKeys.STATE_CODES, "*")), new TreeSet<>(config.stringList(MasterDataConfigKeys.PAN_HOLDER_LETTERS, "*")));
    }

    /** Public PAN check for other modules (TaxIdValidator): independent of the partner-entry switches; fails closed without configuration. */
    @Override public String panProblem(String pan) {
        if (config == null) return "The tax-ID check is not configured.";
        String v = blank(pan);
        if (v == null) return "No PAN.";
        if (config.stringList(MasterDataConfigKeys.PAN_HOLDER_LETTERS, "*").isEmpty()) return "No PAN holder letters are configured (" + MasterDataConfigKeys.PAN_HOLDER_LETTERS + "): a PAN cannot be validated.";
        if (v.length() != 10) return "A PAN has 10 characters; this has " + v.length() + ".";
        if (!v.equals(v.toUpperCase())) return "Use capital letters.";
        TaxIdCheck.Result r = taxIdCheck().check(v);
        return r.ok() ? null : String.join(" ", r.problems());
    }

    /** Result of the check for a value typed for a country; foreign or empty IDs are not checked (ok, no problems). */
    public TaxIdStatus checkTaxId(String taxId, String country) {
        boolean on = flag(MasterDataConfigKeys.VALIDATION_ENABLED), block = flag(MasterDataConfigKeys.VALIDATION_BLOCKING);
        String v = blank(taxId);
        if (!on || v == null || (blank(country) != null && !"IN".equals(country))) return new TaxIdStatus(on, block, "NONE", true, List.of());
        TaxIdCheck.Result r = taxIdCheck().check(v);
        return new TaxIdStatus(true, block, r.kind().name(), r.ok(), r.problems());
    }

    public TaxIdStatus partnerTaxIdStatus(String number) { BusinessPartner p = partner(number); return checkTaxId(p.taxId(), p.country()); }

    /** New or changed ID that fails: refused when blocking, otherwise (and for an unchanged legacy ID) a warning in the audit trail. */
    private void enforceTaxId(PartnerRequest q, BusinessPartner existing, String actor, String number) {
        TaxIdStatus s = checkTaxId(q.taxId(), q.country());
        if (!s.enabled() || s.ok()) return;
        boolean legacy = existing != null && java.util.Objects.equals(blank(q.taxId()), existing.taxId());
        if (s.blocking() && !legacy) throw new PlatformException.Invalid(s.problems());
        audit.record(AuditEvent.of(actor, "masterdata", "BP_TAXID_WARNING", "business_partner", number == null ? "(new)" : number).withAfter(java.util.Map.<String, Object>of("taxId", String.valueOf(blank(q.taxId())), "problems", String.join(" ", s.problems()))));
    }

    // ---- api for other modules ------------------------------------------------------------------------------

    @Override public boolean currencyExists(String code) { return code != null && store.currency(code).filter(Currency::active).isPresent(); }

    @Override public Optional<PartnerCard> partnerCard(String number) {
        return number == null ? Optional.empty() : store.partner(number).map(p -> new PartnerCard(p.number(), p.name(), p.taxId(), p.country(), p.city(), p.address(), p.email(), p.phone()));
    }

    @Override public Optional<String> materialDescription(String number) { return number == null ? Optional.empty() : store.material(number).map(Material::description); }

    @Override public Optional<Integer> currencyMinorUnits(String code) {
        return code == null ? Optional.empty() : store.currency(code).filter(Currency::active).map(Currency::minorUnits);
    }

    @Override public boolean uomExists(String code) { return code != null && store.uom(code).filter(Uom::active).isPresent(); }

    @Override public boolean businessPartnerExists(String number) { return number != null && store.partner(number).filter(BusinessPartner::active).isPresent(); }

    @Override public Optional<String> materialBaseUom(String number) { return number == null ? Optional.empty() : store.material(number).filter(Material::active).map(Material::baseUom); }

    @Override public boolean materialExists(String number) { return number != null && store.material(number).filter(Material::active).isPresent(); }

    @Override public boolean businessPartnerHasRole(String number, String role) {
        return number != null && role != null && store.partner(number).filter(BusinessPartner::active).filter(p -> p.roles().contains(role)).isPresent();
    }

    @Override
    public List<BusinessPartnerSummary> search(String query, String role, int limit) {
        return store.searchPartners(query, role, Math.max(1, Math.min(limit, 50))).stream().map(MasterDataService::summary).toList();
    }

    static BusinessPartnerSummary summary(BusinessPartner p) {
        return new BusinessPartnerSummary(p.number(), p.name(), p.kind(), p.country(), new TreeSet<>(p.roles()).stream().toList(), p.active());
    }

    // ---- exchange rates ---------------------------------------------------------------------------------------------

    static final Pattern RATE_TYPE = Pattern.compile("[A-Z0-9]{1,4}");
    static final java.math.BigDecimal MAX_RATE = new java.math.BigDecimal("9999999999");   // NUMERIC(20,10): 10 integer digits

    @Override
    public Optional<java.math.BigDecimal> rate(String from, String to, String rateType, java.time.LocalDate on) {
        if (from == null || to == null || on == null) return Optional.empty();
        if (from.equals(to)) return Optional.of(java.math.BigDecimal.ONE);
        String type = rateType == null ? STANDARD : rateType;
        Optional<java.math.BigDecimal> direct = store.rateOn(from, to, type, on).map(MasterDataModel.ExchangeRate::rate);
        if (direct.isPresent()) return direct;
        return store.rateOn(to, from, type, on).map(r -> java.math.BigDecimal.ONE.divide(r.rate(), 12, java.math.RoundingMode.HALF_EVEN));
    }

    public List<MasterDataModel.ExchangeRate> rates(String from, String to, String rateType, Integer limit) {
        int n = limit == null ? 100 : Math.max(1, Math.min(limit, MAX_LIMIT));
        return store.rates(blankToNull(from), blankToNull(to), blankToNull(rateType), n);
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    public record RateRequest(String fromCurrency, String toCurrency, String rateType, java.time.LocalDate validFrom, java.math.BigDecimal rate) {}

    @Transactional
    public MasterDataModel.ExchangeRate createRate(RateRequest q, String actor) {
        String type = q.rateType() == null || q.rateType().isBlank() ? STANDARD : q.rateType().trim();
        Validation v = Validation.start();
        v.require(q.fromCurrency() != null && currencyExists(q.fromCurrency()), "From-currency is missing or unknown.");
        v.require(q.toCurrency() != null && currencyExists(q.toCurrency()), "To-currency is missing or unknown.");
        v.require(q.fromCurrency() == null || !q.fromCurrency().equals(q.toCurrency()), "From- and to-currency must differ.");
        v.require(RATE_TYPE.matcher(type).matches(), "Rate type must be 1-4 capital letters or digits.");
        v.require(q.validFrom() != null, "Valid-from date is required.");
        v.require(q.rate() != null && q.rate().signum() > 0, "Rate must be greater than zero.");
        v.require(q.rate() == null || q.rate().compareTo(MAX_RATE) <= 0, "Rate is too large.");
        v.check();
        java.math.BigDecimal stored = CurrencyMath.storedScale(q.rate());
        v.require(stored.signum() > 0, "Rate is too small: it must be at least 0.0000000001.");
        v.check();
        MasterDataModel.ExchangeRate r = new MasterDataModel.ExchangeRate(q.fromCurrency(), q.toCurrency(), type, q.validFrom(), stored,
                Instant.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS), actor);
        if (!store.insertRate(r)) {
            throw new PlatformException.Conflict("A " + type + " rate " + q.fromCurrency() + "/" + q.toCurrency() + " valid from "
                    + q.validFrom() + " already exists; rates are history, add one with a later date.");
        }
        audit.record(AuditEvent.of(actor, "masterdata", "EXCHANGE_RATE_CREATED", "exchange_rate",
                q.fromCurrency() + "/" + q.toCurrency() + "/" + type + "/" + q.validFrom()).withDetail("rate " + stored.toPlainString()));
        return r;
    }

    // ---- currencies & units -----------------------------------------------------------------------------------

    public List<Currency> currencies() { return store.currencies(); }

    @Transactional
    public Currency createCurrency(String code, String name, Integer minorUnits, String actor) {
        Validation v = Validation.start();
        v.require(code != null && CURRENCY.matcher(code).matches(), "Currency code must be three capital letters (ISO 4217).");
        v.notBlank(name, "Name");
        v.require(minorUnits != null && minorUnits >= 0 && minorUnits <= 4, "Minor units must be between 0 and 4.");
        v.check();
        if (store.currency(code).isPresent()) throw new PlatformException.Conflict("Currency " + code + " already exists.");
        Currency c = new Currency(code, name.trim(), minorUnits, true);
        store.insertCurrency(c);
        audit.record(AuditEvent.of(actor, "masterdata", "CURRENCY_CREATED", "currency", code));
        return c;
    }

    public List<Uom> uoms() { return store.uoms(); }

    @Transactional
    public Uom createUom(String code, String name, String dimension, String actor) {
        Validation v = Validation.start();
        v.require(code != null && UOM.matcher(code).matches(), "Unit code must be 1-6 characters: capital letters and digits.");
        v.notBlank(name, "Name");
        v.require(dimension != null && DIMENSIONS.contains(dimension), "Dimension must be one of " + new TreeSet<>(DIMENSIONS));
        v.check();
        if (store.uom(code).isPresent()) throw new PlatformException.Conflict("Unit " + code + " already exists.");
        Uom u = new Uom(code, name.trim(), dimension, true);
        store.insertUom(u);
        audit.record(AuditEvent.of(actor, "masterdata", "UOM_CREATED", "uom", code));
        return u;
    }

    // ---- business partners ---------------------------------------------------------------------------------------

    public record PartnerRequest(String kind, String name, String taxId, String country, String email, String phone,
                                 String city, String address, List<String> roles, Boolean active, Integer version) {}

    public List<BusinessPartner> partners(String query, String role, Integer limit) {
        return store.searchPartners(query, role, limit == null ? 100 : Math.max(1, Math.min(limit, MAX_LIMIT)));
    }

    public BusinessPartner partner(String number) {
        return store.partner(number).orElseThrow(() -> new PlatformException.NotFound("Business partner not found."));
    }

    @Transactional
    public BusinessPartner createPartner(PartnerRequest q, String actor) {
        Set<String> roles = checkPartner(q, null);
        enforceTaxId(q, null, actor, null);
        if (governance != null) governance.onCreate(q, actor);
        String number = numbering.next(BP_RANGE, "*", 0);
        Instant now = clock.instant();
        BusinessPartner p = new BusinessPartner(number, q.kind(), q.name().trim(), blank(q.taxId()), blank(q.country()), blank(q.email()),
                blank(q.phone()), blank(q.city()), blank(q.address()), true, roles, now, actor, now, actor, 0);
        store.insertPartner(p);
        audit.record(AuditEvent.of(actor, "masterdata", "BP_CREATED", "business_partner", number).withAfter(snapshot(p)));
        return p;
    }

    @Override
    @Transactional
    public String createVendor(String name, String country, String taxId, String email, String actor) {
        return createPartner(new PartnerRequest("ORGANISATION", name, taxId, country, email, null, null, null, List.of("VENDOR"), null, null), actor).number();
    }

    @Override
    @Transactional
    public String createCustomer(String name, String country, String email, String phone, String actor) {
        return createPartner(new PartnerRequest("ORGANISATION", name, null, country, email, phone, null, null, List.of("CUSTOMER"), null, null), actor).number();
    }

    @Transactional
    @Override
    public void updateContact(String number, String field, String value, String actor) {
        BusinessPartner c = partner(number);
        String name = c.name(), email = c.email(), phone = c.phone();
        switch (field == null ? "" : field) {
            case "name" -> name = value;
            case "email" -> email = value;
            case "phone" -> phone = value;
            default -> throw new PlatformException.Invalid("Field " + field + " cannot be changed from a change request; only name, email and phone.");
        }
        updatePartner(number, new PartnerRequest(c.kind(), name, c.taxId(), c.country(), email, phone, c.city(), c.address(), new java.util.ArrayList<>(c.roles()), null, null), actor);
    }

    public BusinessPartner updatePartner(String number, PartnerRequest q, String actor) {
        BusinessPartner cur = partner(number);
        Set<String> roles = checkPartner(q, cur);
        enforceTaxId(q, cur, actor, number);
        BusinessPartner p = new BusinessPartner(number, cur.kind(), q.name().trim(), blank(q.taxId()), blank(q.country()), blank(q.email()),
                blank(q.phone()), blank(q.city()), blank(q.address()), q.active() == null ? cur.active() : q.active(), roles,
                cur.createdAt(), cur.createdBy(), clock.instant(), actor, q.version() == null ? cur.version() : q.version());
        if (!store.updatePartner(p)) throw new PlatformException.Conflict("The partner was changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(actor, "masterdata", "BP_UPDATED", "business_partner", number)
                .withBefore(snapshot(cur)).withAfter(snapshot(partner(number))));
        return partner(number);
    }

    Set<String> checkPartner(PartnerRequest q, BusinessPartner existing) {
        Validation v = Validation.start();
        if (existing == null) v.require(q.kind() != null && KINDS.contains(q.kind()), "Kind must be ORGANISATION or PERSON.");
        v.notBlank(q.name(), "Name");
        v.maxLength(q.name(), 200, "Name");
        v.maxLength(q.taxId(), 30, "Tax ID");
        v.require(blank(q.country()) == null || COUNTRY.matcher(q.country()).matches(), "Country must be a two-letter ISO code in capitals.");
        v.require(blank(q.email()) == null || EMAIL.matcher(q.email()).matches(), "Email address is not valid.");
        Set<String> roles = new TreeSet<>(q.roles() == null ? List.of() : q.roles());
        roles.stream().filter(r -> !BP_ROLES.contains(r)).forEach(r -> v.require(false, "Unknown role: " + r));
        v.require(!roles.isEmpty(), "Choose at least one role (customer, vendor, employee, bank).");
        v.check();
        return roles;
    }

    private static Map<String, Object> snapshot(BusinessPartner p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("number", p.number()); m.put("kind", p.kind()); m.put("name", p.name()); m.put("taxId", p.taxId());
        m.put("country", p.country()); m.put("email", p.email()); m.put("active", p.active());
        m.put("roles", new TreeSet<>(p.roles()).stream().toList());
        return m;
    }

    // ---- materials -----------------------------------------------------------------------------------------------

    public record MaterialRequest(String description, String materialType, String baseUom, Boolean active, Integer version) {}

    public List<Material> materials(String query, Integer limit) {
        return store.materials(query, limit == null ? 100 : Math.max(1, Math.min(limit, MAX_LIMIT)));
    }

    /** Validation shared by create and the CSV import dry run; throws 422 with every problem. */
    void checkNewMaterial(MaterialRequest q) {
        Validation v = Validation.start();
        v.notBlank(q.description(), "Description");
        v.maxLength(q.description(), 200, "Description");
        v.require(q.materialType() != null && MATERIAL_TYPES.contains(q.materialType()), "Material type must be one of " + new TreeSet<>(MATERIAL_TYPES));
        v.require(q.baseUom() != null && uomExists(q.baseUom()), "Base unit of measure does not exist or is inactive.");
        v.check();
    }

    @Transactional
    public Material createMaterial(MaterialRequest q, String actor) {
        checkNewMaterial(q);
        String number = numbering.next(MATERIAL_RANGE, "*", 0);
        Instant now = clock.instant();
        Material m = new Material(number, q.description().trim(), q.materialType(), q.baseUom(), true, now, actor, now, actor, 0);
        store.insertMaterial(m);
        audit.record(AuditEvent.of(actor, "masterdata", "MATERIAL_CREATED", "material", number));
        return m;
    }

    @Transactional
    public Material updateMaterial(String number, MaterialRequest q, String actor) {
        Material cur = store.material(number).orElseThrow(() -> new PlatformException.NotFound("Material not found."));
        Validation v = Validation.start();
        v.notBlank(q.description(), "Description");
        v.maxLength(q.description(), 200, "Description");
        v.check();
        Material m = new Material(number, q.description().trim(), cur.materialType(), cur.baseUom(),
                q.active() == null ? cur.active() : q.active(), cur.createdAt(), cur.createdBy(), clock.instant(), actor,
                q.version() == null ? cur.version() : q.version());
        if (!store.updateMaterial(m)) throw new PlatformException.Conflict("The material was changed by someone else; reload and retry.");
        audit.record(AuditEvent.of(actor, "masterdata", "MATERIAL_UPDATED", "material", number));
        return store.material(number).orElseThrow();
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
