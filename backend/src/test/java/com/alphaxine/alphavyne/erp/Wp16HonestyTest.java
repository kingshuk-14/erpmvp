package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.service.NoPayrollEngine;
import com.alphaxine.alphavyne.hcm.internal.service.PayrollService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.shell.api.ParkedModules;
import java.util.List;
import org.junit.jupiter.api.Test;

/** WP-16: honesty pass. Parked-module flag list, pay runs refused in production while only the placeholder engine is installed. */
class Wp16HonestyTest {
    @Test void parkedModulesComeFromOneConfigurationListAndDisappearWhenTheFlagIsRemoved() {
        ParkedModules all = new ParkedModules(ParkedModules.DEFAULTS, ParkedModules.HIDDEN_DEFAULTS);
        for (String id : List.of("ewm", "tm", "pm", "plm", "wm")) assertTrue(all.isParked(id), id + " is parked by default");
        assertFalse(all.isParked("pp"), "PP was un-parked on 2026-12-08 (wave 9b); MODULE_PARKED can park it again");
        assertFalse(all.isParked("qm"), "QM was un-parked on 2026-12-08 (wave 9b)");
        assertTrue(new ParkedModules(ParkedModules.DEFAULTS + ",pp", "").isParked("pp"), "adding pp to the list parks it again (presentation only)");
        assertFalse(all.isParked("fi")); assertFalse(all.isParked("mm")); assertFalse(all.isParked("hcm")); assertFalse(all.isParked(null));
        assertTrue(all.message().startsWith("Not part of your pilot"), all.message());
        assertTrue(all.message().contains("schema retained, no support"));
        ParkedModules fewer = new ParkedModules(" PP , qm ,, ", "");
        assertEquals(List.of("pp", "qm"), fewer.ids(), "trimmed, lower-cased, blanks dropped");
        assertFalse(fewer.isParked("wm"), "removed from the list: no banner");
        assertTrue(new ParkedModules("", "").ids().isEmpty(), "an empty list parks nothing");
        assertTrue(new ParkedModules(null, null).ids().isEmpty());
    }

    @Test void deadNavigationIsHiddenByConfigurationAndComesBackWhenTheEntryIsRemoved() {
        ParkedModules p = new ParkedModules(ParkedModules.DEFAULTS, ParkedModules.HIDDEN_DEFAULTS);
        assertTrue(p.isHidden("src-portal") && p.isHidden("/src-portal") && p.isHidden("/hcm/careersite") && p.isHidden("/HCM/outbound"));
        assertFalse(p.isHidden("/hcm/employee")); assertFalse(p.isHidden("fi"));
        assertEquals("/src-portal,/hcm/careersite,/hcm/outbound", ParkedModules.HIDDEN_DEFAULTS, "A-741");
        assertTrue(new ParkedModules("", "src-portal").isHidden("/src-portal"), "the old spelling without a slash still hides the tile");
        assertFalse(new ParkedModules(ParkedModules.DEFAULTS, "/hcm/outbound").isHidden("/hcm/careersite"));
    }

    @Test void aPayRunCannotBeCreatedInProductionWhileOnlyThePlaceholderEngineIsInstalled() {
        HcmFix f = new HcmFix();
        f.ref("PAY_GROUP", "PG1", m("name", "Monthly (demo)", "country", "ZZ", "currency", "INR", "companyCode", "1000", "frequency", "MONTHLY"));
        Doc run = f.doc("PAYRUN", m("payGroup", "PG1", "periodStart", "2026-11-01", "periodEnd", "2026-11-30", "runType", "REGULAR"));   // dev profile: allowed
        for (String profiles : new String[] {"prod", "", "json-logs", "prod,json-logs"}) {
            PayrollService prod = new PayrollService(f.e.hcmCore, List.of(new NoPayrollEngine()), f.e.posting, profiles);
            PlatformException e = assertThrows(PlatformException.Conflict.class, () -> prod.save(run, f.e.user, true), "profiles '" + profiles + "'");
            assertTrue(e.getMessage().contains("A-606"), e.getMessage());
            assertTrue(e.getMessage().contains("placeholder"), e.getMessage());
        }
        PayrollService dev = new PayrollService(f.e.hcmCore, List.of(new NoPayrollEngine()), f.e.posting, "json-logs, dev");
        dev.save(run, f.e.user, true);
        PayrollService withEngine = new PayrollService(f.e.hcmCore, List.of(new HcmWave5Test.FakeEngine()), f.e.posting, "prod");
        withEngine.save(run, f.e.user, true);   // a real engine installed: not this guard's business
        PayrollService prod = new PayrollService(f.e.hcmCore, List.of(new NoPayrollEngine()), f.e.posting, "prod");
        prod.save(run, f.e.user, false);        // editing an existing run is not creating one
    }
}
