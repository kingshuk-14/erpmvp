package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.cluster.api.ScheduledJob;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Applies the automatic usage decision to lots whose results all passed. Opt-in ("qm-auto-decision" in alphavyne.jobs.names) and a no-op while qm.decision.auto_enabled is off. */
@Component
public class QmAutoDecisionJob implements ScheduledJob {
    private final QualityService quality;
    private final ConfigApi config;

    public QmAutoDecisionJob(QualityService quality, ConfigApi config) { this.quality = quality; this.config = config; }

    @Override public String name() { return "qm-auto-decision"; }

    @Override public Duration interval() { return Duration.ofMinutes(15); }

    @Override public void run() {
        if (!config.bool(com.alphaxine.alphavyne.qm.internal.config.QmConfig.Keys.DECISION_AUTO, null)) return;
        for (String lot : quality.autoDecisionCandidates()) quality.autoDecide(lot, "system");
    }
}
