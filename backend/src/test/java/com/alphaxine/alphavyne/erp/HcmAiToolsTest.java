package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.HcmFix.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.config.HcmAiTools;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM copilot tools run as the asking user: they declare a permission, see only what the screens show, and never write. */
class HcmAiToolsTest {
    @Test void toolsAreScopedToTheCallerAndDeclarePermissions() {
        HcmFix f = new HcmFix();
        f.ref("LEAVE_TYPE", "ANNUAL", m("name", "Annual (demo)", "annualDays", 18L));
        Doc boss = f.emp("Bea Boss", "CC1000", null, "boss", Map.of("gender", "FEMALE"));
        Doc anna = f.emp("Anna", "CC1000", boss.number(), "anna", Map.of("gender", "FEMALE"));
        f.emp("Ben", "CC1000", boss.number(), "ben", Map.of("gender", "MALE"));
        Principal annaU = f.user("anna"), bossU = f.user("boss");

        HcmAiTools.MyProfile profile = new HcmAiTools.MyProfile(f.e.self);
        HcmAiTools.MyTeam team = new HcmAiTools.MyTeam(f.e.self);
        HcmAiTools.WorkforceAnalytics analytics = new HcmAiTools.WorkforceAnalytics(f.e.workforce);
        assertEquals("hcm.self.read", profile.requiredPermission());
        assertEquals("hcm.analytics.read", analytics.requiredPermission());
        assertEquals(AiToolKind.READ, AiToolKind.of(profile));

        @SuppressWarnings("unchecked") Map<String, Object> mine = (Map<String, Object>) profile.execute(Map.of(), annaU);
        assertEquals(anna.number(), mine.get("employee"));
        assertEquals(2, ((List<?>) ((Map<?, ?>) team.execute(Map.of(), bossU)).get("team")).size(), "the manager sees both reports");
        assertEquals(0, ((List<?>) ((Map<?, ?>) team.execute(Map.of(), annaU)).get("team")).size(), "a report has no team");

        Map<?, ?> noDiversity = (Map<?, ?>) analytics.execute(Map.of("companyCode", "1000"), bossU);
        assertFalse(noDiversity.containsKey("diversityByGender"), "diversity needs the restricted permission");
        assertEquals("Give the company code.", ((Map<?, ?>) analytics.execute(Map.of(), bossU)).get("error"));
        Principal otherCompany = new Principal("u-x", "x", "x", bossU.permissions(), Map.of("COMPANY_CODE", java.util.Set.of("2000"), "PLANT", java.util.Set.of("*")));
        assertTrue(String.valueOf(((Map<?, ?>) analytics.execute(Map.of("companyCode", "1000"), otherCompany)).get("error")).contains("no access"));
    }

    /** Local helper: every HCM tool is a read tool. */
    enum AiToolKind { READ; static AiToolKind of(com.alphaxine.alphavyne.platform.ai.api.AiTool t) { assertEquals(com.alphaxine.alphavyne.platform.ai.api.AiTool.Kind.READ, t.kind()); return READ; } }
}
