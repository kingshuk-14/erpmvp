package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import org.springframework.stereotype.Component;

/**
 * Production gate (A-812). Config fi.migration.go_live_gate (per company code or '*', default off). When on, the company needs a SIGNED_OFF reconciliation run that either has no
 * differences or carries a second signature from a different person holding fi.migration_recon.signoff_difference. There is no single-person exception and no override.
 * A configuration or store failure propagates as an error: the posting is refused, never waved through.
 */
@Component
public class ConfigGoLiveGate implements GoLiveGate {
    private final ConfigApi config;
    private final MigrationReconStore recon;

    public ConfigGoLiveGate(ConfigApi config, MigrationReconStore recon) {
        this.config = config;
        this.recon = recon;
    }

    @Override
    public void require(String companyCode) {
        if (!config.bool(FiConfigKeys.GO_LIVE_GATE, companyCode)) return;
        boolean ok = recon.currentSignOff(companyCode)
                .filter(r -> r.differences() == 0 || recon.second(r.id()).isPresent())
                .isPresent();
        if (!ok) throw new LedgerException("Company code " + companyCode + " is not live: the opening-balance reconciliation has not been signed off"
                + " (a run with differences also needs a second signer). Run and sign off the migration reconciliation first (Data migration > Reconciliation).");
    }
}
