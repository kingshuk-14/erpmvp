package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.BomExtractionProvider;
import com.alphaxine.alphavyne.plm.api.BomExtractionProvider.Candidate;
import com.alphaxine.alphavyne.plm.api.GenerativeDesignProvider;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * AI-assisted BOM extraction and generative-design hooks (PLM-009). Extraction: the deterministic reader ({@link ModelStructure}) takes the product structure out of a STEP, glTF or OBJ
 * revision; the configured provider (config {@code plm.ai.provider}; STUB by default, NONE skips it) refines names, quantities and confidence; candidates whose identifier is an existing
 * material are matched. The result is only ever a DRAFT extraction a person reviews (maps components to materials, corrects quantities) before a draft EBOM is created. Generative design:
 * a brief goes to the provider and its concepts come back as suggestions a person accepts or rejects. External providers are refused unless {@code plm.ai.allow_external} is on (default off).
 */
@Service
public class BomExtractionService {
    public record Extraction(String format, String fileName, String sha256, String provider, String modelNote, List<Map<String, Object>> lines, List<String> notes) {}

    private final DocumentControlService documents;
    private final MasterDataDirectory master;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<BomExtractionProvider> bomProviders;
    private final List<GenerativeDesignProvider> designProviders;

    public BomExtractionService(DocumentControlService documents, MasterDataDirectory master, ConfigApi config, AuditLog audit, Clock clock, List<BomExtractionProvider> bomProviders, List<GenerativeDesignProvider> designProviders) {
        this.documents = documents; this.master = master; this.config = config; this.audit = audit; this.clock = clock; this.bomProviders = bomProviders; this.designProviders = designProviders;
    }

    private String providerId() { String p = config.string(PlmConfigKeys.AI_PROVIDER, null); return p == null || p.isBlank() ? "STUB" : p.trim(); }

    private void egress(boolean external, String id) {
        if (external && !config.bool(PlmConfigKeys.AI_ALLOW_EXTERNAL, null)) throw new PlatformException.Invalid("Provider " + id + " sends data outside the network and is not allowed: an administrator must enable " + PlmConfigKeys.AI_ALLOW_EXTERNAL + " (approval A-224).");
    }

    public Extraction extract(Doc document, String rev, Principal by) {
        Map<String, Object> content = documents.content(document, rev);
        String format = Data.str(content, "format"), fileName = Data.str(content, "fileName");
        byte[] bytes = java.util.Base64.getDecoder().decode(Data.str(content, "content"));
        ModelStructure.Result read = ModelStructure.read(format, fileName, bytes);
        List<String> notes = new ArrayList<>(read.notes());
        List<Candidate> cands = read.candidates();
        String id = providerId();
        String used = "NONE";
        if (!id.equalsIgnoreCase("NONE")) {
            BomExtractionProvider p = bomProviders.stream().filter(x -> x.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("BOM extraction provider '" + id + "' is not installed (available: " + String.join(", ", bomProviders.stream().map(BomExtractionProvider::id).toList()) + ", NONE)."));
            egress(p.external(), p.id());
            cands = p.refine(format, fileName, cands);
            used = p.id();
        }
        long min = config.number(PlmConfigKeys.AI_MIN_CONFIDENCE_BP, null);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Candidate c : cands) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("partNumber", c.partNumber().isBlank() ? "(unnamed)" : c.partNumber()); l.put("name", c.name()); l.put("parent", c.parent() == null ? "" : c.parent()); l.put("qty", c.qty()); l.put("level", (long) c.level());
            l.put("source", c.source()); l.put("confidenceBp", (long) c.confidenceBp());
            String note = c.note();
            if (!c.partNumber().isBlank() && master.materialExists(c.partNumber())) l.put("material", c.partNumber());
            if (c.confidenceBp() < min) note = (note.isBlank() ? "" : note + "; ") + "below the review threshold";
            l.put("note", note);
            lines.add(l);
        }
        audit.record(AuditEvent.of(by.username(), "plm", "BOM_EXTRACTED", "PLM_DOCUMENT", document.number()).withDetail(format + " revision " + rev + ", " + lines.size() + " candidates, provider " + used));
        return new Extraction(format, fileName, Data.str(content, "sha256"), used, used.equals("STUB") ? "Rule-based stub, not a model" : "", lines, notes);
    }

    // ---- generative design -------------------------------------------------------------------------------------------------------------------

    public Doc generate(Doc d, Principal by) {
        String id = providerId();
        GenerativeDesignProvider p = designProviders.stream().filter(x -> x.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("Generative-design provider '" + id + "' is not installed (available: " + String.join(", ", designProviders.stream().map(GenerativeDesignProvider::id).toList()) + ")."));
        egress(p.external(), p.id());
        var brief = new GenerativeDesignProvider.Brief(Data.str(d.data(), "title"), Data.str(d.data(), "objective"), Data.str(d.data(), "designSpace"), Data.str(d.data(), "loadCases"), Data.str(d.data(), "constraints"),
                d.data().get("massTargetPct") == null ? 0 : Data.lng(d.data(), "massTargetPct"), Data.str(d.data(), "materialNote"));
        List<Map<String, Object>> out = new ArrayList<>();
        long no = 0;
        for (GenerativeDesignProvider.Suggestion s : p.suggest(brief)) {
            out.add(new LinkedHashMap<>(Data.mapOf("no", ++no, "title", s.title(), "description", s.description(), "method", s.method(), "estimatedMassChangePct", s.estimatedMassChangePct() == null ? "" : s.estimatedMassChangePct(),
                    "confidenceBp", (long) s.confidenceBp(), "caveat", s.caveat(), "status", "OPEN")));
        }
        audit.record(AuditEvent.of(by.username(), "plm", "GENDESIGN_GENERATED", "PLM_GENDESIGN", d.number()).withDetail(out.size() + " suggestions from provider " + p.id()));
        return d.put("suggestions", out).put("provider", p.id()).put("generatedAt", clock.instant().toString());
    }

    @SuppressWarnings("unchecked")
    public Doc decide(Doc d, Map<String, Object> p, Principal by) {
        long no = Data.lng(p, "suggestion");
        List<Map<String, Object>> ss = new ArrayList<>();
        if (d.data().get("suggestions") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) ss.add(new LinkedHashMap<>((Map<String, Object>) m));
        Map<String, Object> s = ss.stream().filter(x -> Data.lng(x, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no suggestion " + no + "."));
        if (!"OPEN".equals(Data.str(s, "status"))) throw new PlatformException.Conflict("Suggestion " + no + " is already " + Data.str(s, "status") + ".");
        s.put("status", "ACCEPT".equals(Data.str(p, "decision")) ? "ACCEPTED" : "REJECTED"); s.put("decidedBy", by.username()); s.put("decidedAt", clock.instant().toString()); s.put("comment", Data.str(p, "comment") == null ? "" : Data.str(p, "comment"));
        return d.put("suggestions", ss);
    }

    @SuppressWarnings("unchecked")
    public Doc close(Doc d) {
        long open = 0;
        if (d.data().get("suggestions") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m && "OPEN".equals(String.valueOf(m.get("status")))) open++;
        if (open > 0) throw new PlatformException.Invalid(open + " suggestion(s) have no decision yet; accept or reject each before closing.");
        return d;
    }
}
