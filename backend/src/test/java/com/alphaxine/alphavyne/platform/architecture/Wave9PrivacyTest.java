package com.alphaxine.alphavyne.platform.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.privacy.internal.PrivacyConfigKeys;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A-23, A-226, A-802: the retention schedule is configuration with the signed-off defaults; sensitive HCM fields stay suppressed below 10; no Aadhaar, disability, religion or caste field exists. */
class Wave9PrivacyTest {
    @Test void retentionScheduleDefaultsAreTheSignedOffOnes() {
        Map<String, Object> d = new HashMap<>();
        for (ConfigKeySpec k : new PrivacyConfigKeys().keys()) d.put(k.key(), k.defaultValue());
        assertEquals(12L, d.get(PrivacyRetention.APPLICANT_UNSUCCESSFUL_MONTHS));
        assertEquals(7L, d.get(PrivacyRetention.EMPLOYEE_RECORD_YEARS_AFTER_EXIT));
        assertEquals(12L, d.get(PrivacyRetention.PORTAL_ACTIVITY_AUDIT_MONTHS));
        assertEquals(30L, d.get(PrivacyRetention.DATA_PRINCIPAL_RESPONSE_DAYS));
        Map<String, Object> m = new HashMap<>();
        for (ConfigKeySpec k : new com.alphaxine.alphavyne.platform.mail.internal.MailConfigKeys().keys()) m.put(k.key(), k.defaultValue());
        assertEquals(30L, m.get(PrivacyRetention.MAIL_BODY_DAYS), "mail body 30 days");
    }

    @Test void sensitiveHcmFieldsAreSuppressedBelowAGroupOfTen() {
        Object def = null;
        for (ConfigKeySpec k : new HcmModuleConfig.Keys().keys()) if (k.key().equals(HcmModuleConfig.Keys.MIN_GROUP)) def = k.defaultValue();
        assertEquals(10L, def);
    }

    @Test void noAadhaarDisabilityReligionOrCasteFieldExistsInTheSource() throws IOException {
        Pattern ident = Pattern.compile("\"([A-Za-z0-9_.]*(?:aadhaar|aadhar|disabilit|religion|caste)[A-Za-z0-9_.]*)\"", Pattern.CASE_INSENSITIVE);
        List<String> hits = new ArrayList<>();
        try (Stream<Path> s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                Matcher m = ident.matcher(Files.readString(p));
                while (m.find()) hits.add(p.getFileName() + ": " + m.group(1));
            }
        }
        try (Stream<Path> s = Files.walk(Path.of("src/main/resources/db/migration"))) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".sql"))::iterator) {
                String t = Files.readString(p).replaceAll("--[^\n]*", "").toLowerCase();
                for (String w : List.of("aadhaar", "aadhar", "disability", "religion", "caste")) if (t.contains(w)) hits.add(p.getFileName() + ": " + w);
            }
        }
        assertTrue(hits.isEmpty(), "A-23: these data are not collected: " + hits);
    }
}
