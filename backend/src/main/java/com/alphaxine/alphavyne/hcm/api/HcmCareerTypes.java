package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;
import static com.alphaxine.alphavyne.hcm.api.HcmPeopleTypes.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import java.util.List;

/** Career-site builder (HCM-009): a site is a slug, a brand and an ordered list of sections; publishing makes it visible on the public, unauthenticated page of this system only. */
final class HcmCareerTypes {
    private HcmCareerTypes() {}

    static final List<String> SECTION_TYPES = List.of("HERO", "TEXT", "VALUES", "BENEFITS", "JOBS", "FAQ", "CONTACT");

    static List<DocType> docTypes() {
        DocType site = base(CAREERSITE, "Career site", "CS").statuses("DRAFT", "PUBLISHED", "UNPUBLISHED").editable("DRAFT", "UNPUBLISHED").company("companyCode")
                .field(text("name", "Site name (employer brand)", true)).field(new Field("companyCode", "Company code (its open requisitions are listed)", Type.COMPANY, true))
                .field(text("slug", "Address name (lower-case letters, digits and hyphens, 3 to 40 characters)", true)).field(text("headline", "Headline", true)).field(area("intro", "Introduction", false))
                .field(text("brandColor", "Brand colour (#rrggbb)", false)).field(text("contactEmail", "Contact email shown on the page", false))
                .field(area("privacyNotice", "Privacy notice shown with the application form (have your counsel write it; A-226)", false)).field(text("consentText", "Consent sentence the candidate ticks", false))
                .line(Field.enumOf("type", "Section type", true, SECTION_TYPES.toArray(new String[0]))).line(text("title", "Title", true)).line(area("body", "Text (plain text; one item per line for values, benefits and FAQ as 'question | answer')", false))
                .transition(t("publish", "Publish on the public page of this system", s("DRAFT", "UNPUBLISHED"), "PUBLISHED", "hcm.careersite.publish"))
                .transition(t("unpublish", "Take offline", s("PUBLISHED"), "UNPUBLISHED", "hcm.careersite.publish")).optionalLines().build();
        return List.of(site);
    }
}
