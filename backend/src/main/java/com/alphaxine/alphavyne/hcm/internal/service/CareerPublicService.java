package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig.Keys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The public side of the career site (HCM-009). Anyone on the network can call it, so: only published sites and open requisitions posted to the career site are visible; only
 * whitelisted fields leave the system; the application form accepts a fixed set of fields with strict validation, needs consent, is rate limited per address, per email and per site,
 * and quietly drops robot submissions (honeypot field and implausibly fast forms) without telling the sender why. Nothing is sent to any external system.
 */
@Service
public class CareerPublicService {
    static final Set<String> FIELDS = Set.of("requisition", "name", "email", "phone", "coverNote", "consent", "website", "formAgeMs");
    private static final Pattern REQ = Pattern.compile("RQ-\\d{1,12}");
    private static final Pattern NAME = Pattern.compile("[\\p{L}][\\p{L} .'’-]{1,98}[\\p{L}.]");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 ()-]{5,19}");
    private static final long HOUR = 3_600_000L, DAY = 86_400_000L, MINUTE = 60_000L;
    private final HcmCore core;
    private final SlidingWindow limits;

    public CareerPublicService(HcmCore core) { this.core = core; this.limits = new SlidingWindow(core.clock()); }

    public record Outcome(boolean received) {}

    private Doc site(String slug) {
        if (slug == null || !CareerSiteService.SLUG.matcher(slug).matches()) throw new PlatformException.NotFound("This page is not available.");
        return core.all(CAREERSITE, "PUBLISHED").stream().filter(s -> slug.equals(Data.str(s.data(), "slug"))).findFirst().orElseThrow(() -> new PlatformException.NotFound("This page is not available."));
    }

    private boolean listed(Doc r, Doc site) {
        return "OPEN".equals(r.status()) && site.companyCode() != null && site.companyCode().equals(r.companyCode()) && String.valueOf(Data.str(r.data(), "channels")).contains("CAREER_SITE");
    }

    private static String clientKey(String client) { return client == null || client.isBlank() ? null : client.trim().substring(0, Math.min(45, client.trim().length())); }

    /** The first address of X-Forwarded-For, but only when the operator says a trusted proxy sets it. */
    public String clientOf(String forwardedFor) {
        if (!core.config().bool(Keys.CAREERS_TRUST_PROXY, null) || forwardedFor == null) return null;
        String first = forwardedFor.split(",")[0].trim();
        return first.matches("[0-9a-fA-F:.]{3,45}") ? first : null;
    }

    public Map<String, Object> page(String slug, String client) {
        String ip = clientKey(client);
        if (ip != null && !limits.allow("page:" + ip, core.config().number(Keys.CAREERS_PAGE_MIN, null), MINUTE)) throw new PlatformException(429, "Too many requests. Try again in a minute.");
        Doc s = site(slug);
        List<Map<String, Object>> sections = new ArrayList<>(), postings = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(s.data())) {
            Map<String, Object> sec = new LinkedHashMap<>();
            String type = Data.str(l, "type");
            sec.put("type", type); sec.put("title", Data.str(l, "title")); sec.put("body", Data.str(l, "body") == null ? "" : Data.str(l, "body"));
            if ("JOBS".equals(type)) {
                List<Map<String, Object>> jobs = new ArrayList<>();
                for (Doc r : core.all(REQUISITION, "OPEN")) if (listed(r, s)) {
                    Map<String, Object> j = Data.mapOf("id", r.number(), "title", Data.str(r.data(), "title"), "employmentType", Data.str(r.data(), "employmentType"));
                    String desc = Data.str(r.data(), "publicDescription");
                    if (desc != null) {
                        desc = desc.strip().substring(0, Math.min(4000, desc.strip().length()));
                        j.put("description", desc);
                        postings.add(jobPosting(r, s, desc));
                    }
                    jobs.add(j);
                }
                sec.put("jobs", jobs);
            }
            sections.add(sec);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("slug", slug); out.put("name", Data.str(s.data(), "name")); out.put("headline", Data.str(s.data(), "headline")); out.put("intro", Data.str(s.data(), "intro") == null ? "" : Data.str(s.data(), "intro"));
        out.put("brandColor", Data.str(s.data(), "brandColor") == null ? "#5a1020" : Data.str(s.data(), "brandColor")); out.put("contactEmail", Data.str(s.data(), "contactEmail") == null ? "" : Data.str(s.data(), "contactEmail"));
        out.put("privacyNotice", Data.str(s.data(), "privacyNotice")); out.put("consentText", Data.str(s.data(), "consentText")); out.put("sections", sections);
        out.put("structuredData", postings);
        return out;
    }

    /** schema.org JobPosting for search engines. Only fields the requisition holds: title, description, date posted, employment type and the hiring organisation; the job location is not modelled, so rich-result eligibility is not guaranteed. */
    private Map<String, Object> jobPosting(Doc r, Doc site, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("@context", "https://schema.org"); m.put("@type", "JobPosting"); m.put("title", Data.str(r.data(), "title")); m.put("description", description);
        if (Data.str(r.data(), "postedOn") != null) m.put("datePosted", Data.str(r.data(), "postedOn"));
        m.put("employmentType", "PERMANENT".equals(Data.str(r.data(), "employmentType")) ? "FULL_TIME" : "CONTRACTOR");
        m.put("hiringOrganization", Data.mapOf("@type", "Organization", "name", Data.str(site.data(), "name")));
        m.put("identifier", Data.mapOf("@type", "PropertyValue", "name", Data.str(site.data(), "name"), "value", r.number()));
        return m;
    }

    private static String str(Object o, String label, List<String> errors) {
        if (o == null) return null;
        if (!(o instanceof String s)) { errors.add(label + " must be text."); return null; }
        return s.strip();
    }

    @Transactional
    public Outcome apply(String slug, Map<String, Object> body, String client) {
        String ip = clientKey(client);
        // 1) flood limits first: they cost nothing and apply to every caller, valid or not
        if (ip != null && !limits.allow("ip:" + ip, core.config().number(Keys.CAREERS_IP_HOUR, null), HOUR)) throw new PlatformException(429, "Too many applications from this address. Try again later.");
        Doc s = site(slug);
        if (!limits.allow("site-h:" + slug, core.config().number(Keys.CAREERS_SITE_HOUR, null), HOUR) || !limits.allow("site-d:" + slug, core.config().number(Keys.CAREERS_SITE_DAY, null), DAY))
            throw new PlatformException(429, "This site is receiving too many applications right now. Try again later.");
        if (body == null || body.isEmpty()) throw new PlatformException.Invalid("The application is empty.");
        List<String> errors = new ArrayList<>();
        for (String k : body.keySet()) if (!FIELDS.contains(k)) errors.add("Unknown field " + (k.length() > 30 ? k.substring(0, 30) : k).replaceAll("[^A-Za-z0-9_]", "?") + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        // 2) robots: a filled hidden field or a form posted faster than a person could fill it; answer as if it worked and store nothing
        String trap = str(body.get("website"), "website", errors);
        long minMs = core.config().number(Keys.CAREERS_MIN_FORM_MS, null);
        Object age = body.get("formAgeMs");
        boolean tooFast = !(age instanceof Number n) || n.longValue() < minMs || n.longValue() > 7 * DAY;
        if ((trap != null && !trap.isEmpty()) || tooFast) { core.audit("careers-site", "APPLICATION_DROPPED", CAREERSITE, s.number(), trap != null && !trap.isEmpty() ? "honeypot filled" : "form posted too fast"); return new Outcome(true); }
        // 3) strict validation of the real fields
        String reqNo = str(body.get("requisition"), "Job", errors), name = str(body.get("name"), "Name", errors), email = str(body.get("email"), "Email", errors), phone = str(body.get("phone"), "Phone", errors), note = str(body.get("coverNote"), "Cover note", errors);
        if (reqNo == null || !REQ.matcher(reqNo).matches()) errors.add("Choose a job from the list.");
        if (name == null || !NAME.matcher(name).matches()) errors.add("Enter your name (letters, spaces, full stops, apostrophes and hyphens; 3 to 100 characters).");
        if (email == null || email.length() > 254 || !CareerSiteService.EMAIL.matcher(email).matches()) errors.add("Enter a valid email address.");
        if (phone != null && !phone.isEmpty() && !PHONE.matcher(phone).matches()) errors.add("The phone number must be 6 to 20 digits, optionally starting with + and containing spaces, brackets or hyphens.");
        if (note != null) CareerSiteService.plain("The cover note", note, 2000, errors);
        if (!Boolean.TRUE.equals(body.get("consent"))) errors.add("You must tick the consent box to apply.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String mail = email.toLowerCase();
        if (!limits.allow("email:" + mail, core.config().number(Keys.CAREERS_EMAIL_DAY, null), DAY)) throw new PlatformException(429, "Too many applications for this email address today. Try again tomorrow.");
        // 4) the job must be open and posted to the career site of this company
        Doc req = core.store().find(REQUISITION, reqNo).filter(r -> listed(r, s)).orElseThrow(() -> new PlatformException.Invalid("This job is no longer open for applications."));
        // 5) the candidate: an existing one with this email is reused (so the recruiter sees one person), otherwise a new talent-pool candidate
        Doc cand = core.all(CANDIDATE).stream().filter(c -> mail.equalsIgnoreCase(Data.str(c.data(), "email"))).findFirst().orElse(null);
        String when = core.now().toString();
        if (cand == null) {
            Map<String, Object> d = Data.mapOf("name", name, "email", mail, "source", "CAREER_SITE", "notes", "Applied through career site " + s.number() + " on " + when + ". Consent given to: " + Data.str(s.data(), "consentText"));
            if (phone != null && !phone.isEmpty()) d.put("phone", phone);
            cand = core.insert(CANDIDATE, "POOL", null, d, "careers-site");
        } else if (!List.of("POOL", "ACTIVE").contains(cand.status())) {
            core.audit("careers-site", "APPLICATION_DROPPED", CAREERSITE, s.number(), "candidate " + cand.number() + " is " + cand.status());
            return new Outcome(true);                       // same answer as success: a stranger learns nothing about who is on file
        }
        for (Doc o : core.byField(APPLICATION, "candidate", cand.number())) if (req.number().equals(Data.str(o.data(), "requisition"))) return new Outcome(true);   // already applied: idempotent
        Map<String, Object> ad = Data.mapOf("candidate", cand.number(), "requisition", req.number(), "appliedOn", core.today().toString(), "channel", "CAREER_SITE", "careerSite", s.number());
        if (note != null && !note.isEmpty()) ad.put("coverNote", note);
        core.insert(APPLICATION, "APPLIED", null, ad, "careers-site");
        if ("POOL".equals(cand.status())) core.save(cand.withStatus("ACTIVE"), "careers-site");
        core.audit("careers-site", "APPLICATION_RECEIVED", CAREERSITE, s.number(), "requisition " + req.number());
        return new Outcome(true);
    }
}
