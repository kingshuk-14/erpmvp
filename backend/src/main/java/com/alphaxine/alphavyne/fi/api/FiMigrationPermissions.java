package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Migration reconciliation (WP-15): running it, reading it, and the controller's sign-off are three different permissions; the person who ran a reconciliation can never sign it off. */
@Component
public class FiMigrationPermissions implements PermissionProvider {
    public static final String RECON_READ = "fi.migration_recon.read", RECON_RUN = "fi.migration_recon.run", RECON_SIGNOFF = "fi.migration_recon.signoff",
            RECON_SIGNOFF_DIFFERENCE = "fi.migration_recon.signoff_difference", ASSET_OPENING_IMPORT = "fi.assetopening.import";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(RECON_READ, "View data-migration reconciliation reports and the sign-off record"),
                new PermissionDef(RECON_RUN, "Run a data-migration reconciliation (legacy trial balance, AR / AP control totals and asset register against the ledger)"),
                new PermissionDef(RECON_SIGNOFF, "Sign off a data-migration reconciliation as controller (never your own run)"),
                new PermissionDef(RECON_SIGNOFF_DIFFERENCE, "Second, separately permissioned signer of a reconciliation run that has differences (A-812): signs the written explanation in addition to the normal signer"),
                new PermissionDef(ASSET_OPENING_IMPORT, "Data migration: load the fixed-asset opening register and its opening journal from a CSV (also needs migration.import.*)"));
    }
}
