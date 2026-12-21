package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.Validation;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Org structure with org-scope enforcement: a user sees and changes only units whose company code (and, for
 * plant-level units, plant) is inside their scopes. Creating a company code needs unrestricted company-code scope.
 */
@Service
public class OrgService implements OrgDirectory {
    static final Pattern CODE4 = Pattern.compile("[A-Z0-9]{2,6}");
    static final Pattern CODE10 = Pattern.compile("[A-Z0-9]{2,10}");
    static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

    private final OrgStore store;
    private final MasterDataDirectory masterData;
    private final AuditLog audit;

    public OrgService(OrgStore store, MasterDataDirectory masterData, AuditLog audit) {
        this.store = store;
        this.masterData = masterData;
        this.audit = audit;
    }

    // ---- api ----------------------------------------------------------------------------------------------

    @Override public boolean companyCodeExists(String code) { return code != null && store.find(OrgUnitType.COMPANY_CODE, code).filter(OrgUnit::active).isPresent(); }

    @Override public Optional<String> companyCurrency(String code) {
        return code == null ? Optional.empty() : store.find(OrgUnitType.COMPANY_CODE, code).filter(OrgUnit::active).map(OrgUnit::currency);
    }

    @Override public boolean plantExists(String code) { return code != null && store.find(OrgUnitType.PLANT, code).filter(OrgUnit::active).isPresent(); }

    @Override public boolean costCentreExists(String code) { return code != null && store.find(OrgUnitType.COST_CENTRE, code).filter(OrgUnit::active).isPresent(); }

    @Override public boolean profitCentreExists(String code) { return code != null && store.find(OrgUnitType.PROFIT_CENTRE, code).filter(OrgUnit::active).isPresent(); }

    // ---- scope ----------------------------------------------------------------------------------------------

    static boolean visible(Principal who, OrgUnit u) {
        if (!who.canAccess(Principal.SCOPE_COMPANY_CODE, u.companyCode())) return false;
        return switch (u.type()) {
            case PLANT -> who.canAccess(Principal.SCOPE_PLANT, u.code());
            case STORAGE_LOCATION -> who.canAccess(Principal.SCOPE_PLANT, u.parentCode());
            default -> true;
        };
    }

    public List<OrgUnit> list(OrgUnitType type, Principal who) {
        return store.list(type).stream().filter(u -> visible(who, u)).toList();
    }

    // ---- writes -----------------------------------------------------------------------------------------------

    public record UnitRequest(String type, String code, String name, String parentCode, String country, String currency, Boolean active) {}

    @Transactional
    public OrgUnit create(UnitRequest q, Principal who) {
        OrgUnit u = prepare(q, who);
        store.insert(u);
        audit.record(AuditEvent.of(who.username(), "org", "UNIT_CREATED", u.type().name().toLowerCase(), u.key()).withAfter(snapshot(u)));
        return u;
    }

    /** Every check of {@link #create} (validation, scope, duplicate) without writing: used by the create path and by the data-migration dry run. */
    public OrgUnit prepare(UnitRequest q, Principal who) {
        OrgUnitType type = OrgUnitType.parse(q.type());
        Validation v = Validation.start();
        v.require(type != null, "Unknown unit type.");
        v.notBlank(q.name(), "Name");
        v.maxLength(q.name(), 100, "Name");
        if (type == null) v.check();      // type-specific rules cannot be evaluated without a type
        v.require(q.code() != null && (type == OrgUnitType.COST_CENTRE || type == OrgUnitType.PROFIT_CENTRE ? CODE10 : CODE4).matcher(q.code()).matches(),
                "Code must be capital letters and digits (" + (type == OrgUnitType.COST_CENTRE || type == OrgUnitType.PROFIT_CENTRE ? "2-10" : "2-6") + " characters).");
        boolean needsCountry = type == OrgUnitType.COMPANY_CODE || type == OrgUnitType.PLANT;
        v.require(!needsCountry || (q.country() != null && COUNTRY.matcher(q.country()).matches()), "Country must be a two-letter ISO code in capitals.");
        if (type != OrgUnitType.COMPANY_CODE) v.notBlank(q.parentCode(), parentLabel(type));
        if (type == OrgUnitType.COMPANY_CODE) {
            v.require(q.currency() != null && masterData.currencyExists(q.currency()), "Currency is not an active currency in master data.");
        }
        v.check();

        String companyCode;
        switch (type) {
            case COMPANY_CODE -> {
                if (!who.unrestricted(Principal.SCOPE_COMPANY_CODE)) throw new PlatformException.Forbidden("Creating a company code needs access to all company codes.");
                companyCode = q.code();
            }
            case STORAGE_LOCATION -> {
                OrgUnit plant = store.find(OrgUnitType.PLANT, q.parentCode()).filter(OrgUnit::active)
                        .orElseThrow(() -> new PlatformException.Invalid("Plant " + q.parentCode() + " does not exist or is inactive."));
                companyCode = plant.companyCode();
            }
            default -> {
                store.find(OrgUnitType.COMPANY_CODE, q.parentCode()).filter(OrgUnit::active)
                        .orElseThrow(() -> new PlatformException.Invalid("Company code " + q.parentCode() + " does not exist or is inactive."));
                companyCode = q.parentCode();
            }
        }
        String key = OrgUnit.keyOf(type, q.parentCode(), q.code());
        OrgUnit u = new OrgUnit(type, key, q.code(), q.name().trim(), type == OrgUnitType.COMPANY_CODE ? null : q.parentCode(),
                companyCode, needsCountry ? q.country() : null, type == OrgUnitType.COMPANY_CODE ? q.currency() : null, true);
        requireScope(who, u);
        if (store.find(type, key).isPresent()) throw new PlatformException.Conflict(type + " " + key + " already exists.");
        return u;
    }

    public record UnitUpdate(String name, String country, Boolean active) {}

    @Transactional
    public OrgUnit update(OrgUnitType type, String key, UnitUpdate q, Principal who) {
        OrgUnit cur = store.find(type, key).orElseThrow(() -> new PlatformException.NotFound("Unit not found."));
        requireScope(who, cur);
        Validation v = Validation.start();
        String name = q.name() == null ? cur.name() : q.name().trim();
        v.notBlank(name, "Name");
        v.maxLength(name, 100, "Name");
        String country = q.country() == null ? cur.country() : q.country();
        boolean hasCountry = type == OrgUnitType.COMPANY_CODE || type == OrgUnitType.PLANT;
        v.require(!hasCountry || (country != null && COUNTRY.matcher(country).matches()), "Country must be a two-letter ISO code in capitals.");
        boolean active = q.active() == null ? cur.active() : q.active();
        v.check();
        if (cur.active() && !active && store.hasActiveChildren(type, key)) {
            throw new PlatformException.Invalid("Deactivate the active units below " + key + " first.");
        }
        OrgUnit n = new OrgUnit(type, key, cur.code(), name, cur.parentCode(), cur.companyCode(), hasCountry ? country : null, cur.currency(), active);
        store.update(n);
        audit.record(AuditEvent.of(who.username(), "org", "UNIT_UPDATED", type.name().toLowerCase(), key).withBefore(snapshot(cur)).withAfter(snapshot(n)));
        return n;
    }

    private static void requireScope(Principal who, OrgUnit u) {
        if (!visible(who, u)) throw new PlatformException.Forbidden("Outside your organisational scope: " + u.type() + " " + u.key() + ".");
    }

    private static String parentLabel(OrgUnitType t) { return t == OrgUnitType.STORAGE_LOCATION ? "Plant" : "Company code"; }

    private static Map<String, Object> snapshot(OrgUnit u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", u.key()); m.put("name", u.name()); m.put("parent", u.parentCode()); m.put("companyCode", u.companyCode());
        m.put("country", u.country()); m.put("currency", u.currency()); m.put("active", u.active());
        return m;
    }
}
