package com.alphaxine.alphavyne.crm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Lead scoring is a transparent points table (not a trained model); every weight is configuration. */
@Component
public class CrmConfigKeys implements ConfigKeyProvider {
    public static final String PTS_EMAIL = "crm.scoring.points_email", PTS_PHONE = "crm.scoring.points_phone", PTS_ORG = "crm.scoring.points_organisation", PTS_VALUE = "crm.scoring.points_value",
            VALUE_MIN = "crm.scoring.value_threshold", PTS_ACTIVITY = "crm.scoring.points_per_done_activity", ACTIVITY_CAP = "crm.scoring.activity_points_cap", HOT = "crm.scoring.hot_threshold", WARM = "crm.scoring.warm_threshold";
    public static final String COMMIT_FROM_BP = "crm.forecast.commit_from_bp", BEST_CASE_FROM_BP = "crm.forecast.best_case_from_bp";
    public static final String AT_RISK = "crm.sla.at_risk_percent";
    public static final String CH_INACTIVE_DAYS = "crm.churn.inactive_days", CH_OVERDUE_DAYS = "crm.churn.overdue_days", CH_NO_ORDER_DAYS = "crm.churn.no_order_days", CH_RENEWAL_DAYS = "crm.churn.renewal_window_days", CH_HIGH = "crm.churn.high_threshold", CH_MEDIUM = "crm.churn.medium_threshold", CH_PREFIX = "crm.churn.points_";
    public static final String SRC_PREFIX = "crm.scoring.source_";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PTS_EMAIL, ValueType.NUMBER, "Lead score: points for a given email address", 10L),
                new ConfigKeySpec(PTS_PHONE, ValueType.NUMBER, "Lead score: points for a given phone number", 5L),
                new ConfigKeySpec(PTS_ORG, ValueType.NUMBER, "Lead score: points for a given organisation", 5L),
                new ConfigKeySpec(PTS_VALUE, ValueType.NUMBER, "Lead score: points when the estimated value reaches the threshold", 20L),
                new ConfigKeySpec(VALUE_MIN, ValueType.NUMBER, "Lead score: estimated deal value (minor units) that earns the value points; 0 switches the rule off", 0L),
                new ConfigKeySpec(PTS_ACTIVITY, ValueType.NUMBER, "Lead score: points for each completed activity on the lead", 5L),
                new ConfigKeySpec(ACTIVITY_CAP, ValueType.NUMBER, "Lead score: most points activities can add", 20L),
                new ConfigKeySpec(SRC_PREFIX + "referral", ValueType.NUMBER, "Lead score: points for source REFERRAL", 30L),
                new ConfigKeySpec(SRC_PREFIX + "event", ValueType.NUMBER, "Lead score: points for source EVENT", 20L),
                new ConfigKeySpec(SRC_PREFIX + "web", ValueType.NUMBER, "Lead score: points for source WEB", 15L),
                new ConfigKeySpec(SRC_PREFIX + "campaign", ValueType.NUMBER, "Lead score: points for source CAMPAIGN", 15L),
                new ConfigKeySpec(SRC_PREFIX + "cold", ValueType.NUMBER, "Lead score: points for source COLD", 0L),
                new ConfigKeySpec(SRC_PREFIX + "other", ValueType.NUMBER, "Lead score: points for source OTHER", 0L),
                new ConfigKeySpec(COMMIT_FROM_BP, ValueType.NUMBER, "Forecast: an open opportunity with at least this stage win probability (basis points) is COMMIT unless its category is set by hand", 7500L),
                new ConfigKeySpec(BEST_CASE_FROM_BP, ValueType.NUMBER, "Forecast: from this stage win probability (basis points) an open opportunity is BEST_CASE (below it PIPELINE)", 5000L),
                new ConfigKeySpec(HOT, ValueType.NUMBER, "Lead score: from this score a lead is HOT", 60L),
                new ConfigKeySpec(AT_RISK, ValueType.NUMBER, "Service SLA: a ticket is AT RISK once this percentage of its response or resolution window has elapsed", 80L),
                new ConfigKeySpec(CH_INACTIVE_DAYS, ValueType.NUMBER, "Churn risk: days without a completed activity on the account before it counts as quiet", 90L),
                new ConfigKeySpec(CH_OVERDUE_DAYS, ValueType.NUMBER, "Churn risk: age in days of an open invoice that counts as overdue", 60L),
                new ConfigKeySpec(CH_NO_ORDER_DAYS, ValueType.NUMBER, "Churn risk: days since the last sales order before the account counts as not buying", 180L),
                new ConfigKeySpec(CH_RENEWAL_DAYS, ValueType.NUMBER, "Renewal risk: a recurring plan ending within this many days is up for renewal", 60L),
                new ConfigKeySpec(CH_HIGH, ValueType.NUMBER, "Churn risk: from this score the risk is HIGH", 60L),
                new ConfigKeySpec(CH_MEDIUM, ValueType.NUMBER, "Churn risk: from this score the risk is MEDIUM (below it LOW)", 30L),
                new ConfigKeySpec(CH_PREFIX + "quiet", ValueType.NUMBER, "Churn risk: points when the account is quiet", 20L),
                new ConfigKeySpec(CH_PREFIX + "overdue", ValueType.NUMBER, "Churn risk: points when an invoice is overdue", 20L),
                new ConfigKeySpec(CH_PREFIX + "tickets", ValueType.NUMBER, "Churn risk: points for open high or critical service tickets", 20L),
                new ConfigKeySpec(CH_PREFIX + "lost", ValueType.NUMBER, "Churn risk: points when an opportunity was lost recently and none is open", 15L),
                new ConfigKeySpec(CH_PREFIX + "no_order", ValueType.NUMBER, "Churn risk: points when the account has not ordered for a long time", 25L),
                new ConfigKeySpec(CH_PREFIX + "renewal", ValueType.NUMBER, "Renewal risk: points when a recurring plan is about to end or is suspended", 30L),
                new ConfigKeySpec(WARM, ValueType.NUMBER, "Lead score: from this score a lead is WARM (below it COLD)", 30L));
    }
}
