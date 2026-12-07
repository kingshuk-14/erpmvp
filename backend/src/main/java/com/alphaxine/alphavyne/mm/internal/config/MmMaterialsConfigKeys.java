package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration of material classification, e-catalogues and punch-out (MM-001, MM-010). */
@Component
public class MmMaterialsConfigKeys implements ConfigKeyProvider {
    public static final String PUNCHOUT_PROVIDER = "mm.punchout.provider", CATALOG_MAX_ROWS = "mm.catalogue.max_import_rows", CLASS_SEARCH_LIMIT = "mm.classification.search_limit",
            VENDOR_GATE = "mm.vendor.gate", VENDOR_MIN_TIER = "mm.vendor.min_tier", VENDOR_MAX_RISK = "mm.vendor.max_risk_tier", VENDOR_REQUIRE = "mm.vendor.require_scorecard", INVITE_MAX = "mm.sourcing.auto_invite_max", DEADLINE_DAYS = "mm.sourcing.default_deadline_days", SUBCON_OVERISSUE = "mm.subcontract.overissue_tolerance_bp",
            TRADE_BLOCK = "mm.trade.block_clearance_on_failed_check", FC_MONTHS = "mm.forecast.history_months", FC_METHOD = "mm.forecast.method", FC_N = "mm.forecast.moving_average_months", FC_ALPHA = "mm.forecast.smoothing_alpha_bp",
            FC_SEASON = "mm.forecast.season_length", FC_PROVIDER = "mm.forecast.ml_provider", RISK_PROVIDER = "mm.supplierrisk.external_provider", RISK_W_PERF = "mm.supplierrisk.weight_performance_bp", RISK_W_SRC = "mm.supplierrisk.weight_sourcing_bp", RISK_W_EXT = "mm.supplierrisk.weight_external_bp", RISK_MED = "mm.supplierrisk.medium_from", RISK_HIGH = "mm.supplierrisk.high_from";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(PUNCHOUT_PROVIDER, ValueType.STRING, "Punch-out: default provider id (STUB = built-in canned cart, contacts nobody; real cXML/OCI adapters need approval A-120)", "STUB"),
                new ConfigKeySpec(CATALOG_MAX_ROWS, ValueType.NUMBER, "E-catalogue: most rows accepted in one import file", 5000L),
                new ConfigKeySpec(CLASS_SEARCH_LIMIT, ValueType.NUMBER, "Classification: most materials returned by one characteristic search", 200L),
                new ConfigKeySpec(VENDOR_GATE, ValueType.STRING, "Vendor evaluation at order release: OFF (nothing checked), WARN (the standing is recorded on the order) or BLOCK (a vendor below the thresholds cannot be released to)", "OFF"),
                new ConfigKeySpec(VENDOR_MIN_TIER, ValueType.STRING, "Vendor evaluation: lowest acceptable scorecard tier (A best, then B, then C)", "B"),
                new ConfigKeySpec(VENDOR_MAX_RISK, ValueType.STRING, "Vendor evaluation: highest acceptable risk tier (LOW, MEDIUM or HIGH)", "MEDIUM"),
                new ConfigKeySpec(VENDOR_REQUIRE, ValueType.BOOLEAN, "Vendor evaluation: a vendor without any current scorecard counts as below the threshold", false),
                new ConfigKeySpec(INVITE_MAX, ValueType.NUMBER, "Sourcing from a requisition: most qualified vendors invited automatically", 5L),
                new ConfigKeySpec(DEADLINE_DAYS, ValueType.NUMBER, "Sourcing from a requisition: default days from today to the response deadline", 14L),
                new ConfigKeySpec(SUBCON_OVERISSUE, ValueType.NUMBER, "Subcontracting: components issued above the requirement (quantity per unit times ordered quantity) that are tolerated, in basis points", 0L),
                new ConfigKeySpec(TRADE_BLOCK, ValueType.BOOLEAN, "Trade files: a shipment file cannot be marked cleared while a BLOCK check fails", true),
                new ConfigKeySpec(FC_MONTHS, ValueType.NUMBER, "Forecast: months of issue history used", 24L),
                new ConfigKeySpec(FC_METHOD, ValueType.STRING, "Forecast: default method (MOVING_AVERAGE, EXPONENTIAL, SEASONAL or ML)", "MOVING_AVERAGE"),
                new ConfigKeySpec(FC_N, ValueType.NUMBER, "Forecast: months averaged by the moving average", 3L),
                new ConfigKeySpec(FC_ALPHA, ValueType.NUMBER, "Forecast: smoothing factor of the exponential method in basis points (3000 = 0.3)", 3000L),
                new ConfigKeySpec(FC_SEASON, ValueType.NUMBER, "Forecast: season length in months of the seasonal baseline", 12L),
                new ConfigKeySpec(FC_PROVIDER, ValueType.STRING, "Forecast: provider id of the ML adapter used by method ML (STUB = straight-line trend, not a trained model)", "STUB"),
                new ConfigKeySpec(RISK_PROVIDER, ValueType.STRING, "Supplier risk: provider id of the external risk feed (STUB reads the signals typed in under External risk signals)", "STUB"),
                new ConfigKeySpec(RISK_W_PERF, ValueType.NUMBER, "Supplier risk: weight of the delivery and quality performance, in basis points (the three weights must add up to 10000)", 4000L),
                new ConfigKeySpec(RISK_W_SRC, ValueType.NUMBER, "Supplier risk: weight of the sourcing risk snapshot (financial, country, ESG, single source), in basis points", 4000L),
                new ConfigKeySpec(RISK_W_EXT, ValueType.NUMBER, "Supplier risk: weight of the external signal, in basis points", 2000L),
                new ConfigKeySpec(RISK_MED, ValueType.NUMBER, "Supplier risk: combined score from which the tier is MEDIUM", 35L),
                new ConfigKeySpec(RISK_HIGH, ValueType.NUMBER, "Supplier risk: combined score from which the tier is HIGH", 60L));
    }
}
