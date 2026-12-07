package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Rules of the career-site document (HCM-009): the content is plain text only and is validated hard because it is shown to the public. */
@Service
public class CareerSiteService implements KindService {
    static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{1,38}[a-z0-9]");
    static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,190}\\.[A-Za-z]{2,24}");
    private final HcmCore core;

    public CareerSiteService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(CAREERSITE); }

    /** Plain text only: no angle brackets (so nothing can be read as markup) and no control characters other than a line break. */
    static String plain(String label, String v, int max, List<String> errors) {
        if (v == null) return null;
        if (v.length() > max) errors.add(label + " is longer than " + max + " characters.");
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '<' || c == '>') { errors.add(label + " must be plain text: the characters < and > are not allowed."); break; }
            if (c < 0x20 && c != '\n' && c != '\r' && c != '\t' || c == 0x7f) { errors.add(label + " contains a control character."); break; }
        }
        return v;
    }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        Map<String, Object> h = d.data();
        String slug = Data.str(h, "slug");
        if (slug == null || !SLUG.matcher(slug).matches()) errors.add("The address name must be 3 to 40 characters: lower-case letters, digits and hyphens, not starting or ending with a hyphen.");
        else for (Doc o : core.all(CAREERSITE)) if (!o.number().equals(d.number()) && slug.equals(Data.str(o.data(), "slug"))) errors.add("Address name " + slug + " is already used by " + o.number() + ".");
        plain("Site name", Data.str(h, "name"), 80, errors); plain("Headline", Data.str(h, "headline"), 150, errors); plain("Introduction", Data.str(h, "intro"), 1500, errors);
        plain("Privacy notice", Data.str(h, "privacyNotice"), 6000, errors); plain("Consent text", Data.str(h, "consentText"), 300, errors);
        String color = Data.str(h, "brandColor");
        if (color != null && !COLOR.matcher(color).matches()) errors.add("The brand colour must look like #1a2b3c.");
        String mail = Data.str(h, "contactEmail");
        if (mail != null && !EMAIL.matcher(mail).matches()) errors.add("The contact email is not valid.");
        List<Map<String, Object>> lines = Data.lines(h);
        if (lines.size() > 20) errors.add("A career site has at most 20 sections.");
        int jobs = 0;
        for (int i = 0; i < lines.size(); i++) {
            Map<String, Object> l = lines.get(i);
            plain("Section " + (i + 1) + " title", Data.str(l, "title"), 100, errors); plain("Section " + (i + 1) + " text", Data.str(l, "body"), 3000, errors);
            if ("JOBS".equals(Data.str(l, "type"))) jobs++;
        }
        if (jobs > 1) errors.add("Only one section may list the open jobs.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> params, Principal by) {
        if ("publish".equals(action)) {
            List<String> errors = new ArrayList<>();
            if (Data.lines(d.data()).isEmpty()) errors.add("Add at least one section before publishing.");
            if (Data.str(d.data(), "privacyNotice") == null) errors.add("A privacy notice is required before publishing: the application form shows it.");
            if (Data.str(d.data(), "consentText") == null) errors.add("A consent sentence is required before publishing: the candidate must tick it.");
            for (Doc o : core.all(CAREERSITE, "PUBLISHED")) if (!o.number().equals(d.number()) && Data.str(o.data(), "slug").equals(Data.str(d.data(), "slug"))) errors.add("Another published site already uses this address name.");
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
            return d.put("publishedBy", by.username()).put("publishedOn", core.today().toString()).put("externalPublishing", "NOT_TRANSMITTED (served only by this system; no job-board or social integration; A-22)");
        }
        return d;
    }
}
