package com.alphaxine.alphavyne.src.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class SrcConfigKeys implements ConfigKeyProvider {
    public static final String W_PRICE = "src.score.weight_price_bp", W_TECH = "src.score.weight_technical_bp", W_DELIVERY = "src.score.weight_delivery_bp",
            W_SUSTAIN = "src.score.weight_sustainability_bp", W_PERF = "src.score.weight_performance_bp";
    public static final String REQUIRE_QUALIFIED = "src.invite.require_qualified", REQUIRE_DOCS = "src.onboarding.require_documents", REQUIRE_COMPLIANCE = "src.onboarding.require_compliance_check",
            EXPIRY_DAYS = "src.contract.expiry_alert_days", REQUIRE_SIGNATURES = "src.contract.require_signatures",
            AUC_WINDOW = "src.auction.extend_window_minutes", AUC_EXTEND = "src.auction.extend_minutes", AUC_MAX_EXT = "src.auction.max_extensions",
            RISK_FIN = "src.risk.weight_financial_bp", RISK_GEO = "src.risk.weight_country_bp", RISK_ESG = "src.risk.weight_esg_bp", RISK_SINGLE = "src.risk.weight_single_source_bp",
            RISK_MEDIUM = "src.risk.medium_min", RISK_HIGH = "src.risk.high_min", SINGLE_SHARE = "src.risk.single_source_share_pct", RISK_MONTHS = "src.risk.spend_months",
            PERF_OTIF = "src.perf.weight_otif_bp", PERF_QUALITY = "src.perf.weight_quality_bp", PERF_RESPONSE = "src.perf.weight_responsiveness_bp", PERF_A = "src.perf.tier_a_min", PERF_B = "src.perf.tier_b_min",
            MAVERICK_TOL = "src.maverick.price_tolerance_bp",
            SL_QUALIFIED = "src.shortlist.points_qualified", SL_PENDING = "src.shortlist.points_pending", SL_SUSPENDED = "src.shortlist.points_suspended", SL_CATEGORY = "src.shortlist.points_category_match",
            SL_SUPPLIED = "src.shortlist.points_supplied_before", SL_CONTRACT = "src.shortlist.points_contract", SL_SCORECARD_PCT = "src.shortlist.scorecard_weight_pct", SL_HIGH_RISK = "src.shortlist.points_high_risk",
            SL_MEDIUM_RISK = "src.shortlist.points_medium_risk", SL_COMPLIANCE = "src.shortlist.points_compliance_flag";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(W_PRICE, ValueType.NUMBER, "Bid scoring: weight of the price score in basis points (the five weights must add up to 10000)", 6000L),
                new ConfigKeySpec(W_TECH, ValueType.NUMBER, "Bid scoring: weight of the technical score (evaluator score or questionnaire result) in basis points", 3000L),
                new ConfigKeySpec(W_DELIVERY, ValueType.NUMBER, "Bid scoring: weight of the delivery (lead time) score in basis points", 1000L),
                new ConfigKeySpec(W_SUSTAIN, ValueType.NUMBER, "Bid scoring: weight of the sustainability score (ESG score of the supplier profile) in basis points; 0 = not used", 0L),
                new ConfigKeySpec(W_PERF, ValueType.NUMBER, "Bid scoring: weight of the supplier performance score (latest scorecard) in basis points; 0 = not used", 0L),
                new ConfigKeySpec(REQUIRE_QUALIFIED, ValueType.BOOLEAN, "Only suppliers whose profile is QUALIFIED can be invited to a sourcing event or auction", false),
                new ConfigKeySpec(REQUIRE_DOCS, ValueType.BOOLEAN, "A supplier registration can only be approved when every required document type (Admin Console, supplier document types) has a verified, unexpired document", true),
                new ConfigKeySpec(REQUIRE_COMPLIANCE, ValueType.BOOLEAN, "A supplier registration can only be approved after a compliance check with the result CLEAR", false),
                new ConfigKeySpec(EXPIRY_DAYS, ValueType.STRING, "Contracts: alert when a contract ends within each of these many days (comma-separated)", "90,60,30"),
                new ConfigKeySpec(REQUIRE_SIGNATURES, ValueType.BOOLEAN, "A contract can only be activated after both parties have signed it (a click-to-sign record, not a qualified e-signature)", false),
                new ConfigKeySpec(AUC_WINDOW, ValueType.NUMBER, "Auction overtime: a bid in the last this-many minutes extends the auction", 5L),
                new ConfigKeySpec(AUC_EXTEND, ValueType.NUMBER, "Auction overtime: minutes added by such a bid", 5L),
                new ConfigKeySpec(AUC_MAX_EXT, ValueType.NUMBER, "Auction overtime: the most extensions per round", 5L),
                new ConfigKeySpec(RISK_FIN, ValueType.NUMBER, "Supplier risk: weight of the financial-health signal in basis points (the four risk weights must add up to 10000)", 3000L),
                new ConfigKeySpec(RISK_GEO, ValueType.NUMBER, "Supplier risk: weight of the country (geopolitical) signal in basis points", 2000L),
                new ConfigKeySpec(RISK_ESG, ValueType.NUMBER, "Supplier risk: weight of the ESG and compliance signal in basis points", 2000L),
                new ConfigKeySpec(RISK_SINGLE, ValueType.NUMBER, "Supplier risk: weight of the single-source dependency signal in basis points", 3000L),
                new ConfigKeySpec(RISK_MEDIUM, ValueType.NUMBER, "Supplier risk: score at or above which a supplier is MEDIUM risk (0-100)", 35L),
                new ConfigKeySpec(RISK_HIGH, ValueType.NUMBER, "Supplier risk: score at or above which a supplier is HIGH risk (0-100)", 65L),
                new ConfigKeySpec(SINGLE_SHARE, ValueType.NUMBER, "Supplier risk: a supplier that received at least this percentage of the spend on a material counts as its single source", 90L),
                new ConfigKeySpec(RISK_MONTHS, ValueType.NUMBER, "Supplier risk and analytics: months of purchasing history that count", 12L),
                new ConfigKeySpec(PERF_OTIF, ValueType.NUMBER, "Scorecard: weight of on-time-in-full delivery in basis points (the three weights must add up to 10000)", 5000L),
                new ConfigKeySpec(PERF_QUALITY, ValueType.NUMBER, "Scorecard: weight of the quality acceptance rate in basis points", 3500L),
                new ConfigKeySpec(PERF_RESPONSE, ValueType.NUMBER, "Scorecard: weight of responsiveness to sourcing invitations in basis points", 1500L),
                new ConfigKeySpec(PERF_A, ValueType.NUMBER, "Scorecard: overall score at or above which the tier is A (0-100)", 85L),
                new ConfigKeySpec(PERF_B, ValueType.NUMBER, "Scorecard: overall score at or above which the tier is B (below it: C)", 70L),
                new ConfigKeySpec(MAVERICK_TOL, ValueType.NUMBER, "Contract compliance: an order price this many basis points above the contract price is a price deviation", 100L),
                new ConfigKeySpec(SL_QUALIFIED, ValueType.NUMBER, "Supplier shortlist: points for a QUALIFIED supplier profile", 30L),
                new ConfigKeySpec(SL_PENDING, ValueType.NUMBER, "Supplier shortlist: points for a supplier whose qualification is pending", 5L),
                new ConfigKeySpec(SL_SUSPENDED, ValueType.NUMBER, "Supplier shortlist: points (normally negative) for a suspended supplier", -20L),
                new ConfigKeySpec(SL_CATEGORY, ValueType.NUMBER, "Supplier shortlist: points when the supplier's category matches the one sourced", 15L),
                new ConfigKeySpec(SL_SUPPLIED, ValueType.NUMBER, "Supplier shortlist: points when the supplier has delivered the material before", 15L),
                new ConfigKeySpec(SL_CONTRACT, ValueType.NUMBER, "Supplier shortlist: points when the supplier holds an active contract covering the material", 10L),
                new ConfigKeySpec(SL_SCORECARD_PCT, ValueType.NUMBER, "Supplier shortlist: percentage of the overall scorecard score (0-100) added as points", 35L),
                new ConfigKeySpec(SL_HIGH_RISK, ValueType.NUMBER, "Supplier shortlist: points (normally negative) for a HIGH risk tier", -30L),
                new ConfigKeySpec(SL_MEDIUM_RISK, ValueType.NUMBER, "Supplier shortlist: points (normally negative) for a MEDIUM risk tier", -10L),
                new ConfigKeySpec(SL_COMPLIANCE, ValueType.NUMBER, "Supplier shortlist: points (normally negative) for an open compliance concern on the profile", -25L));
    }
}
