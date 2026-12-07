package com.alphaxine.alphavyne.plm.api;

import java.util.List;

/**
 * Seam for generative-design suggestions (PLM-009): given a design brief (objective, design space, load cases, constraints) a provider proposes concepts for an engineer to review. A real
 * provider would call a topology-optimisation or generative service; the shipped {@code STUB} returns template concepts for the stated objective and runs no solver. Suggestions are only
 * proposals: accepting one changes no design and releases nothing. {@link #external()} providers are refused unless allowed (config {@code plm.ai.allow_external}, approval A-224).
 */
public interface GenerativeDesignProvider {
    String id();

    boolean external();

    List<Suggestion> suggest(Brief brief);

    record Brief(String title, String objective, String designSpace, String loadCases, String constraints, long massTargetPct, String material) {}

    /** estimatedMassChangePct is null when the provider did not compute one (the stub never does). */
    record Suggestion(String title, String description, String method, Integer estimatedMassChangePct, int confidenceBp, String caveat) {}
}
