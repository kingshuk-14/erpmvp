package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.plm.api.GenerativeDesignProvider;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Stub generative-design provider (A-224): template concepts for the stated objective. It runs no solver and computes no mass or stress figure, and says so on every suggestion. */
@Component
public class StubGenerativeDesign implements GenerativeDesignProvider {
    private static final String CAVEAT = "Template concept from the stub provider: nothing was computed or simulated. Validate by analysis and test before any use.";

    @Override public String id() { return "STUB"; }
    @Override public boolean external() { return false; }

    @Override
    public List<Suggestion> suggest(Brief b) {
        List<Suggestion> out = new ArrayList<>();
        switch (b.objective()) {
            case "MASS_REDUCTION" -> {
                out.add(new Suggestion("Topology optimisation of the design space", "Run a density-based topology optimisation on the stated design space with the load cases, then rebuild the result as smooth manufacturable geometry.", "TOPOLOGY_OPTIMISATION", null, 4000, CAVEAT));
                out.add(new Suggestion("Pockets and ribs in low-stress regions", "Replace solid low-stress regions by pockets stiffened with ribs; keep wall thickness at or above the minimum of the chosen process.", "FEATURE_PATTERN", null, 3500, CAVEAT));
                if (b.massTargetPct() >= 30) out.add(new Suggestion("Lattice infill (additive manufacturing)", "A lattice or gyroid infill can reach large reductions where an additive process is allowed; check powder removal and inspection access.", "LATTICE", null, 3000, CAVEAT));
            }
            case "STIFFNESS" -> {
                out.add(new Suggestion("Add ribs along the principal load path", "Place ribs or gussets where the load cases give the highest bending moment.", "FEATURE_PATTERN", null, 3800, CAVEAT));
                out.add(new Suggestion("Increase the section depth", "A deeper section raises bending stiffness with the cube of the depth; check the envelope in the design space.", "SECTION_CHANGE", null, 3800, CAVEAT));
            }
            case "COST" -> {
                out.add(new Suggestion("Reduce machined features and tight tolerances", "Review features that force extra set-ups or tight tolerances without a functional need.", "DFM_REVIEW", null, 3500, CAVEAT));
                out.add(new Suggestion("Consolidate parts", "Check whether neighbouring parts of the assembly can be one part for the planned process and volume.", "PART_CONSOLIDATION", null, 3000, CAVEAT));
            }
            default -> out.add(new Suggestion("Thermal path review", "Shorten and widen the heat path between the source and the sink; consider fins or a heat spreader.", "THERMAL", null, 3000, CAVEAT));
        }
        if (b.constraints() != null && !b.constraints().isBlank()) out.add(new Suggestion("Check the stated constraints first", "The brief lists constraints (" + abbreviate(b.constraints()) + "); each concept must be checked against them before it is pursued.", "CHECKLIST", null, 5000, CAVEAT));
        return out;
    }

    private static String abbreviate(String s) { String t = s.trim().replaceAll("\\s+", " "); return t.length() > 80 ? t.substring(0, 77) + "..." : t; }
}
