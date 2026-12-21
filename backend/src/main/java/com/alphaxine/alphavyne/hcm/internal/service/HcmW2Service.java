package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.api.HcmB1Permissions;
import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmW2Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.api.AttachmentApi;
import com.alphaxine.alphavyne.platform.privacy.api.LegalHolds;
import com.alphaxine.alphavyne.platform.privacy.api.PrivacyRetention;
import com.alphaxine.alphavyne.platform.privacy.api.ReadAccessReader;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * HCM gap wave 2: HCM-085 compa-ratio, HCM-102 rate tables, HCM-115 export and erasure actions, HCM-056 candidate duplicates, HCM-059 offer acceptance by a one-time link, HCM-025 reviewer view of
 * the read log. Every feature has its own switch (HcmW2Config), off by default; no salary, rate or period is a constant here.
 */
@Service
public class HcmW2Service implements KindAddOn {
    public static final String OFFERTOKEN = "OFFERTOKEN";
    private static final Set<String> NOT_EXPORTED = Set.of(GRIEVANCE, FB360RESP, SURVEYRESP, EXITINT, "FEEDBACK");
    private final HcmCore core;
    private final ScopeService scope;
    private final DocEngine engine;
    private final AttachmentApi attachments;
    private final List<LegalHolds> holds;
    private final List<ReadAccessReader> readers;
    private final SecureRandom random = new SecureRandom();

    public HcmW2Service(HcmCore core, ScopeService scope, DocEngine engine, AttachmentApi attachments, List<LegalHolds> holds, List<ReadAccessReader> readers) {
        this.core = core; this.scope = scope; this.engine = engine; this.attachments = attachments; this.holds = holds; this.readers = readers;
    }

    private boolean on(String key) { return core.config().bool(key, null); }
    private void require(String key, String what) { if (!on(key)) throw new PlatformException.Conflict(what + " is switched off (" + key + ")."); }

    @Override public Set<String> addOnKinds() { return Set.of(CANDIDATE); }

    // ---- HCM-056: candidates that look like the same person -----------------------------------------------------------------------

    static String normEmail(String e) { return e == null ? "" : e.trim().toLowerCase(Locale.ROOT); }
    static String normPhone(String p) { String d = p == null ? "" : p.replaceAll("\\D", ""); return d.length() >= 7 ? d.substring(d.length() - 10 < 0 ? 0 : d.length() - 10) : ""; }

    private List<Doc> sameAs(Doc c) {
        List<Doc> out = new ArrayList<>();
        String e = normEmail(Data.str(c.data(), "email")), p = normPhone(Data.str(c.data(), "phone"));
        for (Doc o : core.all(CANDIDATE)) {
            if (o.number().equals(c.number()) || "WITHDRAWN".equals(o.status())) continue;
            if ((!e.isEmpty() && e.equals(normEmail(Data.str(o.data(), "email")))) || (!p.isEmpty() && p.equals(normPhone(Data.str(o.data(), "phone"))))) out.add(o);
        }
        return out;
    }

    @Override public Doc afterSave(Doc d, Principal by, boolean creating) {
        if (!creating || !CANDIDATE.equals(d.kind())) return d;
        String mode = core.config().string(HcmW2Config.DUPLICATE_MODE, null);
        if (mode == null || mode.isBlank() || mode.equalsIgnoreCase("off")) return d;
        List<Doc> dup = sameAs(d);
        if (dup.isEmpty()) return d;
        if (mode.equalsIgnoreCase("block")) throw new PlatformException.Conflict("Candidate " + dup.get(0).number() + " has the same e-mail address or phone number. Open that record instead (hcm.candidate.duplicate_mode = block).");
        return d.put("possibleDuplicateOf", String.join(",", dup.stream().map(Doc::number).toList()));
    }

    public List<Map<String, Object>> duplicates() {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> seen = new java.util.HashSet<>();
        for (Doc c : core.all(CANDIDATE)) {
            if ("WITHDRAWN".equals(c.status()) || seen.contains(c.number())) continue;
            List<Doc> same = sameAs(c);
            if (same.isEmpty()) continue;
            List<String> nums = new ArrayList<>(List.of(c.number()));
            for (Doc o : same) nums.add(o.number());
            seen.addAll(nums);
            out.add(Data.mapOf("candidates", nums, "name", Data.str(c.data(), "name")));
        }
        return out;
    }

    // ---- HCM-085: compa-ratio ---------------------------------------------------------------------------------------------------------

    private static BigInteger big(long v) { return BigInteger.valueOf(v); }

    /** Pay against the pay-grade midpoint. The caller needs hcm.comparatio.read and all-scope; one row per person only when hcm.comparatio.individual is on. */
    public Map<String, Object> compaRatio(String grade, Principal by) {
        require(HcmW2Config.COMPA, "The compa-ratio report");
        if (!core.isAll(by)) throw new PlatformException.Forbidden("Pay positions are shown to HR with all-scope only (A-1623).");
        boolean individual = on(HcmW2Config.COMPA_INDIVIDUAL);
        Map<String, long[]> agg = new TreeMap<>();      // grade -> count, sumBps, below, above, noMid
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            Doc sal = core.byField(SALARY, "employee", e.number()).stream().filter(s -> "ACTIVE".equals(s.status())).max(Comparator.comparing(s -> Data.str(s.data(), "effectiveDate"))).orElse(null);
            if (sal == null) continue;
            String g = Data.str(sal.data(), "payGrade");
            if (grade != null && !grade.isBlank() && !grade.equals(g)) continue;
            Doc pg = core.ref(R_PAY_GRADE, g).orElse(null);
            long[] a = agg.computeIfAbsent(g, k -> new long[5]);
            long base = Data.lng(sal.data(), "annualBase");
            if (pg == null || !String.valueOf(Data.str(pg.data(), "currency")).equals(Data.str(sal.data(), "currency"))) { a[4]++; continue; }
            long min = Data.lng(pg.data(), "minSalary"), max = Data.lng(pg.data(), "maxSalary");
            long mid = pg.data().get("midSalary") != null ? Data.lng(pg.data(), "midSalary") : (min + max) / 2;
            if (mid <= 0) { a[4]++; continue; }
            long bps = big(base).multiply(big(10000)).divide(big(mid)).longValueExact();
            String pos = base < min ? "BELOW_MIN" : base > max ? "ABOVE_MAX" : "IN_RANGE";
            a[0]++; a[1] += bps; if (pos.equals("BELOW_MIN")) a[2]++; if (pos.equals("ABOVE_MAX")) a[3]++;
            if (individual) rows.add(Data.mapOf("employee", e.number(), "grade", g, "annualBaseMinor", base, "midMinor", mid, "compaRatioBps", bps, "position", pos));
        }
        List<Map<String, Object>> grades = new ArrayList<>();
        agg.forEach((g, a) -> grades.add(Data.mapOf("grade", g, "people", a[0], "avgCompaRatioBps", a[0] == 0 ? null : a[1] / a[0], "belowMin", a[2], "aboveMax", a[3], "notComputable", a[4])));
        if (individual) scope.logRead(SALARY, "*", "PAY", "hcm.comparatio.read", by);
        core.audit(by.username(), "COMPA_RATIO_READ", SALARY, grade == null ? "*" : grade, individual ? "individual rows" : "aggregates");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("grades", grades);
        out.put("individual", individual);
        if (individual) out.put("rows", rows);
        out.put("note", "Compa-ratio in basis points (10000 = at the midpoint). A person without an active salary record, or whose grade has no usable range or a different currency, is counted under notComputable.");
        return out;
    }

    // ---- HCM-102: rate tables (data only) -----------------------------------------------------------------------------------------------

    private static boolean valid(Doc r, LocalDate on) {
        LocalDate from = HcmCore.date(Data.str(r.data(), "effectiveFrom")), to = Data.str(r.data(), "effectiveTo") == null || Data.str(r.data(), "effectiveTo").isBlank() ? null : HcmCore.date(Data.str(r.data(), "effectiveTo"));
        return !on.isBefore(from) && (to == null || !on.isAfter(to));
    }

    public Map<String, Object> perDiem(String locationClass, String grade, String date, long days) {
        require(HcmW2Config.RATES, "Rate lookup");
        if (days < 1 || days > 366) throw new PlatformException.Invalid("Days must be 1 to 366.");
        LocalDate on = date == null || date.isBlank() ? core.today() : HcmCore.date(date);
        Doc best = null;
        for (Doc r : core.refs("PERDIEM_RATE")) {
            if (!Data.str(r.data(), "locationClass").equalsIgnoreCase(locationClass == null ? "" : locationClass) || !valid(r, on)) continue;
            String g = Data.str(r.data(), "grade");
            if (g != null && !g.isBlank() && !g.equals(grade)) continue;
            boolean specific = g != null && !g.isBlank();
            if (best == null || (specific && (Data.str(best.data(), "grade") == null || Data.str(best.data(), "grade").isBlank())) || (specific == (Data.str(best.data(), "grade") != null && !Data.str(best.data(), "grade").isBlank()) && Data.str(r.data(), "effectiveFrom").compareTo(Data.str(best.data(), "effectiveFrom")) > 0)) best = r;
        }
        if (best == null) throw new PlatformException.NotFound("No per-diem rate is valid for " + locationClass + " on " + on + ". Enter it under Module configuration.");
        long rate = Data.lng(best.data(), "ratePerDayMinor");
        return Data.mapOf("rate", best.number(), "currency", Data.str(best.data(), "currency"), "ratePerDayMinor", rate, "days", days, "totalMinor", Math.multiplyExact(rate, days), "validOn", on.toString());
    }

    public Map<String, Object> mileage(String vehicleType, String date, long km) {
        require(HcmW2Config.RATES, "Rate lookup");
        if (km < 1 || km > 100000) throw new PlatformException.Invalid("Kilometres must be 1 to 100000.");
        LocalDate on = date == null || date.isBlank() ? core.today() : HcmCore.date(date);
        Doc best = null;
        for (Doc r : core.refs("MILEAGE_RATE")) {
            if (!Data.str(r.data(), "vehicleType").equalsIgnoreCase(vehicleType == null ? "" : vehicleType) || !valid(r, on)) continue;
            if (best == null || Data.str(r.data(), "effectiveFrom").compareTo(Data.str(best.data(), "effectiveFrom")) > 0) best = r;
        }
        if (best == null) throw new PlatformException.NotFound("No mileage rate is valid for " + vehicleType + " on " + on + ". Enter it under Module configuration.");
        long rate = Data.lng(best.data(), "ratePerKmMinor");
        return Data.mapOf("rate", best.number(), "currency", Data.str(best.data(), "currency"), "ratePerKmMinor", rate, "km", km, "totalMinor", Math.multiplyExact(rate, km), "validOn", on.toString());
    }

    // ---- HCM-115: export and erasure -------------------------------------------------------------------------------------------------------

    private List<String> personKinds() {
        List<String> out = new ArrayList<>();
        for (DocType t : new HcmDocTypes().docTypes()) if (t.fields().stream().anyMatch(f -> f.name().equals("employee")) && !NOT_EXPORTED.contains(t.kind())) out.add(t.kind());
        return out;
    }

    /** Everything HR holds about one person, as data, for the answer to an access request. Audited with counts only. Needs hcm.dsar.export and all-scope. */
    public Map<String, Object> export(String employee, Principal by) {
        require(HcmW2Config.DSAR_EXPORT, "The data subject export");
        if (!core.isAll(by)) throw new PlatformException.Forbidden("The export needs all-scope HR access.");
        Doc emp = core.employee(employee);
        scope.logRead(EMPLOYEE, emp.number(), "PERSONAL", "hcm.dsar.export", by);
        Map<String, Object> records = new LinkedHashMap<>();
        long n = 1;
        for (String kind : personKinds()) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Doc d : core.byField(kind, "employee", emp.number())) { Map<String, Object> m = new LinkedHashMap<>(d.data()); if (m.get("accountNumber") instanceof String a) m.put("accountNumber", scope.plainAccount(a)); m.put("number", d.number()); m.put("status", d.status()); rows.add(m); }
            if (!rows.isEmpty()) { records.put(kind, rows); n += rows.size(); }
        }
        Map<String, Object> self = new LinkedHashMap<>(emp.data()); self.put("number", emp.number()); self.put("status", emp.status());
        core.audit(by.username(), "DSAR_EXPORT", EMPLOYEE, emp.number(), n + " records in " + records.size() + " kinds");
        return Data.mapOf("employee", self, "records", records, "notExported", new ArrayList<>(new java.util.TreeSet<>(NOT_EXPORTED)),
                "note", "Kinds that hold other people's statements (grievances, 360 answers, exit interviews) are not exported here; HR answers those by hand. Files on documents are listed by name in EMPDOC, not included.");
    }

    /** Anonymises a former employee. Refused unless: switch on, a DSAR of type ERASURE for the person is IN_PROGRESS, the person is TERMINATED, the retention period after the last day has passed, no legal hold. */
    @Transactional
    public Map<String, Object> erase(String employee, String dsar, Principal by) {
        require(HcmW2Config.DSAR_ERASE, "Erasure of an employee record");
        Doc emp = core.employee(employee);
        if (scope.isSelf(by, emp.number())) throw new PlatformException.Forbidden("You cannot erase your own record.");
        Doc req = core.store().find(DSAR, dsar == null ? "" : dsar).orElseThrow(() -> new PlatformException.Invalid("Name the data subject request (DSAR) that asks for this erasure."));
        if (!emp.number().equals(Data.str(req.data(), "employee")) || !"ERASURE".equals(Data.str(req.data(), "requestType")) || !"IN_PROGRESS".equals(req.status())) throw new PlatformException.Conflict("The request must be an ERASURE request for this person that is in progress.");
        if (!"TERMINATED".equals(emp.status())) throw new PlatformException.Conflict("Only a person who has left can be erased; an active employee's data is needed for the employment.");
        long years = core.config().number(PrivacyRetention.EMPLOYEE_RECORD_YEARS_AFTER_EXIT, null);
        String last = Data.str(emp.data(), "lastDay");
        if (years <= 0 || last == null || last.isBlank()) throw new PlatformException.Conflict("The retention period after exit (privacy.retention.employee_record_years_after_exit) or the last day is not set; nothing was erased.");
        if (HcmCore.date(last).plusYears(years).isAfter(core.today())) throw new PlatformException.Conflict("The retention period of " + years + " years after the last day (" + last + ") has not passed; the records are still needed.");
        for (LegalHolds h : holds) for (String key : new String[] {emp.number(), Data.str(emp.data(), "login"), Data.str(emp.data(), "email")}) {
            String why = key == null ? null : h.refusal(key);
            if (why != null) throw new PlatformException.Conflict(why);
        }
        long removed = 0;
        Map<String, Object> m = new LinkedHashMap<>(emp.data());
        for (String f : core.config().stringList(HcmW2Config.ERASE_FIELDS, null)) if (m.containsKey(f)) m.put(f, f.toLowerCase(Locale.ROOT).contains("date") ? null : "ERASED");
        m.put("erasedOn", core.today().toString());
        core.store().update(new Doc(emp.id(), emp.kind(), emp.number(), emp.companyCode(), emp.status(), emp.partnerId(), emp.docDate(), emp.currency(), emp.amount(), m, emp.createdBy(), emp.createdAt(), by.username(), core.now(), emp.version()));
        for (String kind : new String[] {EMPCONTACT, DEPENDANT, EMPBANK}) {
            for (Doc d : core.byField(kind, "employee", emp.number())) {
                Map<String, Object> x = new LinkedHashMap<>(d.data());
                x.replaceAll((k, v) -> v instanceof String && !k.equals("employee") && !k.equals("country") ? "ERASED" : v);
                core.store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), "ARCHIVED".equals(d.status()) || !List.of("ACTIVE", "ARCHIVED").contains(d.status()) ? d.status() : "ARCHIVED", d.partnerId(), d.docDate(), d.currency(), d.amount(), x, d.createdBy(), d.createdAt(), by.username(), core.now(), d.version()));
                removed++;
            }
        }
        long files = 0;
        if (on(HcmW2Config.ATTACHMENTS)) for (Doc d : core.byField(EMPDOC, "employee", emp.number())) {
            for (Map<String, Object> f : attachments.list("hcm.empdoc", d.number(), by)) { attachments.remove("hcm.empdoc", d.number(), (String) f.get("number"), by); files++; }
        }
        core.audit(by.username(), "EMPLOYEE_ERASED", EMPLOYEE, emp.number(), removed + " linked records anonymised, " + files + " files removed, request " + req.number());
        return Data.mapOf("employee", emp.number(), "linkedRecordsAnonymised", removed, "filesRemoved", files, "note", "Employment dates, the employee number and statutory pay records are kept; names and contact data are overwritten.");
    }

    /** Encrypts the plain bank account numbers that exist (and moves encrypted ones to the active key). Safe to run again; needs the switch and a working key; nothing is changed if the key cannot be read. */
    @Transactional
    public Map<String, Object> migrateBankEncryption(Principal by) {
        require(HcmW2Config.BANK_ENCRYPT, "Bank account encryption");
        long done = 0, kept = 0;
        for (Doc d : core.all(EMPBANK)) {
            String a = Data.str(d.data(), "accountNumber");
            if (a == null || a.isBlank()) continue;
            String r = scope.rotateAccount(a);
            if (r.equals(a)) { kept++; continue; }
            core.save(d.put("accountNumber", r), by.username());
            done++;
        }
        core.audit(by.username(), "BANK_ENCRYPTION_MIGRATED", EMPBANK, "*", done + " encrypted or re-keyed, " + kept + " already current");
        return Data.mapOf("changed", done, "alreadyCurrent", kept);
    }

    // ---- HCM-025: reviewer view ----------------------------------------------------------------------------------------------------------

    public List<Map<String, Object>> accessLog(String actor) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ReadAccessReader r : readers) out.addAll(r.entries("hcm.", actor, 500));
        return out;
    }

    // ---- HCM-059: offer acceptance by link ----------------------------------------------------------------------------------------------------

    private static String sha(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static final Principal PORTAL = new Principal("offer-link", "offer-link", "Candidate (offer link)", Set.of("hcm.offer.read", "hcm.offer.send", HcmCore.ALL_PERMISSION), Map.of("COMPANY_CODE", Set.of("*")));

    /** The recruiter creates the link for a SENT offer. The token is shown once; only its hash is stored. */
    @Transactional
    public Map<String, Object> offerLink(String offer, Principal by) {
        require(HcmW2Config.OFFER_ACCEPT, "Offer acceptance by link");
        Doc o = core.store().find(OFFER, offer).orElseThrow(() -> new PlatformException.NotFound("Offer " + offer + " not found."));
        if (!"SENT".equals(o.status())) throw new PlatformException.Conflict("Only an offer that has been sent can get an acceptance link (it is " + o.status() + ").");
        LocalDate until = HcmCore.date(Data.str(o.data(), "expiryDate"));
        if (until.isBefore(core.today())) throw new PlatformException.Conflict("The offer is past its valid-until date.");
        LocalDate byDays = core.today().plusDays(Math.max(1, core.config().number(HcmW2Config.OFFER_DAYS, null)));
        LocalDate exp = byDays.isBefore(until) ? byDays : until;
        byte[] b = new byte[32]; random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        for (Doc old : core.byField(OFFERTOKEN, "offer", offer)) if ("OPEN".equals(old.status())) core.save(old.withStatus("REPLACED"), by.username());
        var at = core.now();
        core.store().insert(new Doc(0, OFFERTOKEN, tokenNumber(token), null, "OPEN", null, null, null, 0, Data.mapOf("offer", offer, "expiresOn", exp.toString()), by.username(), at, by.username(), at, 0));
        core.audit(by.username(), "OFFER_LINK_CREATED", OFFER, offer, "valid to " + exp);
        return Data.mapOf("offer", offer, "token", token, "path", "/offer/" + token, "validTo", exp.toString());
    }

    private Doc openToken(String token) {
        if (!on(HcmW2Config.OFFER_ACCEPT) || token == null || token.length() < 20 || token.length() > 100) throw new PlatformException.NotFound("This link is not valid.");
        Doc t = core.store().find(OFFERTOKEN, tokenNumber(token)).orElseThrow(() -> new PlatformException.NotFound("This link is not valid."));
        if (!"OPEN".equals(t.status()) || HcmCore.date(Data.str(t.data(), "expiresOn")).isBefore(core.today())) throw new PlatformException.NotFound("This link is not valid or has expired.");
        return t;
    }

    private static String tokenNumber(String token) { return sha(token).substring(0, 40); }

    /** What the candidate sees: the terms of the offer, nothing about other people. */
    @Transactional(readOnly = true)
    public Map<String, Object> offerView(String token) {
        Doc t = openToken(token);
        Doc o = core.store().find(OFFER, Data.str(t.data(), "offer")).orElseThrow(() -> new PlatformException.NotFound("This link is not valid."));
        if (!"SENT".equals(o.status())) throw new PlatformException.NotFound("This offer is no longer open.");
        return Data.mapOf("jobTitle", Data.str(o.data(), "jobTitle"), "startDate", Data.str(o.data(), "startDate"), "validUntil", Data.str(o.data(), "expiryDate"), "employmentType", Data.str(o.data(), "employmentType"),
                "annualBase", Data.lng(o.data(), "annualBase"), "currency", Data.str(o.data(), "currency"), "candidateName", Data.str(core.store().find(CANDIDATE, Data.str(core.store().find(APPLICATION, Data.str(o.data(), "application")).map(Doc::data).orElse(Map.of()), "candidate")).map(Doc::data).orElse(Map.of()), "name"));
    }

    /** The candidate decides. ACCEPT needs the typed full name to match the candidate's name on file and an explicit confirmation. The link is used up. */
    @Transactional
    public Map<String, Object> offerDecide(String token, String decision, String typedName, boolean confirm) {
        Doc t = openToken(token);
        Doc o = core.store().findForUpdate(OFFER, Data.str(t.data(), "offer")).orElseThrow(() -> new PlatformException.NotFound("This link is not valid."));
        if (!"SENT".equals(o.status())) throw new PlatformException.NotFound("This offer is no longer open.");
        String d = decision == null ? "" : decision.toUpperCase(Locale.ROOT);
        if (!d.equals("ACCEPT") && !d.equals("DECLINE")) throw new PlatformException.Invalid("Choose accept or decline.");
        Map<String, Object> view = offerView(token);
        if (d.equals("ACCEPT")) {
            String want = String.valueOf(view.get("candidateName")).trim();
            if (!confirm) throw new PlatformException.Invalid("Tick the box to confirm that you accept the offer.");
            if (typedName == null || !typedName.trim().equalsIgnoreCase(want)) throw new PlatformException.Invalid("Type your full name exactly as it is written in the offer letter.");
            engine.transition(MODULE, OFFER, o.number(), "accept", Data.mapOf("acceptedOn", core.today().toString(), "signedName", typedName.trim()), PORTAL);
        } else engine.transition(MODULE, OFFER, o.number(), "decline", Data.mapOf("reason", "Declined by the candidate through the offer link"), PORTAL);
        core.save(core.store().find(OFFERTOKEN, t.number()).orElseThrow().withStatus("USED"), "offer-link");
        core.audit("offer-link", "OFFER_" + d + "_BY_LINK", OFFER, o.number(), "typed name " + (d.equals("ACCEPT") ? "matched" : "n/a"));
        return Data.mapOf("offer", o.number(), "result", d.equals("ACCEPT") ? "ACCEPTED" : "DECLINED");
    }
}
