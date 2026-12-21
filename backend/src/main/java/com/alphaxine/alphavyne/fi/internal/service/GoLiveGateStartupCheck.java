package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.deploy.DeploymentGuard;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** WP-12 non-dev refusal for the go-live gate (A-812): the rule is {@link DeploymentGuard#goLiveGateViolation}; this class only reads configuration and the company list. */
@Component
public class GoLiveGateStartupCheck implements ApplicationRunner {
    private final ConfigApi config;
    private final LedgerStore store;
    private final java.util.Set<String> profiles;

    public GoLiveGateStartupCheck(ConfigApi config, LedgerStore store, @Value("${spring.profiles.active:}") String profiles) {
        this.config = config;
        this.store = store;
        this.profiles = DeploymentGuard.parseProfiles(profiles);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (DeploymentGuard.isDev(profiles)) return;
        String refusal = DeploymentGuard.goLiveGateViolation(profiles, unguarded());
        if (refusal != null) throw new IllegalStateException(refusal);
    }

    List<String> unguarded() {
        List<String> off = new ArrayList<>();
        List<Company> companies = store.companies();
        if (companies.isEmpty()) { if (!config.bool(FiConfigKeys.GO_LIVE_GATE, "*")) off.add("*"); return off; }
        for (Company c : companies) if (!config.bool(FiConfigKeys.GO_LIVE_GATE, c.code())) off.add(c.code());
        return off;
    }
}
