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
        public static final String FOUR_EYES = "qm.decision.four_eyes", SPC_RULES = "qm.spc.rules", SPC_BASELINE = "qm.spc.baseline_subgroups", SUP_MINOR = "qm.supplier.penalty_minor_bp", SUP_MAJOR = "qm.supplier.penalty_major_bp",
                SUP_CRITICAL = "qm.supplier.penalty_critical_bp", SUP_TIER_A = "qm.supplier.tier_a_bp", SUP_TIER_B = "qm.supplier.tier_b_bp", BLOCK_OVERDUE = "qm.calibration.block_overdue",
                WARRANTY_MONTHS = "qm.warranty.default_months", NLP_PROVIDER = "qm.nlp.provider", NLP_SIMILARITY = "qm.nlp.min_similarity_bp", NLP_MIN_CLUSTER = "qm.nlp.min_cluster_size", VISION_PROVIDER = "qm.vision.provider", VISION_MIN_CONF = "qm.vision.min_confidence_bp", CAPA_REMIND_DAYS = "qm.capa.remind_days", VERIFY_DELIVERY = "qm.warranty.verify_delivery";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(FOUR_EYES, ValueType.BOOLEAN, "Quality: the user who recorded inspection results cannot take the usage decision on the same lot", false),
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
                    new ConfigKeySpec(VISION_MIN_CONF, ValueType.NUMBER, "Vision inspection: confidence at or above which a defect fails the item, in basis points; a lower-confidence defect goes to human review", 8000L));
        }
    }
}
