package com.alphaxine.alphavyne.qm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import com.alphaxine.alphavyne.qm.api.QmPermissions;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class QmConfig {
    @Bean
    public ModuleDescriptor qmModuleTile() {
        return new ModuleDescriptor("qm", "Quality Management (QM)", "Inspection plans, inspection lots at receipt and production, results, usage decision and non-conformance reports", "/qm", QmPermissions.MODULE_ACCESS, 90);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        /** Gap wave 4 (PPQM, A-2460..): every key ships off. */
        public static final String MASTCHAR = "qm.mastchar.enabled", PLAN_GROUP = "qm.plan.group_enabled", DEFECTS = "qm.defect.enabled", DEFECT_BLOCK_ACCEPT = "qm.defect.block_accept", DECISION_CODES = "qm.decision.codes_enabled",
                DECISION_AUTO = "qm.decision.auto_enabled", LOT_BATCH = "qm.lot.batch_enabled", NCR_TYPES = "qm.ncr.types_enabled", NCR_ITEMS = "qm.ncr.items_enabled", RESULT_UNITS = "qm.results.units_enabled";
        public static final String FOUR_EYES = "qm.decision.four_eyes", SPC_RULES = "qm.spc.rules", SPC_BASELINE = "qm.spc.baseline_subgroups", SUP_MINOR = "qm.supplier.penalty_minor_bp", SUP_MAJOR = "qm.supplier.penalty_major_bp",
                SUP_CRITICAL = "qm.supplier.penalty_critical_bp", SUP_TIER_A = "qm.supplier.tier_a_bp", SUP_TIER_B = "qm.supplier.tier_b_bp", BLOCK_OVERDUE = "qm.calibration.block_overdue",
                WARRANTY_MONTHS = "qm.warranty.default_months", NLP_PROVIDER = "qm.nlp.provider", NLP_SIMILARITY = "qm.nlp.min_similarity_bp", NLP_MIN_CLUSTER = "qm.nlp.min_cluster_size", VISION_PROVIDER = "qm.vision.provider", VISION_MIN_CONF = "qm.vision.min_confidence_bp", CAPA_REMIND_DAYS = "qm.capa.remind_days", VERIFY_DELIVERY = "qm.warranty.verify_delivery",
                DYNMOD_ENABLED = "qm.dynmod.enabled", DYNMOD_WINDOW = "qm.dynmod.window_days", AUTO_NCR = "qm.decision.auto_ncr", SPC_RULESET = "qm.spc.ruleset", NCR_AGEING = "qm.ncr.ageing_days", TREND_MONTHS = "qm.dashboard.trend_months", NLP_STOPWORDS = "qm.nlp.stopwords";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(MASTCHAR, ValueType.BOOLEAN, "Quality: inspection plan lines may name a master characteristic (name, type, limits, unit and method are copied from it and its revision is kept), an inspection method, an operation and a work centre. Off = those fields are refused (gap wave 4, A-2460)", false),
                    new ConfigKeySpec(PLAN_GROUP, ValueType.BOOLEAN, "Quality: an inspection plan may name a product family and then serves every material assigned to the family when the material has no plan of its own. Off = the family is refused and only the material's own plan is used (gap wave 4, A-2461)", false),
                    new ConfigKeySpec(DEFECTS, ValueType.BOOLEAN, "Quality: defects (catalog code, location, cause, class, quantity) can be recorded against an open inspection lot. Off = defect records are refused (gap wave 4, A-2462)", false),
                    new ConfigKeySpec(DEFECT_BLOCK_ACCEPT, ValueType.BOOLEAN, "Quality: a lot with a recorded critical defect cannot be accepted plainly; it is rejected or accepted with a documented deviation. Needs qm.defect.enabled (gap wave 4, A-2463)", false),
                    new ConfigKeySpec(DECISION_CODES, ValueType.BOOLEAN, "Quality: the usage decision may carry a catalog code (its outcome must match the decision), a quality score (basis points, from results and defects) and a follow-up action (open a non-conformance report). Off = codes and follow-up are refused (gap wave 4, A-2464)", false),
                    new ConfigKeySpec(DECISION_AUTO, ValueType.BOOLEAN, "Quality: a lot whose results are complete and all pass, with no recorded defect, can be accepted automatically by the system (flow action or the job qm-auto-decision); anything else stays for a person. Off = every lot needs a manual decision (gap wave 4, A-2465)", false),
                    new ConfigKeySpec(LOT_BATCH, ValueType.BOOLEAN, "Quality: an inspection lot carries the batch and serial number of the goods; batch status and where-used are available. Off = batch and serial fields are refused (gap wave 4, A-2466)", false),
                    new ConfigKeySpec(NCR_TYPES, ValueType.BOOLEAN, "Quality: a non-conformance report has a notification type (internal, vendor, customer complaint, 8D) with its own required data. Off = the type and customer fields are refused (gap wave 4, A-2467)", false),
                    new ConfigKeySpec(NCR_ITEMS, ValueType.BOOLEAN, "Quality: a non-conformance report can carry several items (defects, causes, tasks, activities); it cannot be closed while a task is open. Off = items are refused (gap wave 4, A-2467)", false),
                    new ConfigKeySpec(RESULT_UNITS, ValueType.BOOLEAN, "Quality: results can be recorded per sample unit; defective units are counted and compared with the acceptance number. Off = the action is refused (gap wave 4, A-2468)", false),
                    new ConfigKeySpec(FOUR_EYES, ValueType.BOOLEAN, "Quality: the user who recorded inspection results cannot take the usage decision on the same lot", false),
                    new ConfigKeySpec(SPC_RULES, ValueType.STRING, "SPC: control-chart rules that raise signals (comma-separated numbers 1 to 6: 1 beyond 3 sigma, 2 nine on one side, 3 six trending, 4 fourteen alternating, 5 two of three beyond 2 sigma, 6 four of five beyond 1 sigma)", "1,2,3,4,5,6"),
                    new ConfigKeySpec(SPC_BASELINE, ValueType.NUMBER, "SPC: number of first subgroups the control limits are computed from (0 = all subgroups); a parameter can set its own", 25L),
                    new ConfigKeySpec(SUP_MINOR, ValueType.NUMBER, "Supplier quality: deduction from the quality score per minor non-conformance in the period, in basis points", 100L),
                    new ConfigKeySpec(SUP_MAJOR, ValueType.NUMBER, "Supplier quality: deduction per major non-conformance, in basis points", 300L),
                    new ConfigKeySpec(SUP_CRITICAL, ValueType.NUMBER, "Supplier quality: deduction per critical non-conformance, in basis points", 1000L),
                    new ConfigKeySpec(SUP_TIER_A, ValueType.NUMBER, "Supplier quality: score at or above which the supplier is tier A, in basis points", 9500L),
                    new ConfigKeySpec(SUP_TIER_B, ValueType.NUMBER, "Supplier quality: score at or above which the supplier is tier B (below it, tier C), in basis points", 8500L),
                    new ConfigKeySpec(BLOCK_OVERDUE, ValueType.BOOLEAN, "Calibration: refuse measurements on an instrument that is overdue or was never calibrated (an instrument that failed its calibration is always refused)", true),
                    new ConfigKeySpec(VERIFY_DELIVERY, ValueType.BOOLEAN, "Warranty: a claim that names a delivery is checked against Sales (the delivery exists, has issued its goods, carries the material and belongs to the customer); the goods issue date starts the warranty", true),
                    new ConfigKeySpec(WARRANTY_MONTHS, ValueType.NUMBER, "Warranty: default warranty / defect-liability period in months when a claim does not state one", 12L),
                    new ConfigKeySpec(NLP_PROVIDER, ValueType.STRING, "Warranty clustering: provider id of the natural-language grouping (STUB = built-in lexical grouping, not a language model)", "STUB"),
                    new ConfigKeySpec(NLP_SIMILARITY, ValueType.NUMBER, "Warranty clustering: word-set similarity at or above which two descriptions belong together, in basis points", 3000L),
                    new ConfigKeySpec(NLP_MIN_CLUSTER, ValueType.NUMBER, "Warranty clustering: a group needs at least this many claims to count as a cluster", 2L),
                    new ConfigKeySpec(VISION_PROVIDER, ValueType.STRING, "Vision inspection: default provider id (STUB reads markers from the image reference; it does not look at images)", "STUB"),
                    new ConfigKeySpec(CAPA_REMIND_DAYS, ValueType.NUMBER, "CAPA: a corrective or preventive action is reminded to its owner this many days before it is due (and again when it is overdue)", 3L),
                    new ConfigKeySpec(DYNMOD_ENABLED, ValueType.BOOLEAN, "Quality: dynamic modification of incoming inspection by the supplier quality score (active dynamic modification rule sets: tightened or reduced sample, skipped receipts). Off = every receipt with a plan is inspected as the plan says", false),
                    new ConfigKeySpec(DYNMOD_WINDOW, ValueType.NUMBER, "Quality: days of decided receipts the supplier quality score is computed from for dynamic modification", 365L),
                    new ConfigKeySpec(AUTO_NCR, ValueType.BOOLEAN, "Quality: rejecting a lot opens a non-conformance report at once (it names the lot, material and supplier). Off = a person raises it from the lot", false),
                    new ConfigKeySpec(SPC_RULESET, ValueType.STRING, "SPC: code of the SPC rule set (reference data) used by parameters that do not name one; blank = the rules in qm.spc.rules", ""),
                    new ConfigKeySpec(NCR_AGEING, ValueType.STRING, "Quality dashboard: upper bounds in days of the non-conformance ageing buckets (comma-separated)", "7,30,60"),
                    new ConfigKeySpec(TREND_MONTHS, ValueType.NUMBER, "Quality dashboard: months shown in the rejection trend", 6L),
                    new ConfigKeySpec(NLP_STOPWORDS, ValueType.STRING, "Warranty clustering: extra words ignored when grouping defect descriptions (comma-separated, added to the built-in English list)", ""),
                    new ConfigKeySpec(VISION_MIN_CONF, ValueType.NUMBER, "Vision inspection: confidence at or above which a defect fails the item, in basis points; a lower-confidence defect goes to human review", 8000L));
        }
    }
}
