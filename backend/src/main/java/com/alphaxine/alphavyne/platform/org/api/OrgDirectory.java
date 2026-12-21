package com.alphaxine.alphavyne.platform.org.api;

import java.util.Optional;

/** Org structure lookups for other modules (they store the codes, never copies). */
public interface OrgDirectory {
    boolean companyCodeExists(String code);

    /** Local currency of an active company code. */
    Optional<String> companyCurrency(String code);

    boolean plantExists(String code);

    /** True if the active cost centre exists. Test doubles that do not model cost centres accept any code. */
    default boolean costCentreExists(String code) { return true; }

    /** True if the active profit centre of the organisation structure exists (wave A2 ledger dimensions). Test doubles that do not model profit centres accept any code. */
    default boolean profitCentreExists(String code) { return true; }
}
