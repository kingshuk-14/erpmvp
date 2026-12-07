package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import com.alphaxine.alphavyne.plm.internal.vault.FormatAdapter;
import com.alphaxine.alphavyne.plm.internal.vault.GeometryConverter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Controlled documents and the CAD-neutral vault (PLM-010, PLM-001). A document has numbered revisions (A, B, ...), each a hashed file in a content-addressed blob store whose metadata
 * comes from an exchange-format adapter; markups and redlines against a revision; and a release that records a click-to-sign e-signature bound to a SHA-256 digest of the revision.
 * Release is a workflow-approvable action: with an approval chain configured the signer is the approver who completes the chain. The signature is a click-to-sign record, NOT a
 * qualified electronic signature (approvals A-22, A-26 defaults; legal validity per country is for the customer's counsel).
 */
@Service
public class DocumentControlService {
    public static final String BLOB = "BLOB";
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final List<FormatAdapter> adapters;
    private final GeometryConverter converter;

    public DocumentControlService(RecordStores stores, ConfigApi config, Clock clock, List<FormatAdapter> adapters, GeometryConverter converter) {
        this.stores = stores; this.config = config; this.clock = clock; this.adapters = adapters; this.converter = converter;
    }

    RecordStore store() { return stores.of("plm"); }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOf(Doc d, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (d.data().get(key) instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    static String sha(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    static String revLetter(int n) {
        if (n > 26) return "R" + n;
        return String.valueOf((char) ('A' + n - 1));
    }

    /** What an e-signature binds: document number, revision, content hash and title. */
    static String signedDigest(Doc d, Map<String, Object> rev) {
        return sha((d.number() + "|" + Data.str(rev, "rev") + "|" + Data.str(rev, "sha256") + "|" + Data.str(d.data(), "title")).getBytes(StandardCharsets.UTF_8));
    }

    // ---- save ------------------------------------------------------------------------------------------------------------------------------

    public Doc beforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        return d.put("revisions", new ArrayList<>()).put("markups", new ArrayList<>()).put("signatures", new ArrayList<>()).put("history", new ArrayList<>());
    }

    private Doc log(Doc d, String event, Principal by, String text) {
        List<Map<String, Object>> h = listOf(d, "history");
        h.add(Data.mapOf("event", event, "by", by.username(), "at", clock.instant().toString(), "text", text == null ? "" : text));
        return d.put("history", h);
    }

    // ---- actions ---------------------------------------------------------------------------------------------------------------------------

    public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (action) {
            case "add_revision" -> addRevision(d, p, by);
            case "markup", "markup_rel" -> markup(d, p, by);
            case "resolve_markup", "resolve_rel" -> resolveMarkup(d, p, by);
            case "release" -> release(d, p, by);
            case "revise" -> log(d, "REVISE", by, Data.str(p, "reason"));
            case "obsolete" -> log(d.put("obsoleteReason", Data.str(p, "reason")), "OBSOLETE", by, Data.str(p, "reason"));
            default -> d;
        };
    }

    private FormatAdapter adapterFor(String fileName) { return adapters.stream().filter(a -> a.accepts(fileName)).findFirst().orElse(null); }

    private Doc addRevision(Doc d, Map<String, Object> p, Principal by) {
        String fileName = Data.str(p, "fileName"), enc = Data.str(p, "encoding"), content = Data.str(p, "content");
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) throw new PlatformException.Invalid("The file name must not contain a path.");
        byte[] bytes;
        try { bytes = "BASE64".equals(enc) ? Base64.getMimeDecoder().decode(content) : content.getBytes(StandardCharsets.UTF_8); }
        catch (IllegalArgumentException e) { throw new PlatformException.Invalid("The content is not valid base64."); }
        long max = config.number(PlmConfigKeys.VAULT_MAX_BYTES, null);
        if (bytes.length == 0) throw new PlatformException.Invalid("The file is empty.");
        if (max > 0 && bytes.length > max) throw new PlatformException.Invalid("The file is " + bytes.length + " bytes; the vault accepts at most " + max + " (configuration " + PlmConfigKeys.VAULT_MAX_BYTES + ").");
        FormatAdapter ad = adapterFor(fileName);
        String docClass = Data.str(d.data(), "docClass");
        if (ad == null && ("MODEL".equals(docClass) || "DRAWING".equals(docClass))) throw new PlatformException.Invalid(fileName + ": no format adapter accepts this file type. Supported: " + supportedFormats() + ".");
        Map<String, Object> meta = ad == null ? new LinkedHashMap<>() : ad.metadata(fileName, bytes);
        String format = ad == null ? "OTHER" : ad.format();
        String sha = sha(bytes);
        List<Map<String, Object>> revs = listOf(d, "revisions");
        if (!revs.isEmpty() && sha.equals(Data.str(revs.get(revs.size() - 1), "sha256"))) throw new PlatformException.Invalid("The file is identical to revision " + Data.str(revs.get(revs.size() - 1), "rev") + "; nothing to revise.");
        store().getOrCreateForUpdate(new Doc(0, BLOB, sha, null, "STORED", null, null, null, 0, Data.mapOf("encoding", "BASE64", "content", Base64.getEncoder().encodeToString(bytes), "size", (long) bytes.length),
                by.username(), clock.instant(), by.username(), clock.instant(), 0));
        for (Map<String, Object> r : revs) if ("WORKING".equals(Data.str(r, "status"))) r.put("status", "SUPERSEDED");
        GeometryConverter.Result prev = converter.convert(format, fileName, bytes);
        Map<String, Object> rev = Data.mapOf("rev", revLetter(revs.size() + 1), "no", (long) revs.size() + 1, "fileName", fileName, "format", format, "size", (long) bytes.length, "sha256", sha, "metadata", meta,
                "author", by.username(), "at", clock.instant().toString(), "note", Data.str(p, "note") == null ? "" : Data.str(p, "note"), "status", "WORKING", "preview", prev.status(), "previewMessage", prev.message());
        revs.add(rev);
        return log(d.put("revisions", revs), "ADD_REVISION", by, "Revision " + Data.str(rev, "rev") + " " + fileName + " (" + format + ")");
    }

    /** How the browser viewer can show a revision (PLM-005): MESH_3D (STL, OBJ, glTF), DRAWING_2D (DXF), PDF, IMAGE, or NONE with the reason (STEP, IGES and native CAD need a converter, approval A-80). */
    public Map<String, Object> view(Doc d, String rev) {
        Map<String, Object> r = revision(d, rev);
        String format = Data.str(r, "format");
        String kind = switch (format == null ? "" : format) { case "STL", "OBJ", "GLTF" -> "MESH_3D"; case "DXF" -> "DRAWING_2D"; case "PDF" -> "PDF"; case "IMAGE" -> "IMAGE"; default -> "NONE"; };
        String reason = "NONE".equals(kind) ? (java.util.Set.of("STEP", "IGES", "NATIVE_CAD", "3MF", "IFC", "JT", "PARASOLID", "ACIS_SAT").contains(format)
                ? format + " needs a geometry converter to be shown (approval A-80); read for metadata only; export STL, OBJ, glTF, DXF or PDF from the CAD system to view it here." : "This file type has no viewer.") : "";
        Map<String, Object> meta = map(r.get("metadata"));
        if ("IMAGE".equals(kind) && Boolean.TRUE.equals(meta.get("activeContent"))) { kind = "NONE"; reason = "The SVG contains scripts or event handlers and is not displayed."; }
        return Data.mapOf("document", d.number(), "rev", Data.str(r, "rev"), "fileName", Data.str(r, "fileName"), "format", format, "kind", kind, "viewable", !"NONE".equals(kind), "reason", reason, "size", Data.lng(r, "size"),
                "sha256", Data.str(r, "sha256"), "metadata", meta, "status", Data.str(r, "status"));
    }

    public Map<String, Object> formats() {
        return Data.mapOf("formats", adapters.stream().map(FormatAdapter::format).distinct().sorted().toList(), "converter", converter.getClass().getSimpleName(),
                "note", "Neutral formats are read for metadata; native CAD files are stored unread. Real converters need approval A-80.");
    }

    String supportedFormats() { return adapters.stream().map(FormatAdapter::format).distinct().sorted().toList().toString(); }

    private Map<String, Object> revision(Doc d, String rev) {
        List<Map<String, Object>> revs = listOf(d, "revisions");
        if (revs.isEmpty()) throw new PlatformException.Invalid("The document has no revision yet; add a file first.");
        if (rev == null || "latest".equalsIgnoreCase(rev)) return revs.get(revs.size() - 1);
        return revs.stream().filter(r -> rev.equalsIgnoreCase(Data.str(r, "rev"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("The document has no revision " + rev + "."));
    }

    private Doc markup(Doc d, Map<String, Object> p, Principal by) {
        Map<String, Object> rev = revision(d, Data.str(p, "rev"));
        List<Map<String, Object>> ms = listOf(d, "markups");
        long no = ms.size() + 1;
        ms.add(Data.mapOf("no", no, "rev", Data.str(rev, "rev"), "kind", Data.str(p, "kind"), "page", p.get("page") == null ? 0L : Data.lng(p, "page"), "region", Data.str(p, "region") == null ? "" : Data.str(p, "region"),
                "text", Data.str(p, "text"), "by", by.username(), "at", clock.instant().toString(), "status", "OPEN"));
        return log(d.put("markups", ms), "MARKUP", by, "Markup " + no + " on revision " + Data.str(rev, "rev"));
    }

    private Doc resolveMarkup(Doc d, Map<String, Object> p, Principal by) {
        long no = Data.lng(p, "markup");
        List<Map<String, Object>> ms = listOf(d, "markups");
        Map<String, Object> m = ms.stream().filter(x -> Data.lng(x, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no markup " + no + "."));
        if (!"OPEN".equals(Data.str(m, "status"))) throw new PlatformException.Conflict("Markup " + no + " is already " + Data.str(m, "status") + ".");
        boolean accept = "ACCEPT".equals(Data.str(p, "decision"));
        m.put("status", accept ? "ACCEPTED" : "REJECTED"); m.put("decidedBy", by.username()); m.put("decidedAt", clock.instant().toString()); m.put("resolution", Data.str(p, "comment") == null ? "" : Data.str(p, "comment"));
        return log(d.put("markups", ms), "RESOLVE_MARKUP", by, "Markup " + no + " " + Data.str(m, "status"));
    }

    private Doc release(Doc d, Map<String, Object> p, Principal by) {
        List<Map<String, Object>> revs = listOf(d, "revisions");
        if (revs.isEmpty()) throw new PlatformException.Invalid("The document has no revision to release.");
        Map<String, Object> latest = revs.get(revs.size() - 1);
        if ("EFFECTIVE".equals(Data.str(latest, "status"))) throw new PlatformException.Invalid("Revision " + Data.str(latest, "rev") + " is already the effective revision; add a new revision first.");
        List<String> errors = new ArrayList<>();
        long open = listOf(d, "markups").stream().filter(m -> "OPEN".equals(Data.str(m, "status"))).count();
        if (open > 0 && config.bool(PlmConfigKeys.DOC_BLOCK_OPEN_MARKUPS, null)) errors.add(open + " markup(s) are still open; accept or reject them before release.");
        if (config.bool(PlmConfigKeys.DOC_SEPARATE_SIGNER, null) && by.username().equals(Data.str(latest, "author"))) errors.add("The signer (" + by.username() + ") authored revision " + Data.str(latest, "rev") + "; a different person must sign the release.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String typed = Data.str(p, "signerName") == null ? by.displayName() : Data.str(p, "signerName");
        String dg = signedDigest(d, latest);
        List<Map<String, Object>> sigs = listOf(d, "signatures");
        sigs.add(Data.mapOf("rev", Data.str(latest, "rev"), "meaning", "APPROVED FOR RELEASE", "typedName", typed, "by", by.username(), "displayName", by.displayName(), "requestedBy", d.updatedBy() == null ? "" : d.updatedBy(),
                "at", clock.instant().toString(), "digest", dg, "comment", Data.str(p, "comment") == null ? "" : Data.str(p, "comment"), "kind", "CLICK_TO_SIGN"));
        for (Map<String, Object> r : revs) if ("EFFECTIVE".equals(Data.str(r, "status"))) r.put("status", "SUPERSEDED");
        latest.put("status", "EFFECTIVE");
        return log(d.put("revisions", revs).put("signatures", sigs).put("effectiveRev", Data.str(latest, "rev")).put("releasedAt", clock.instant().toString()), "RELEASE", by, "Revision " + Data.str(latest, "rev") + " released, signed by " + by.username());
    }

    // ---- reads -----------------------------------------------------------------------------------------------------------------------------

    /** The file of a revision (JSON-safe: base64) with an integrity check of the stored bytes against the recorded hash. */
    public Map<String, Object> content(Doc d, String rev) {
        Map<String, Object> r = revision(d, rev);
        Doc blob = store().find(BLOB, Data.str(r, "sha256")).orElseThrow(() -> new PlatformException.NotFound("The stored file of revision " + Data.str(r, "rev") + " is missing."));
        String b64 = Data.str(blob.data(), "content");
        if (!sha(Base64.getDecoder().decode(b64)).equals(Data.str(r, "sha256"))) throw new PlatformException.Conflict("The stored file of revision " + Data.str(r, "rev") + " does not match its recorded hash.");
        return Data.mapOf("document", d.number(), "rev", Data.str(r, "rev"), "fileName", Data.str(r, "fileName"), "format", Data.str(r, "format"), "encoding", "BASE64", "content", b64, "sha256", Data.str(r, "sha256"));
    }

    /** Re-checks every signature: the stored file must still hash to the recorded value and the digest must recompute. */
    public Map<String, Object> verify(Doc d) {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean allValid = true;
        for (Map<String, Object> s : listOf(d, "signatures")) {
            Map<String, Object> r = listOf(d, "revisions").stream().filter(x -> Data.str(s, "rev").equals(Data.str(x, "rev"))).findFirst().orElse(null);
            String why = null;
            if (r == null) why = "revision missing";
            else {
                Doc blob = store().find(BLOB, Data.str(r, "sha256")).orElse(null);
                if (blob == null) why = "stored file missing";
                else if (!sha(Base64.getDecoder().decode(Data.str(blob.data(), "content"))).equals(Data.str(r, "sha256"))) why = "stored file changed";
                else if (!signedDigest(d, r).equals(Data.str(s, "digest"))) why = "signed content differs (title or file)";
            }
            allValid &= why == null;
            out.add(Data.mapOf("rev", Data.str(s, "rev"), "by", Data.str(s, "by"), "at", Data.str(s, "at"), "valid", why == null, "reason", why == null ? "" : why));
        }
        return Data.mapOf("document", d.number(), "signatures", out, "allValid", allValid, "note", "Click-to-sign records bound to a SHA-256 digest; not a qualified electronic signature (approvals A-22, A-26).");
    }

    /** Differences between two revisions: metadata keys and, for text files, line counts. */
    public Map<String, Object> compare(Doc d, String from, String to) {
        Map<String, Object> a = revision(d, from), b = revision(d, to);
        Map<String, Object> ma = map(a.get("metadata")), mb = map(b.get("metadata"));
        Set<String> keys = new LinkedHashSet<>(ma.keySet()); keys.addAll(mb.keySet());
        List<Map<String, Object>> changes = new ArrayList<>();
        for (String k : keys) if (!String.valueOf(ma.get(k)).equals(String.valueOf(mb.get(k)))) changes.add(Data.mapOf("field", k, "from", String.valueOf(ma.get(k)), "to", String.valueOf(mb.get(k))));
        Map<String, Object> out = Data.mapOf("from", Data.str(a, "rev"), "to", Data.str(b, "rev"), "sizeFrom", Data.lng(a, "size"), "sizeTo", Data.lng(b, "size"), "sameContent", Data.str(a, "sha256").equals(Data.str(b, "sha256")), "metadataChanges", changes);
        try {
            List<String> la = lines(d, a), lb = lines(d, b);
            Map<String, Long> ca = new LinkedHashMap<>(), cb = new LinkedHashMap<>();
            la.forEach(x -> ca.merge(x, 1L, Long::sum)); lb.forEach(x -> cb.merge(x, 1L, Long::sum));
            long added = 0, removed = 0;
            for (var e : cb.entrySet()) added += Math.max(0, e.getValue() - ca.getOrDefault(e.getKey(), 0L));
            for (var e : ca.entrySet()) removed += Math.max(0, e.getValue() - cb.getOrDefault(e.getKey(), 0L));
            out.put("linesAdded", added); out.put("linesRemoved", removed);
        } catch (RuntimeException e) { /* binary file: no line statistics */ }
        return out;
    }

    private List<String> lines(Doc d, Map<String, Object> r) {
        if ("PDF".equals(Data.str(r, "format")) || "NATIVE_CAD".equals(Data.str(r, "format"))) throw new IllegalStateException("binary");
        Doc blob = store().find(BLOB, Data.str(r, "sha256")).orElseThrow();
        return List.of(new String(Base64.getDecoder().decode(Data.str(blob.data(), "content")), StandardCharsets.UTF_8).split("\r?\n"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) { return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
}
