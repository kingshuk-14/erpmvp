package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A-761: PJ-nnn/WBS is the documented convention; a line without a WBS on a project with more than one leaf is WARNED about (never blocked), visible to the delivery head in the labour preview. */
class Wave9TimesheetWbsTest {
    @Test void aLineWithoutAWbsOnAMultiLeafProjectIsAWarningNotARefusal() {
        var x = new Wave8GradeCostTest.Fix();
        String bare = x.project.number();
        Doc t = x.sheet(x.anna, "2026-11-16", bare, x.prj().act("1.1"), x.prj().act("1.2"));   // first day: no WBS; the sheet is saved, submitted and approved all the same
        x.approve(t);
        Map<String, Object> pv = x.preview();
        assertEquals(8_000L, ((Number) pv.get("unallocatedHoursMilli")).longValue(), "8 hours on the bare project number");
        @SuppressWarnings("unchecked") List<Object> w = (List<Object>) pv.get("warnings");
        assertEquals(1, w.size());
        assertTrue(w.get(0).toString().contains(bare + "/<WBS element>") && w.get(0).toString().contains("2 leaf"), w.get(0).toString());
        assertEquals(23_500L, ((Number) pv.get("totalHoursMilli")).longValue(), "the hours are still reported");
    }

    @Test void noWarningWhenEveryLineNamesAWbsAndTheHelpTextDocumentsTheConvention() {
        var x = new Wave8GradeCostTest.Fix();
        x.approve(x.sheet(x.anna, x.prj()));
        Map<String, Object> pv = x.preview();
        assertEquals(0L, ((Number) pv.get("unallocatedHoursMilli")).longValue());
        assertTrue(((List<?>) pv.get("warnings")).isEmpty());
        var ts = new HcmDocTypes().docTypes().stream().filter(d -> d.kind().equals(HcmDocTypes.TIMESHEET)).findFirst().orElseThrow();
        var act = ts.lineFields().stream().filter(f -> f.name().equals("activity")).findFirst().orElseThrow();
        assertTrue(act.label().contains("PJ-nnn/WBS") && act.label().contains("PJ-0000012/1.2"), act.label());
    }
}
