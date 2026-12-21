package com.alphaxine.alphavyne.platform.privacy.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Lives in platform.privacy (compliance evidence) because platform.ops must not depend on the record engine; its records are kept in the ops schema. Restore and disaster-recovery drill log (PLATFORM-128, 129): what was tried, when, the measured recovery point and time, and a sign-off by a second person. The drill itself is held outside the application (ops/restore-drill.sh, DEPLOYMENT.md). */
@Component
public class OpsDrillTypes implements DocTypeProvider {
    public static final String MODULE = "ops", DRILL = "DRILL", DRILLS_ENABLED = "ops.drill.enabled", DRILL_MAX_AGE = "ops.drill.max_age_days";
    public static final String[] DRILL_TYPES = {"BACKUP_RESTORE", "DR_FAILOVER", "OBJECT_RESTORE"};

    @Override public List<DocType> docTypes() {
        DocType drill = DocType.of(MODULE, DRILL, "Restore or recovery drill").prefix("DR").statuses("RECORDED", "SIGNED_OFF").initial("RECORDED").editable("RECORDED").company(null).date(null).currency(null)
                .field(Field.enumOf("drillType", "What was tried", true, DRILL_TYPES)).field(new Field("heldOn", "Held on", Type.DATE, true)).field(Field.enumOf("result", "Result", true, "PASSED", "PASSED_WITH_FINDINGS", "FAILED"))
                .field(new Field("rpoMinutes", "Data loss measured, minutes (recovery point achieved)", Type.NUMBER, false)).field(new Field("rtoMinutes", "Time to recover measured, minutes (recovery time achieved)", Type.NUMBER, false))
                .field(new Field("evidence", "Evidence (ticket, log or restore-drill output reference)", Type.TEXT, true)).field(new Field("findings", "Findings and follow-up (required unless it passed)", Type.TEXTAREA, false)).field(new Field("recordedBy", "Recorded by (set by the system)", Type.TEXT, false))
                .field(new Field("signedOffBy", "Signed off by (set by the system)", Type.TEXT, false))
                .transition(new DocType.Transition("signoff", "Sign off (not the person who recorded it)", List.of("RECORDED"), "SIGNED_OFF", "ops.drill.signoff")).build();
        return List.of(drill);
    }

    @Override public List<RefKind> refKinds() { return List.of(); }
}
