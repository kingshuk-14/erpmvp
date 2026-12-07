package com.alphaxine.alphavyne.platform.migration.api;

import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.Optional;

/** What the framework gives an importer for the duration of one validate, commit or rollback call. */
public interface ImportContext {
    /** The person running the import: importers call the owning module as this user, so that module's own permissions and org scopes apply. */
    Principal user();

    long batchId();

    /** True while validating (writing is forbidden). */
    boolean dryRun();

    /**
     * The key a legacy identifier was imported under by an earlier committed row of another importer (or of this one),
     * for example resolve("BUSINESS_PARTNER", "CUST-0042") returns the new partner number. Empty if never imported.
     */
    Optional<String> resolve(String importer, String legacyKey);
}
