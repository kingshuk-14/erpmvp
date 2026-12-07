package com.alphaxine.alphavyne.plm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PlmConfigKeys implements ConfigKeyProvider {
    public static final String REQUIRE_CHANGE = "plm.bom.require_change_for_revision";
    public static final String DOC_SEPARATE_SIGNER = "plm.doc.esign_separate_from_author", DOC_BLOCK_OPEN_MARKUPS = "plm.doc.block_release_open_markups", VAULT_MAX_BYTES = "plm.vault.max_bytes";
    public static final String MBOM_GATES = "plm.mbom.gates", MBOM_REQUIRE_PUBLISHED = "plm.mbom.require_transformation_for_release", MBOM_SEPARATE_REVIEWERS = "plm.mbom.separate_reviewers";
    public static final String STD_BLOCK_DEPRECATED = "plm.stdparts.block_deprecated_at_release";
    public static final String RTM_EVIDENCE_STATUSES = "plm.rtm.passing_statuses";
    public static final String AI_PROVIDER = "plm.ai.provider", AI_ALLOW_EXTERNAL = "plm.ai.allow_external", AI_MIN_CONFIDENCE_BP = "plm.ai.min_confidence_bp";
    public static final String ASBUILT_BLOCK_DEVIATIONS = "plm.asbuilt.block_seal_with_unresolved_deviations", REQUIRE_REQUEST = "plm.change.require_request", FREEZE_REQUIRES_CHANGE = "plm.baseline.require_change_to_release";

    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(new ConfigKeySpec(AI_PROVIDER, ValueType.STRING, "AI assistance (BOM extraction from 3D models, generative-design suggestions): provider id (STUB = built-in rules, not a model; NONE = deterministic reading only for BOM extraction)", "STUB"),
                new ConfigKeySpec(AI_ALLOW_EXTERNAL, ValueType.BOOLEAN, "AI assistance: allow a provider that sends data outside the network (off by default; see approvals A-10, A-224)", false),
                new ConfigKeySpec(AI_MIN_CONFIDENCE_BP, ValueType.NUMBER, "BOM extraction: candidate lines with a confidence below this (basis points) are flagged for review", 6000L),
                new ConfigKeySpec(REQUIRE_CHANGE, ValueType.BOOLEAN, "Product master: releasing a new BOM or routing version for a product that already has a released one needs an approved engineering change", false),
                new ConfigKeySpec(DOC_SEPARATE_SIGNER, ValueType.BOOLEAN, "Document control: the person who signs a release (click-to-sign record, not a qualified e-signature) may not be the author of the revision being released", true),
                new ConfigKeySpec(DOC_BLOCK_OPEN_MARKUPS, ValueType.BOOLEAN, "Document control: a document with open markups or redlines cannot be released", true),
                new ConfigKeySpec(VAULT_MAX_BYTES, ValueType.NUMBER, "Document vault: largest file accepted for one revision, in bytes", 5000000L),
                new ConfigKeySpec(MBOM_GATES, ValueType.STRING_LIST, "EBOM to MBOM: the review gates every transformation must pass before the manufacturing BOM is published, in order of listing", List.of("ENGINEERING", "MANUFACTURING", "QUALITY")),
                new ConfigKeySpec(MBOM_REQUIRE_PUBLISHED, ValueType.BOOLEAN, "EBOM to MBOM: a manufacturing BOM created from an engineering BOM can only be released after its transformation has passed every gate and been published", true),
                new ConfigKeySpec(MBOM_SEPARATE_REVIEWERS, ValueType.BOOLEAN, "EBOM to MBOM: each gate is decided by a different person, and not by the person who prepared the transformation", true),
                new ConfigKeySpec(STD_BLOCK_DEPRECATED, ValueType.BOOLEAN, "Standard parts: releasing a BOM that uses a deprecated or obsolete standard part is refused", true),
                new ConfigKeySpec(RTM_EVIDENCE_STATUSES, ValueType.STRING_LIST, "Requirements traceability: document statuses that count as passing test evidence", List.of("ACCEPTED", "PASSED", "RELEASED", "APPROVED", "COMPLETED", "CLOSED", "SETTLED")),
                new ConfigKeySpec(ASBUILT_BLOCK_DEVIATIONS, ValueType.BOOLEAN, "As-built record: sealing is refused while a deviation from the as-designed BOM has no recorded disposition", true),
                new ConfigKeySpec(REQUIRE_REQUEST, ValueType.BOOLEAN, "Engineering change: a change can only be created from an accepted engineering change request", false),
                new ConfigKeySpec(FREEZE_REQUIRES_CHANGE, ValueType.BOOLEAN, "Design freeze: releasing a new BOM or routing version of a product with a frozen baseline needs an approved engineering change that names it", true));
    }
}
