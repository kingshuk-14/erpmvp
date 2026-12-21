package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTds;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.TdsApi;
import com.alphaxine.alphavyne.fi.internal.store.TdsPositionStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.TaxIdValidator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * The TDS engine (WP-02, WP-03): MECHANISM ONLY. A deduction is rate x base computed from a SIGNED {@code TDSCODE} reference record; the code of this class contains no rate, threshold, section
 * reference, nature code, form number or month name. What is in force for a party comes from {@code TDSPARTY} records (effective-dated), lower-deduction certificates from {@code TDSCERT}.
 *
 * <p>Fail closed: no code in force means "not applicable" (nothing is deducted and nothing is asked), but a code that is unsigned, inactive, out of validity, ambiguous (two codes in force for
 * one party and date, two certificates valid) or whose tax split is unknown while the base rule excludes tax is REFUSED (the caller raises an exception for Finance), never guessed.
 *
 * <p>CONCURRENCY (specification WP-02): the threshold counter of (company, party, direction, code, tax year) lives in {@code fi.tds_position}. {@link #computeLocked} takes a ROW LOCK on it
 * ({@link TdsPositionStore#lock}: insert-if-absent, then SELECT ... FOR UPDATE) and the lock lasts until the caller's transaction ends, which is the transaction of the posting. The decision
 * (crossing the threshold, the part a certificate still covers) depends on the total before this payment, so a plain atomic upsert would not be enough; {@link #record} then adds with one
 * relative UPDATE. Never decide from {@link #compute} (no lock) inside a posting.
 *
 * <p>Threshold semantics (arithmetic, written down so the signing accountant can check it): with basis ANY, or both thresholds 0, every payment deducts. AGGREGATE deducts once the annual total
 * including this payment EXCEEDS the aggregate threshold (a threshold of 0 means none). SINGLE_OR_AGGREGATE deducts when this payment exceeds the single threshold (if not 0) or the aggregate test
 * passes (if the aggregate threshold is not 0). When the test passes the deduction applies to the WHOLE payment, not only the excess. "Exceeds" rather than "reaches" is an arithmetic
 * choice that the accountant must confirm (approval A-721).
 */
@Service
public class TdsService implements TdsApi {
    static final Pattern DETERMINATION_VALUE = Pattern.compile("[A-Za-z0-9_.\\-]{1,20}");
    private final RecordStores stores;
    private final ConfigApi config;
    private final TdsPositionStore positions;
    private final TaxIdValidator taxIds;

    public TdsService(RecordStores stores, ConfigApi config, TdsPositionStore positions, TaxIdValidator taxIds) {
        this.stores = stores;
        this.config = config;
        this.positions = positions;
        this.taxIds = taxIds;
    }

    RecordStore store() { return stores.of("fi"); }

    // ---- tax year ---------------------------------------------------------------------------------------------------------------------

    int startMonth(String company) {
        Optional<Object> v = config.value(FiTds.CFG_TAX_YEAR_START_MONTH, company);
        if (v.isEmpty() || !(v.get() instanceof Number n) || n.intValue() < 1 || n.intValue() > 12)
            throw new PlatformException.Invalid("Setting " + FiTds.CFG_TAX_YEAR_START_MONTH + " must be a month number from 1 to 12 (Admin Console, Configuration items).");
        return n.intValue();
    }

    /** The tax year label of a date: the year it starts in, and the last two digits of the next (for example 2026-27); a tax year that starts in January is labelled by that year alone. */
    public String taxYear(String company, LocalDate d) {
        int sm = startMonth(company);
        int y = d.getMonthValue() >= sm ? d.getYear() : d.getYear() - 1;
        return sm == 1 ? String.valueOf(y) : y + "-" + String.format("%02d", (y + 1) % 100);
    }

    /** Q1 to Q4 of the tax year of a date. */
    public String quarter(String company, LocalDate d) {
        int sm = startMonth(company);
        int m = Math.floorMod(d.getMonthValue() - sm, 12);
        return "Q" + (m / 3 + 1);
    }

    /** The last day of the quarter that {@code d} falls in. */
    public LocalDate quarterEnd(String company, LocalDate d) {
        int sm = startMonth(company);
        int m = Math.floorMod(d.getMonthValue() - sm, 12);
        LocalDate firstOfMonth = d.withDayOfMonth(1);
        return firstOfMonth.plusMonths(3 - (m % 3)).minusDays(1);
    }

    // ---- reference lookups --------------------------------------------------------------------------------------------------------------

    private static LocalDate date(Doc d, String field) {
        String s = Data.str(d.data(), field);
        return s == null ? null : LocalDate.parse(s);
    }

    private static boolean inForce(Doc d, String from, String to, LocalDate on) {
        LocalDate f = date(d, from), t = date(d, to);
        return (f == null || !on.isBefore(f)) && (t == null || !on.isAfter(t));
    }

    private static boolean companyOk(Doc d, String company) {
        String c = Data.str(d.data(), "companyCode");
        return c == null || c.equals(company);
    }

    List<Doc> refs(String kind) { return store().list(RecordStore.Query.of("ref." + kind).limit(5000)); }

    /** What the engine decided about which code applies, before it looks at amounts. */
    record Resolved(Doc code, Doc partyRow, String taxYear, String refusal, String notApplicable) {
        boolean usable() { return code != null && refusal == null && notApplicable == null; }
    }

    Resolved resolve(TdsRequest r) {
        String company = r.companyCode();
        String taxYear = taxYear(company, r.date());
        String flag = FiTds.PAYABLE.equals(r.direction()) ? FiTds.CFG_PAYABLE_ENABLED : FiTds.CFG_ENABLED;
        if (!config.bool(flag, company)) return new Resolved(null, null, taxYear, null, "TDS is switched off for company code " + company + " (setting " + flag + ").");
        Doc partyRow = null;
        String codeId = r.code();
        if (codeId == null || codeId.isBlank()) {
            List<Doc> inForce = refs(FiTds.TDSPARTY).stream().filter(d -> "ACTIVE".equals(d.status()) && companyOk(d, company)
                    && r.party().equals(Data.str(d.data(), "party")) && r.direction().equals(Data.str(d.data(), "direction")) && inForce(d, "validFrom", "validTo", r.date())).toList();
            if (inForce.isEmpty()) return new Resolved(null, null, taxYear, null, "No TDS code is in force for party " + r.party() + " on " + r.date() + ".");
            if (inForce.stream().map(d -> Data.str(d.data(), "tdsCode")).distinct().count() > 1 || inForce.size() > 1)
                return new Resolved(null, null, taxYear, "More than one TDS code assignment is in force for party " + r.party() + " on " + r.date() + " (" + inForce.stream().map(d -> d.number() + "=" + Data.str(d.data(), "tdsCode")).toList()
                        + "): end-date all but one; the engine does not choose.", null);
            partyRow = inForce.get(0);
            codeId = Data.str(partyRow.data(), "tdsCode");
        }
        Doc code = store().find("ref." + FiTds.TDSCODE, codeId).orElse(null);
        if (code == null) return new Resolved(null, partyRow, taxYear, "TDS code " + codeId + " does not exist.", null);
        String where = "TDS code " + codeId;
        if (!"ACTIVE".equals(code.status())) return new Resolved(code, partyRow, taxYear, where + " is inactive.", null);
        if (!companyOk(code, company)) return new Resolved(code, partyRow, taxYear, where + " is not valid for company code " + company + ".", null);
        if (Boolean.TRUE.equals(code.data().get("doNotUse"))) return new Resolved(code, partyRow, taxYear, where + " is marked do-not-use (A-723): it is not used in the pilot and is refused until the CA's written decision clears the mark.", null);
        if (!inForce(code, "effectiveFrom", "effectiveTo", r.date())) return new Resolved(code, partyRow, taxYear, where + " is not in force on " + r.date() + ".", null);
        if (Data.str(code.data(), "signOffName") == null || Data.str(code.data(), "signOffDate") == null)
            return new Resolved(code, partyRow, taxYear, where + " has not been signed off (sign-off name and date are blank): a rate table must be signed by a chartered accountant before it is used (approval Q-CA-09).", null);
        String key = determinationValue(code, r.direction());
        if (!DETERMINATION_VALUE.matcher(key).matches())
            return new Resolved(code, partyRow, taxYear, where + ": the account key '" + key + "' must be 1-20 characters (letters, digits, _ . -).", null);
        return new Resolved(code, partyRow, taxYear, null, null);
    }

    /** The value of the account-determination dimension "Tax code" that selects the TDS account of a code: the code's account-key field, else the code itself. */
    static String determinationValue(Doc code, String direction) {
        String k = Data.str(code.data(), FiTds.RECEIVABLE.equals(direction) ? "tdsReceivableAccountKey" : "tdsPayableAccountKey");
        return k == null ? code.number() : k;
    }

    // ---- computation ---------------------------------------------------------------------------------------------------------------------

    /** A computation together with what the caller needs afterwards. {@code row} is the LOCKED counter (null when the code did not resolve). */
    public record Locked(TdsComputation computation, Doc code, TdsPositionStore.Row row, Doc partyRow) {}

    @Override
    public TdsComputation compute(TdsRequest req) {
        validate(req);
        Resolved res = resolve(req);
        if (!res.usable()) return failed(req, res);
        TdsPositionStore.Row row = positions.find(req.companyCode(), req.party(), req.direction(), res.code().number(), res.taxYear())
                .orElse(new TdsPositionStore.Row(req.companyCode(), req.party(), req.direction(), res.code().number(), res.taxYear(), 0, 0, 0, 0));
        return evaluate(req, res, row);
    }

    /** As {@link #compute} but takes the row lock on the counter first; use inside the transaction that posts. */
    public Locked computeLocked(TdsRequest req) {
        validate(req);
        Resolved res = resolve(req);
        if (!res.usable()) return new Locked(failed(req, res), res.code(), null, res.partyRow());
        TdsPositionStore.Row row = positions.lock(req.companyCode(), req.party(), req.direction(), res.code().number(), res.taxYear());
        return new Locked(evaluate(req, res, row), res.code(), row, res.partyRow());
    }

    /** Adds to the counter (the row is locked by {@link #computeLocked} earlier in the same transaction). */
    public void record(String company, String party, String direction, String code, String taxYear, long baseDelta, long deductedDelta, long certDelta) {
        if (!positions.add(company, party, direction, code, taxYear, baseDelta, deductedDelta, certDelta))
            throw new PlatformException.Conflict("The TDS counter row for " + party + "/" + code + "/" + taxYear + " does not exist; it must be locked before it is changed.");
    }

    /** Locks a counter row (for take-backs); same row lock as {@link #computeLocked}. */
    public TdsPositionStore.Row lock(String company, String party, String direction, String code, String taxYear) { return positions.lock(company, party, direction, code, taxYear); }

    private static void validate(TdsRequest r) {
        List<String> e = new ArrayList<>();
        if (r == null) throw new PlatformException.Invalid("A TDS request is required.");
        if (r.companyCode() == null || r.companyCode().isBlank()) e.add("Company code is required.");
        if (r.party() == null || r.party().isBlank()) e.add("Party is required.");
        if (!FiTds.RECEIVABLE.equals(r.direction()) && !FiTds.PAYABLE.equals(r.direction())) e.add("Direction must be RECEIVABLE or PAYABLE.");
        if (r.date() == null) e.add("A date is required.");
        if (r.lines() == null || r.lines().isEmpty()) e.add("At least one line is required.");
        else for (Line l : r.lines()) if (l.grossMinor() < 0 || l.taxMinor() < 0 || l.taxMinor() > l.grossMinor()) e.add("Line " + l.ref() + ": amounts must not be negative and the tax cannot exceed the gross amount.");
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
    }

    private TdsComputation failed(TdsRequest r, Resolved res) {
        boolean refused = res.refusal != null;
        return new TdsComputation(false, refused, refused ? res.refusal : res.notApplicable, res.code == null ? null : res.code.number(), res.code == null ? null : Data.str(res.code.data(), "itAct2025Ref"),
                res.taxYear, 0, res.code == null ? 0 : (int) Data.lng(res.code.data(), "rateBp"), 0, false, null, 0, List.of(), List.of());
    }

    private static BigDecimal bd(long v) { return BigDecimal.valueOf(v); }

    /** round(rate x base / 10000) to a multiple of {@code unit} minor units, half up. */
    static long deduct(long baseMinor, long rateBp, long unit) {
        if (baseMinor <= 0 || rateBp <= 0) return 0;
        BigDecimal q = bd(baseMinor).multiply(bd(rateBp)).divide(bd(10000L).multiply(bd(unit)), 0, RoundingMode.HALF_UP);
        return q.multiply(bd(unit)).longValueExact();
    }

    private long roundUnit(String company) {
        Optional<Object> v = config.value(FiTds.CFG_ROUND_TO_MINOR, company);
        long u = v.isPresent() && v.get() instanceof Number n ? n.longValue() : 1L;
        if (u < 1) throw new PlatformException.Invalid("Setting " + FiTds.CFG_ROUND_TO_MINOR + " must be 1 or more (minor units).");
        return u;
    }

    private TdsComputation evaluate(TdsRequest r, Resolved res, TdsPositionStore.Row pos) {
        Doc code = res.code();
        String company = r.companyCode();
        List<String> warnings = new ArrayList<>();
        long rateBp = Data.lng(code.data(), "rateBp"), thrSingle = Data.lng(code.data(), "thresholdSingleMinor"), thrAgg = Data.lng(code.data(), "thresholdAggregateMinor");
        String basis = Data.str(code.data(), "thresholdBasis"), baseRule = Data.str(code.data(), "baseRule");
        boolean excludeTax = FiTds.BASE_EX_GST.equals(baseRule) && config.bool(FiTds.CFG_BASE_EXCLUDES_TAX, company);
        long unit = roundUnit(company);

        // Payable side only (A-720, A-725): the PAN test is a VALIDATED PAN on the vendor master (format and holder letter, platform TaxIdValidator), not the panAvailable flag alone. A PAN that fails the check counts as absent.
        // Reading of A-725 item 5 against A-720: "no PAN status recorded at all" (neither a PAN nor the panAvailable flag on the party row) is REFUSED; "not furnished / invalid / flag only" is the higher rate and an exception for Finance.
        boolean noPan = false;
        if (FiTds.PAYABLE.equals(r.direction())) {
            Map<String, Object> pd = res.partyRow() == null ? Map.of() : res.partyRow().data();
            String pan = Data.str(pd, "pan");
            boolean flagRecorded = pd.get("panAvailable") instanceof Boolean;
            if (pan == null && !flagRecorded)
                return refusal(res, code, "No PAN status is recorded for party " + r.party() + " (neither a PAN nor the field panAvailable on its TDS code assignment): the rate cannot be decided, nothing is withheld.");
            String problem = pan == null ? "no PAN on the vendor master" : taxIds.panProblem(pan);
            if (problem != null) {
                Optional<Object> higher = config.value(FiTds.CFG_HIGHER_RATE_NO_PAN_BP, company);
                if (higher.isEmpty() || !(higher.get() instanceof Number n) || n.longValue() < 0)
                    return refusal(res, code, "Party " + r.party() + " has no valid PAN and the setting " + FiTds.CFG_HIGHER_RATE_NO_PAN_BP + " is not set: the normal rate is NOT used in its place (approval A-720). Set the rate or obtain the PAN.");
                rateBp = ((Number) higher.get()).longValue();
                noPan = true;
                warnings.add("No valid PAN (" + problem + "): the higher rate of " + rateBp + " basis points (setting " + FiTds.CFG_HIGHER_RATE_NO_PAN_BP + ") applies instead of the rate of code " + code.number() + "; the payment is not blocked.");
            }
        }

        // base per line
        List<LineResult> lineBase = new ArrayList<>();
        long total = 0;
        for (Line l : r.lines()) {
            if (excludeTax && !l.taxKnown())
                return refusal(res, code, "The tax split of " + l.ref() + " is not known, and the base of code " + code.number() + " excludes tax (rule " + baseRule + ", setting " + FiTds.CFG_BASE_EXCLUDES_TAX + "): the base cannot be decided.");
            long base = excludeTax ? l.grossMinor() - l.taxMinor() : l.grossMinor();
            lineBase.add(new LineResult(l.ref(), base, 0));
            total += base;
        }

        // certificate
        List<Doc> certs = refs(FiTds.TDSCERT).stream().filter(d -> "ACTIVE".equals(d.status()) && companyOk(d, company) && r.party().equals(Data.str(d.data(), "party"))
                && r.direction().equals(Data.str(d.data(), "direction")) && code.number().equals(Data.str(d.data(), "tdsCode"))).toList();
        List<Doc> valid = certs.stream().filter(d -> inForce(d, "validFrom", "validTo", r.date())).toList();
        if (valid.size() > 1) return refusal(res, code, "More than one lower-deduction certificate is valid for party " + r.party() + " and code " + code.number() + " on " + r.date() + " (" + valid.stream().map(Doc::number).toList() + "): the engine does not choose.");
        for (Doc c : certs) if (!valid.contains(c)) warnings.add("Certificate " + Data.str(c.data(), "certificateNumber") + " is not valid on " + r.date() + " (valid " + Data.str(c.data(), "validFrom") + " to " + Data.str(c.data(), "validTo") + "): the standard rate applies.");
        Doc cert = valid.isEmpty() ? null : valid.get(0);

        // threshold
        long before = pos.ytdBaseMinor();
        boolean noThreshold = FiTds.BASIS_ANY.equals(basis) || (thrSingle == 0 && thrAgg == 0);
        boolean aggPass = thrAgg > 0 && before + total > thrAgg;
        boolean singlePass = FiTds.BASIS_SINGLE_OR_AGGREGATE.equals(basis) && thrSingle > 0 && total > thrSingle;
        boolean aggOnlyZero = FiTds.BASIS_AGGREGATE.equals(basis) && thrAgg == 0;   // an aggregate basis with no aggregate threshold: no threshold
        boolean passed = noThreshold || aggOnlyZero || aggPass || singlePass;
        boolean alreadyPast = noThreshold || aggOnlyZero || (thrAgg > 0 && before > thrAgg);
        if (!passed) {
            return new TdsComputation(false, false, "Below the threshold of code " + code.number() + ": payments so far in tax year " + res.taxYear() + " " + before + " + this payment " + total
                    + (thrAgg > 0 ? " do not exceed the annual threshold " + thrAgg : "") + (singlePass || thrSingle > 0 ? " and this payment does not exceed the single-payment threshold " + thrSingle : "") + " (minor units).",
                    code.number(), Data.str(code.data(), "itAct2025Ref"), res.taxYear(), total, (int) rateBp, 0, false, cert == null ? null : Data.str(cert.data(), "certificateNumber"), 0, warnings, lineBase);
        }
        boolean crossed = !alreadyPast;

        // deduction per line, certificate first
        long certRate = cert == null ? 0 : Data.lng(cert.data(), "rateBp");
        boolean limited = cert != null && cert.data().get("limitMinor") != null;
        long capacity = cert == null ? 0 : limited ? Math.max(0, Data.lng(cert.data(), "limitMinor") - pos.certBaseMinor()) : Long.MAX_VALUE;
        long deductedTotal = 0, covered = 0;
        List<LineResult> out = new ArrayList<>();
        for (LineResult lb : lineBase) {
            long cov = cert == null ? 0 : Math.min(lb.baseMinor(), capacity);
            if (cert != null && limited) capacity -= cov;
            long d = deduct(cov, certRate, unit) + deduct(lb.baseMinor() - cov, rateBp, unit);
            covered += cov;
            deductedTotal += d;
            out.add(new LineResult(lb.ref(), lb.baseMinor(), d));
        }
        if (cert != null && covered < total) warnings.add("The limit of certificate " + Data.str(cert.data(), "certificateNumber") + " is exhausted: " + (total - covered) + " (minor units) of this payment is above it and uses the standard rate.");
        String certNo = cert == null ? null : Data.str(cert.data(), "certificateNumber");
        if (deductedTotal == 0)
            return new TdsComputation(false, false, cert != null ? "Certificate " + certNo + " is valid and covers this payment at a rate of " + certRate + " basis points: nothing is deducted." : "The computed deduction is zero.",
                    code.number(), Data.str(code.data(), "itAct2025Ref"), res.taxYear(), total, (int) rateBp, 0, crossed, certNo, covered, warnings, out, noPan);
        return new TdsComputation(true, false, "", code.number(), Data.str(code.data(), "itAct2025Ref"), res.taxYear(), total, (int) rateBp, deductedTotal, crossed, certNo, covered, warnings, out, noPan);
    }

    private TdsComputation refusal(Resolved res, Doc code, String why) {
        return new TdsComputation(false, true, why, code.number(), Data.str(code.data(), "itAct2025Ref"), res.taxYear(), 0, (int) Data.lng(code.data(), "rateBp"), 0, false, null, 0, List.of(), List.of());
    }

    // ---- posting lines ---------------------------------------------------------------------------------------------------------------------

    @Override
    public List<PostingRequest.Item> receivableLines(TdsComputation c) {
        List<PostingRequest.Item> out = new ArrayList<>();
        if (!c.applicable()) return out;
        Doc code = store().find("ref." + FiTds.TDSCODE, c.code()).orElseThrow(() -> new PlatformException.Invalid("TDS code " + c.code() + " does not exist."));
        String key = determinationValue(code, FiTds.RECEIVABLE);
        for (LineResult l : c.lines()) if (l.deductedMinor() > 0) out.add(new PostingRequest.Item("AMOUNT", l.deductedMinor(), Map.of("taxCode", key), "TDS " + c.sectionRef() + " on " + l.ref()));
        return out;
    }

    @Override
    public List<PostingRequest.Item> payableLines(TdsComputation c) {
        if (!c.applicable()) return List.of();
        Doc code = store().find("ref." + FiTds.TDSCODE, c.code()).orElseThrow(() -> new PlatformException.Invalid("TDS code " + c.code() + " does not exist."));
        return List.of(new PostingRequest.Item("TDS", c.deductedMinor(), Map.of("taxCode", determinationValue(code, FiTds.PAYABLE)), "TDS " + c.sectionRef()));
    }

    /** Counters of a company and tax year with the threshold of each code (reports). */
    public List<TdsPosition> positions(String company, String taxYear, String party) {
        List<TdsPosition> out = new ArrayList<>();
        for (TdsPositionStore.Row r : positions.list(company, taxYear, party)) {
            long thr = store().find("ref." + FiTds.TDSCODE, r.code()).map(c -> Data.lng(c.data(), "thresholdAggregateMinor")).orElse(0L);
            out.add(new TdsPosition(r.companyCode(), r.party(), r.direction(), r.code(), r.taxYear(), r.ytdBaseMinor(), r.ytdDeductedMinor(), r.certBaseMinor(), thr, thr > 0 ? Math.max(0, thr - r.ytdBaseMinor()) : 0));
        }
        return out;
    }

    @Override
    public TdsPosition position(Party party, String code, String taxYear) {
        Doc c = store().find("ref." + FiTds.TDSCODE, code).orElseThrow(() -> new PlatformException.NotFound("TDS code " + code + " does not exist."));
        TdsPositionStore.Row r = positions.find(party.companyCode(), party.partyId(), party.direction(), code, taxYear).orElse(new TdsPositionStore.Row(party.companyCode(), party.partyId(), party.direction(), code, taxYear, 0, 0, 0, 0));
        long thr = Data.lng(c.data(), "thresholdAggregateMinor");
        return new TdsPosition(r.companyCode(), r.party(), r.direction(), r.code(), r.taxYear(), r.ytdBaseMinor(), r.ytdDeductedMinor(), r.certBaseMinor(), thr, thr > 0 ? Math.max(0, thr - r.ytdBaseMinor()) : 0);
    }
}
