package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.hcm.internal.service.CareerPublicService;
import com.alphaxine.alphavyne.hcm.internal.service.CareerSiteService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** HCM-009: the career-site builder and the public application surface (validation, consent, robots, rate limits, no leakage). In-memory stores. */
class HcmCareerTest {
    static final class Env extends ErpEnv {
        CareerSiteService siteService;
        CareerPublicService publicService;
        final MutableClock clock;
        Env(Parts p, MutableClock clock) { super(p); this.clock = clock; publicService = new CareerPublicService(hcmCore); }
        @Override protected void extendHooks(List<DocHook> hooks) {
            siteService = new CareerSiteService(hcmCore);
            // the HCM router handles every kind and the engine uses the first hook that matches, so the site hook goes first (in production the router finds the service itself)
            hooks.add(0, new DocHook() {
                @Override public String module() { return "hcm"; }
                @Override public String kind() { return "CAREERSITE"; }
                @Override public Doc beforeSave(Doc d, Principal by, boolean creating) { return siteService.save(d, by, creating); }
                @Override public Doc onTransition(Doc d, String a, Map<String, Object> p, Principal by) { return siteService.act(d, a, p, by); }
            });
        }
        static Env create() {
            com.alphaxine.alphavyne.fi.FiEnv fi = new com.alphaxine.alphavyne.fi.FiEnv().company("1000", "INR", null, 2026);
            MutableClock clock = new MutableClock(Instant.parse("2026-11-20T09:00:00Z"));
            Parts b = inMemoryParts(fi);
            return new Env(new Parts(clock, b.audit(), b.records(), b.numbering(), b.links(), b.md(), b.org(), b.posting(), b.subledger(), b.config()), clock);
        }
    }

    final Env e = Env.create();

    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    Doc act(String kind, Doc d, String a, Map<String, Object> p) { return e.engine.transition("hcm", kind, d.number(), a, p, e.user); }

    Doc get(String kind, String n) { return e.engine.get("hcm", kind, n, e.user); }

    Doc site(String slug, List<Map<String, Object>> sections) { return e.create("hcm", "CAREERSITE", m("name", "Acme Careers (demo)", "companyCode", "1000", "slug", slug, "headline", "Build things that last", "brandColor", "#1a4d7c", "contactEmail", "people@example.invalid",
            "privacyNotice", "Demo privacy notice: we keep your application for the hiring process.", "consentText", "I agree that my data is processed for this application."), sections); }

    static final List<Map<String, Object>> SECTIONS = List.of(m("type", "HERO", "title", "Join us", "body", "We make pumps."), m("type", "JOBS", "title", "Open roles"), m("type", "FAQ", "title", "Questions", "body", "How long? | Two weeks."));

    /** An open requisition posted to the career site. */
    Doc job(String title, boolean careerSite) {
        Doc boss = e.create("hcm", "EMPLOYEE", m("name", "Hiring manager (demo)", "companyCode", "1000", "costCentre", "CC-1", "position", "Lead", "employmentType", "PERMANENT", "joiningDate", "2025-04-01"), null);
        Doc r = e.create("hcm", "REQUISITION", m("title", title, "companyCode", "1000", "costCentre", "CC-1", "openings", 1L, "hiringManager", boss.number(), "employmentType", "PERMANENT", "justification", "internal only reason"), null);
        act("REQUISITION", r, "submit", Map.of());
        e.engine.transition("hcm", "REQUISITION", r.number(), "approve", Map.of(), e.approver);
        return e.engine.transition("hcm", "REQUISITION", r.number(), "post", careerSite ? m("careerSite", true) : m("internal", true), e.user);
    }

    Map<String, Object> form(String req, String email) {
        Map<String, Object> b = new LinkedHashMap<>(m("requisition", req, "name", "Asha Verma", "email", email, "phone", "+91 98765 43210", "coverNote", "I would love to join.", "consent", true, "website", "", "formAgeMs", 12000L));
        return b;
    }

    @SuppressWarnings("unchecked") static List<Map<String, Object>> jobsOf(Map<String, Object> page) {
        return (List<Map<String, Object>>) ((List<Map<String, Object>>) page.get("sections")).stream().filter(s -> "JOBS".equals(s.get("type"))).findFirst().orElseThrow().get("jobs");
    }

    @Test void siteContentIsValidatedAndPublishingNeedsPrivacyAndConsent() {
        assertThrows(PlatformException.Invalid.class, () -> site("Bad Slug!", SECTIONS), "slug shape");
        assertThrows(PlatformException.Invalid.class, () -> site("ok-slug", List.of(m("type", "TEXT", "title", "Hi", "body", "<script>alert(1)</script>"))), "no markup");
        assertThrows(PlatformException.Invalid.class, () -> e.create("hcm", "CAREERSITE", m("name", "X", "companyCode", "1000", "slug", "colour-test", "headline", "H", "brandColor", "red"), SECTIONS), "colour");
        assertThrows(PlatformException.Invalid.class, () -> site("two-jobs", List.of(m("type", "JOBS", "title", "A"), m("type", "JOBS", "title", "B"))), "one jobs section");
        Doc bare = e.create("hcm", "CAREERSITE", m("name", "Bare (demo)", "companyCode", "1000", "slug", "bare-site", "headline", "H"), SECTIONS);
        assertThrows(PlatformException.Invalid.class, () -> act("CAREERSITE", bare, "publish", Map.of()), "privacy notice and consent text are required");
        Doc a = site("acme-careers", SECTIONS);
        assertThrows(PlatformException.Invalid.class, () -> site("acme-careers", SECTIONS), "address name unique");
        Doc pub = act("CAREERSITE", a, "publish", Map.of());
        assertEquals("PUBLISHED", pub.status());
        assertTrue(Data.str(pub.data(), "externalPublishing").startsWith("NOT_TRANSMITTED"));
        assertThrows(PlatformException.class, () -> e.engine.update("hcm", "CAREERSITE", a.number(), pub.data(), SECTIONS, pub.version(), e.user), "a published site is not edited in place");
        assertEquals("UNPUBLISHED", act("CAREERSITE", pub, "unpublish", Map.of()).status());
    }

    @Test void thePublicPageShowsOnlyPublishedSitesAndOnlyWhitelistedJobFields() {
        Doc s = site("acme-careers", SECTIONS);
        assertThrows(PlatformException.NotFound.class, () -> e.publicService.page("acme-careers", null), "a draft is not visible");
        act("CAREERSITE", s, "publish", Map.of());
        Doc posted = job("Pump engineer", true);
        job("Internal-only role", false);
        Map<String, Object> page = e.publicService.page("acme-careers", null);
        assertEquals("Build things that last", page.get("headline")); assertEquals("#1a4d7c", page.get("brandColor"));
        List<Map<String, Object>> jobs = jobsOf(page);
        assertEquals(1, jobs.size(), "only requisitions posted to the career site are listed");
        assertEquals(posted.number(), jobs.get(0).get("id"));
        assertEquals(java.util.Set.of("id", "title", "employmentType"), jobs.get(0).keySet(), "no cost centre, manager or justification leaves the system");
        assertFalse(page.toString().contains("internal only reason"));
        assertThrows(PlatformException.NotFound.class, () -> e.publicService.page("no-such", null));
        assertThrows(PlatformException.NotFound.class, () -> e.publicService.page("../etc/passwd", null), "malformed slug");
    }

    @Test void anApplicationCreatesACandidateAndApplicationAndIsIdempotent() {
        act("CAREERSITE", site("acme-careers", SECTIONS), "publish", Map.of());
        Doc j = job("Pump engineer", true);
        assertTrue(e.publicService.apply("acme-careers", form(j.number(), "Asha.Verma@Example.invalid"), null).received());
        List<Doc> cands = e.hcmCore.all("CANDIDATE");
        assertEquals(1, cands.size());
        assertEquals("asha.verma@example.invalid", Data.str(cands.get(0).data(), "email")); assertEquals("CAREER_SITE", Data.str(cands.get(0).data(), "source")); assertEquals("ACTIVE", cands.get(0).status());
        assertTrue(Data.str(cands.get(0).data(), "notes").contains("Consent given to"), "the consent wording is recorded with the candidate");
        List<Doc> apps = e.hcmCore.all("APPLICATION");
        assertEquals(1, apps.size()); assertEquals("APPLIED", apps.get(0).status()); assertEquals("CAREER_SITE", Data.str(apps.get(0).data(), "channel")); assertEquals(j.number(), Data.str(apps.get(0).data(), "requisition"));
        assertTrue(e.publicService.apply("acme-careers", form(j.number(), "asha.verma@example.invalid"), null).received(), "a second submission looks the same");
        assertEquals(1, e.hcmCore.all("APPLICATION").size(), "and creates nothing");
        // the recruiter can continue in the ordinary pipeline
        assertEquals("SCREENING", e.engine.transition("hcm", "APPLICATION", apps.get(0).number(), "screen", Map.of(), e.user).status());
        // a second job by the same person reuses the candidate
        Doc j2 = job("Welder", true);
        e.publicService.apply("acme-careers", form(j2.number(), "asha.verma@example.invalid"), null);
        assertEquals(1, e.hcmCore.all("CANDIDATE").size()); assertEquals(2, e.hcmCore.all("APPLICATION").size());
    }

    @Test void strictValidationConsentAndClosedJobs() {
        act("CAREERSITE", site("acme-careers", SECTIONS), "publish", Map.of());
        Doc j = job("Pump engineer", true);
        String n = j.number();
        java.util.function.Consumer<Map<String, Object>> bad = b -> assertThrows(PlatformException.Invalid.class, () -> e.publicService.apply("acme-careers", b, null));
        Map<String, Object> b = form(n, "x@example.invalid"); b.put("consent", false); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("email", "not-an-email"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("name", "<b>Bob</b>"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("name", "A"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("phone", "call me"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("coverNote", "see <script>"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("coverNote", "x".repeat(2001)); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("requisition", "RQ-1; DROP TABLE"); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("admin", true); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("name", List.of("a")); bad.accept(b);
        b = form(n, "x@example.invalid"); b.put("consent", "true"); bad.accept(b);
        b = form("RQ-999999", "x@example.invalid"); bad.accept(b);
        assertThrows(PlatformException.Invalid.class, () -> e.publicService.apply("acme-careers", Map.of(), null));
        assertEquals(0, e.hcmCore.all("CANDIDATE").size(), "nothing was stored by any rejected form");
        act("REQUISITION", j, "close", Map.of());
        assertThrows(PlatformException.Invalid.class, () -> e.publicService.apply("acme-careers", form(n, "x@example.invalid"), null), "a closed job takes no applications");
        assertThrows(PlatformException.NotFound.class, () -> e.publicService.apply("missing-site", form(n, "x@example.invalid"), null));
    }

    @Test void robotsAreDroppedQuietlyAndFloodLimitsApply() {
        act("CAREERSITE", site("acme-careers", SECTIONS), "publish", Map.of());
        String n = job("Pump engineer", true).number();
        Map<String, Object> trap = form(n, "bot@example.invalid"); trap.put("website", "http://spam.invalid");
        assertTrue(e.publicService.apply("acme-careers", trap, null).received(), "the robot is told it worked");
        Map<String, Object> fast = form(n, "fast@example.invalid"); fast.put("formAgeMs", 200L);
        assertTrue(e.publicService.apply("acme-careers", fast, null).received());
        Map<String, Object> noAge = form(n, "noage@example.invalid"); noAge.remove("formAgeMs");
        assertTrue(e.publicService.apply("acme-careers", noAge, null).received());
        assertEquals(0, e.hcmCore.all("CANDIDATE").size(), "none of the three was stored");
        // per address: 5 per hour (default) when the proxy header is trusted
        e.p.config().values.put("hcm.careers.trust_forwarded_for", true);
        String ip = e.publicService.clientOf("203.0.113.7, 10.0.0.1");
        assertEquals("203.0.113.7", ip);
        assertEquals(null, e.publicService.clientOf("not an address; drop"), "a malformed header is ignored");
        for (int i = 0; i < 5; i++) e.publicService.apply("acme-careers", form(n, "p" + i + "@example.invalid"), ip);
        PlatformException tooMany = assertThrows(PlatformException.class, () -> e.publicService.apply("acme-careers", form(n, "p9@example.invalid"), ip));
        assertEquals(429, tooMany.status());
        e.clock.advance(Duration.ofMinutes(61));
        assertTrue(e.publicService.apply("acme-careers", form(n, "p9@example.invalid"), ip).received(), "the window slides");
        // per email: 3 per day, whatever the address
        for (int i = 0; i < 3; i++) { Doc jx = job("Role " + i, true); e.publicService.apply("acme-careers", form(jx.number(), "same@example.invalid"), "198.51.100." + i); }
        Doc j4 = job("Role 4", true);
        assertEquals(429, assertThrows(PlatformException.class, () -> e.publicService.apply("acme-careers", form(j4.number(), "same@example.invalid"), "198.51.100.9")).status());
        // per site per hour
        e.p.config().values.put("hcm.careers.apply_per_site_hour", 3L);
        e.clock.advance(Duration.ofHours(2));
        for (int i = 0; i < 3; i++) e.publicService.apply("acme-careers", form(n, "s" + i + "@example.invalid"), "192.0.2." + i);
        assertEquals(429, assertThrows(PlatformException.class, () -> e.publicService.apply("acme-careers", form(n, "s9@example.invalid"), "192.0.2.99")).status());
    }

    @Test void aCandidateWhoWasHiredOrRejectedGetsTheSameAnswerAndNothingIsRevealed() {
        act("CAREERSITE", site("acme-careers", SECTIONS), "publish", Map.of());
        String n = job("Pump engineer", true).number();
        e.publicService.apply("acme-careers", form(n, "gone@example.invalid"), null);
        Doc cand = e.hcmCore.all("CANDIDATE").get(0);
        e.engine.transition("hcm", "APPLICATION", e.hcmCore.all("APPLICATION").get(0).number(), "reject", m("reason", "no fit"), e.user);
        e.hcmCore.save(get("CANDIDATE", cand.number()).withStatus("REJECTED"), "test");
        Doc j2 = job("Welder", true);
        assertTrue(e.publicService.apply("acme-careers", form(j2.number(), "gone@example.invalid"), null).received(), "same answer");
        assertEquals(1, e.hcmCore.all("APPLICATION").size(), "but no application was created for the rejected candidate");
    }
}
