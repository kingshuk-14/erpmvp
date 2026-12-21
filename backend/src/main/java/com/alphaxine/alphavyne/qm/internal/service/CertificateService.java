package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Certificates of conformance and material test certificates (QM-004). A certificate is a frozen snapshot of an accepted inspection lot (material, quantity, supplier,
 * standard reference, every characteristic with limits, measured value and verdict, and the usage decision) sealed with a SHA-256 digest over that content.
 * Verification recomputes the digest from the stored snapshot, compares it with the stored seal (and with a seal presented from a printed copy), checks that the lot
 * still says what the certificate says, and reports revocation. The seal proves integrity, it is not an electronic signature (that policy is open: approval A-22).
 */
@Service
public class CertificateService {
    private final RecordStores stores;
    private final Clock clock;

    public CertificateService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private RecordStore store() { return stores.of("qm"); }

    public Doc beforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        Doc lot = store().find(QmDocTypes.LOT, Data.str(d.data(), "lot")).orElseThrow(() -> new PlatformException.Invalid("Inspection lot not found."));
        String type = Data.str(d.data(), "certType");
        List<String> errors = new ArrayList<>();
        if (!List.of("ACCEPTED", "ACCEPTED_DEVIATION").contains(lot.status())) errors.add("Lot " + lot.number() + " is " + lot.status() + "; a certificate can only be issued for an accepted lot.");
        if ("COC".equals(type) && "ACCEPTED_DEVIATION".equals(lot.status())) errors.add("Lot " + lot.number() + " was accepted with a deviation; a certificate of conformance cannot be issued for it (issue a material test certificate with the measured values instead).");
        List<Map<String, Object>> lines = Data.lines(lot.data());
        if ("MTC".equals(type)) for (Map<String, Object> l : lines) if ("QUANTITATIVE".equals(Data.str(l, "type")) && l.get("resultMilli") == null) errors.add("Characteristic '" + Data.str(l, "characteristic") + "' has no measured value; a material test certificate lists all measured values.");
        for (Doc o : store().list(RecordStore.Query.of(QmDocTypes.CERT).data("lot", lot.number()).limit(200)))
            if ("ISSUED".equals(o.status()) && type.equals(Data.str(o.data(), "certType")) && !o.number().equals(d.number())) errors.add("Lot " + lot.number() + " already has an issued " + type + " (" + o.number() + "); revoke it first.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc plan = store().find(QmDocTypes.PLAN, Data.str(lot.data(), "plan")).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("material", Data.str(lot.data(), "material")); m.put("plant", Data.str(lot.data(), "plant")); m.put("origin", Data.str(lot.data(), "origin")); m.put("reference", Data.str(lot.data(), "reference"));
        m.put("supplier", Data.str(lot.data(), "supplier")); m.put("lotQtyMilli", Data.lng(lot.data(), "qtyMilli")); m.put("standard", plan == null ? null : Data.str(plan.data(), "standard"));
        m.put("decision", Data.str(lot.data(), "decision")); m.put("decisionBy", Data.str(lot.data(), "decisionBy")); m.put("decisionAt", Data.str(lot.data(), "decisionAt"));
        m.put("results", snapshot(lines));
        m.put("issuedAt", Instant.now(clock).toString());
        m.put("sealAlgorithm", "SHA-256 over canonical content v1");
        m.put("seal", seal(m, lot.number(), d.number()));
        return d.withData(m);
    }

    private static List<Map<String, Object>> snapshot(List<Map<String, Object>> lines) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("lineNo", Data.lng(l, "lineNo")); r.put("characteristic", Data.str(l, "characteristic")); r.put("type", Data.str(l, "type")); r.put("unit", Data.str(l, "unit"));
            r.put("lowerMilli", l.get("lowerMilli")); r.put("upperMilli", l.get("upperMilli")); r.put("resultMilli", l.get("resultMilli")); r.put("verdict", Data.str(l, "verdict"));
            out.add(r);
        }
        return out;
    }

    private static String canon(Object o) { return o == null ? "-" : String.valueOf(o); }

    /** Canonical, order-stable text of everything the certificate asserts; the digest of it is the seal. */
    static String canonical(Map<String, Object> m, String lot, String number) {
        StringBuilder b = new StringBuilder("AVQM-CERT-1|").append(number).append('|').append(lot).append('|');
        for (String k : new String[] {"certType", "material", "plant", "origin", "reference", "supplier", "lotQtyMilli", "standard", "decision", "decisionBy", "decisionAt", "issuedAt"}) b.append(canon(m.get(k))).append('|');
        for (Map<String, Object> r : Data.lines(Data.mapOf("lines", m.get("results")))) {
            for (String k : new String[] {"lineNo", "characteristic", "type", "unit", "lowerMilli", "upperMilli", "resultMilli", "verdict"}) b.append(canon(r.get(k))).append(';');
            b.append('\n');
        }
        return b.toString();
    }

    static String seal(Map<String, Object> m, String lot, String number) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical(m, lot, number).getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** One verification check. */
    public record Check(String name, boolean ok, String detail) {}

    public Map<String, Object> verify(String number, String presentedSeal) {
        Doc c = store().find(QmDocTypes.CERT, number).orElseThrow(() -> new PlatformException.NotFound("Certificate " + number + " not found."));
        List<Check> checks = new ArrayList<>();
        String lotNo = Data.str(c.data(), "lot");
        String recomputed = seal(c.data(), lotNo, c.number());
        checks.add(new Check("SEAL_INTACT", recomputed.equals(Data.str(c.data(), "seal")), "The stored content " + (recomputed.equals(Data.str(c.data(), "seal")) ? "matches" : "does NOT match") + " the seal made at issue."));
        if (presentedSeal != null && !presentedSeal.isBlank()) checks.add(new Check("PRESENTED_SEAL", presentedSeal.trim().equalsIgnoreCase(recomputed), "The seal on the presented copy " + (presentedSeal.trim().equalsIgnoreCase(recomputed) ? "matches" : "does NOT match") + " the recomputed seal."));
        Doc lot = store().find(QmDocTypes.LOT, lotNo).orElse(null);
        if (lot == null) checks.add(new Check("LOT_EXISTS", false, "Lot " + lotNo + " no longer exists."));
        else {
            boolean same = snapshot(Data.lines(lot.data())).equals(snapshot(Data.lines(Data.mapOf("lines", c.data().get("results")))))
                    && canon(Data.str(lot.data(), "decision")).equals(canon(Data.str(c.data(), "decision"))) && lot.status().startsWith("ACCEPTED");
            checks.add(new Check("LOT_UNCHANGED", same, same ? "Lot " + lotNo + " still shows the certified results and decision." : "Lot " + lotNo + " no longer shows the certified results or decision (status " + lot.status() + ")."));
        }
        checks.add(new Check("NOT_REVOKED", "ISSUED".equals(c.status()), "ISSUED".equals(c.status()) ? "The certificate is in force." : "The certificate is " + c.status() + (Data.str(c.data(), "reason") == null ? "." : ": " + Data.str(c.data(), "reason"))));
        boolean valid = checks.stream().allMatch(Check::ok);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("certificate", c.number()); out.put("certType", Data.str(c.data(), "certType")); out.put("lot", lotNo); out.put("material", Data.str(c.data(), "material")); out.put("status", c.status());
        out.put("valid", valid); out.put("seal", recomputed); out.put("checks", checks);
        return out;
    }

    /** The printable content of a certificate: header facts and the characteristic table in display units. */
    public Map<String, Object> print(String number) {
        Doc c = store().find(QmDocTypes.CERT, number).orElseThrow(() -> new PlatformException.NotFound("Certificate " + number + " not found."));
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean mtc = "MTC".equals(Data.str(c.data(), "certType"));
        for (Map<String, Object> r : Data.lines(Data.mapOf("lines", c.data().get("results")))) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("characteristic", Data.str(r, "characteristic")); o.put("unit", Data.str(r, "unit")); o.put("verdict", Data.str(r, "verdict"));
            if (r.get("lowerMilli") != null) o.put("lower", Qty.text(Data.lng(r, "lowerMilli")));
            if (r.get("upperMilli") != null) o.put("upper", Qty.text(Data.lng(r, "upperMilli")));
            if (mtc && r.get("resultMilli") != null) o.put("measured", Qty.text(Data.lng(r, "resultMilli")));
            rows.add(o);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("number", c.number()); out.put("certType", Data.str(c.data(), "certType")); out.put("status", c.status()); out.put("material", Data.str(c.data(), "material")); out.put("lot", Data.str(c.data(), "lot"));
        out.put("quantity", Qty.text(Data.lng(c.data(), "lotQtyMilli"))); out.put("supplier", Data.str(c.data(), "supplier")); out.put("standard", Data.str(c.data(), "standard")); out.put("recipient", Data.str(c.data(), "recipient"));
        out.put("decision", Data.str(c.data(), "decision")); out.put("issuedAt", Data.str(c.data(), "issuedAt")); out.put("issuedBy", c.createdBy()); out.put("seal", Data.str(c.data(), "seal")); out.put("rows", rows);
        return out;
    }

    /**
     * The certificate as a PDF (shared {@code PdfBuilder}): facts, the characteristic table (measured values on a material test certificate), the usage decision and the seal. A revoked certificate carries
     * a REVOKED watermark. The seal proves integrity; the PDF is not an electronic signature (approval A-22) and says so.
     */
    @SuppressWarnings("unchecked")
    public byte[] pdf(String number) {
        Map<String, Object> c = print(number);
        boolean mtc = "MTC".equals(c.get("certType")), revoked = "REVOKED".equals(c.get("status"));
        String seal = String.valueOf(c.get("seal"));
        PdfBuilder b = new PdfBuilder("Certificate " + c.get("number") + " | seal " + seal.substring(0, Math.min(16, seal.length())));
        if (revoked) b.watermark("REVOKED");
        double w = b.usable();
        b.text(mtc ? "MATERIAL TEST CERTIFICATE" : "CERTIFICATE OF CONFORMANCE", PdfBuilder.MARGIN, w, 16, true, PdfBuilder.Align.LEFT).advance(24);
        String[][] facts = {{"Certificate", String.valueOf(c.get("number"))}, {"Status", String.valueOf(c.get("status"))}, {"Material", String.valueOf(c.get("material"))}, {"Inspection lot", String.valueOf(c.get("lot"))},
                {"Lot quantity", String.valueOf(c.get("quantity"))}, {"Supplier", String.valueOf(nz(c.get("supplier")))}, {"Standard or specification", String.valueOf(nz(c.get("standard")))}, {"Issued to", String.valueOf(nz(c.get("recipient")))},
                {"Usage decision", String.valueOf(nz(c.get("decision"))) + (c.get("issuedBy") == null ? "" : " (issued by " + c.get("issuedBy") + ")")}, {"Issued at", String.valueOf(nz(c.get("issuedAt")))}};
        for (String[] f : facts) {
            b.ensure(14);
            b.text(f[0], PdfBuilder.MARGIN, 150, 9, true, PdfBuilder.Align.LEFT);
            b.text(f[1], PdfBuilder.MARGIN + 155, w - 155, 9, false, PdfBuilder.Align.LEFT);
            b.advance(13);
        }
        b.advance(8).rule().advance(8);
        var L = PdfBuilder.Align.LEFT; var R = PdfBuilder.Align.RIGHT;
        List<PdfBuilder.Col> cols = mtc
                ? List.of(new PdfBuilder.Col("Characteristic", 190, L), new PdfBuilder.Col("Unit", 45, L), new PdfBuilder.Col("Lower", 60, R), new PdfBuilder.Col("Upper", 60, R), new PdfBuilder.Col("Measured", 65, R), new PdfBuilder.Col("Result", 95, L))
                : List.of(new PdfBuilder.Col("Characteristic", 250, L), new PdfBuilder.Col("Unit", 60, L), new PdfBuilder.Col("Lower", 70, R), new PdfBuilder.Col("Upper", 70, R), new PdfBuilder.Col("Result", 65, L));
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) c.get("rows")) {
            List<String> row = new ArrayList<>(List.of(String.valueOf(r.get("characteristic")), String.valueOf(nz(r.get("unit"))), String.valueOf(nz(r.get("lower"))), String.valueOf(nz(r.get("upper")))));
            if (mtc) row.add(String.valueOf(nz(r.get("measured"))));
            row.add(String.valueOf(nz(r.get("verdict"))));
            rows.add(row);
        }
        b.table(cols, rows, 9);
        b.advance(12);
        b.paragraph("Seal (SHA-256 over the certified content): " + seal, PdfBuilder.MARGIN, w, 8, false);
        b.paragraph("The seal proves that the content has not changed since issue; verify it in the Quality module against the stored certificate. It is not an electronic signature.", PdfBuilder.MARGIN, w, 8, false);
        if (revoked) b.paragraph("This certificate has been REVOKED and is no longer valid.", PdfBuilder.MARGIN, w, 10, true);
        return b.build();
    }

    private static Object nz(Object o) { return o == null ? "-" : o; }
}
