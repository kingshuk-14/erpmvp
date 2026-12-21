package com.alphaxine.alphavyne.platform.masterdata.api;

/**
 * Public, read-only access to the platform's tax-ID structure check (WP-10) for other modules. The state codes and PAN holder letters are CONFIGURATION (approval A-785); this proves a string is well
 * formed, never that a registration exists.
 */
public interface TaxIdValidator {
    /**
     * Null when {@code pan} is a well-formed PAN whose 4th character is a configured holder letter; otherwise the reason. Fails closed: with no holder letters configured nothing is valid. Case is not folded.
     */
    String panProblem(String pan);
}
