package com.alphaxine.alphavyne.fi;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.FiAssetHook;
import com.alphaxine.alphavyne.fi.internal.service.FiDeprunHook;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** FiEnv + the document engine with the fixed-asset types and hooks. */
public class AssetEnv {
    public static final class FakeConfig implements ConfigApi {
        public final Map<String, Object> values = new LinkedHashMap<>();
        @Override public Optional<Object> value(String key, String scope) { return Optional.ofNullable(values.get(key)); }
        @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }
        @Override public long number(String key, String scope) { return value(key, scope).map(v -> ((Number) v).longValue()).orElse(0L); }
        @Override public boolean bool(String key, String scope) { return value(key, scope).map(Boolean.TRUE::equals).orElse(false); }
        @Override public List<String> stringList(String key, String scope) { return List.of(); }
    }

    public final FiEnv fi;
    public final InMemoryRecordStores records = new InMemoryRecordStores();
    public final NumberingService numbering;
    public final FakeConfig config = new FakeConfig();
    public final AssetService assets;
    public final DocEngineImpl engine;
    public final ReferenceService refs;
    public static final Principal FIN = new Principal("u1", "fin.user", "Fin", Set.of("fi.asset.read", "fi.asset.create", "fi.asset.update", "fi.asset.capitalise", "fi.asset.dispose",
            "fi.asset.revalue", "fi.asset.depreciate", "fi.deprun.read", "fi.deprun.create", "fi.deprun.update", "fi.assetclass.read", "fi.assetclass.update", "fi.assetregister.read"),
            Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));

    public AssetEnv() {
        config.values.put("fi.asset.allow_unsigned_rates", true);   // legacy tests use unsigned demo classes; the A-13 tests switch it off
        fi = new FiEnv().company("1000", "INR", null, 2026);
        numbering = new NumberingService(new InMemoryNumberRangeStore(), fi.audit);
        OutboxService outbox = new OutboxService(records, new ArrayList<>(), fi.clock);
        WorkflowService wf = new WorkflowService(records, numbering, fi.audit, fi.clock, List.of(new WorkflowPermissions()));
        assets = new AssetService(records, fi.posting, fi.links, fi.org, config);
        engine = new DocEngineImpl(List.of(new FiDocTypes()), List.of(new FiAssetHook(assets), new FiDeprunHook(assets)), records, numbering, fi.links, fi.audit, wf, outbox,
                fi.masterData, fi.org, fi.clock);
        refs = new ReferenceService(List.of(new FiDocTypes()), records, engine, fi.audit, fi.clock);
        for (var t : new FiDocTypes().docTypes()) numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "test");
    }

    public AssetEnv assetClass(String code, String method, Integer life, Integer rateBp) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", "Class " + code);
        if (method != null) f.put("defaultMethod", method);
        if (life != null) f.put("defaultLifeMonths", life.longValue());
        if (rateBp != null) f.put("defaultRateBp", rateBp.longValue());
        refs.create("fi", FiDocTypes.ASSET_CLASS, new ReferenceService.Change(code, true, f), FIN);
        return this;
    }

    public Doc asset(String cls, String date, long cost, long residual) { return asset(cls, date, cost, residual, Map.of()); }

    public Doc asset(String cls, String date, long cost, long residual, Map<String, Object> extra) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("assetClass", cls); h.put("description", "Asset (test)"); h.put("acquisitionDate", date); h.put("currency", "INR");
        h.put("acquisitionCost", cost); h.put("residualValue", residual);
        h.putAll(extra);
        return engine.create("fi", FiDocTypes.ASSET, h, null, FIN);
    }

    public Doc run(String period, String postingDate) {
        Doc r = engine.create("fi", FiDocTypes.DEPRUN, Map.of("companyCode", "1000", "period", period, "postingDate", postingDate), null, FIN);
        return engine.transition("fi", FiDocTypes.DEPRUN, r.number(), "post", Map.of(), FIN);
    }
}
