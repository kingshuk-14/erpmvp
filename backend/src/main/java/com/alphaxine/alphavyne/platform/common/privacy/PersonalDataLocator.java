package com.alphaxine.alphavyne.platform.common.privacy;

import java.util.List;

/**
 * Where personal data of one person sits in a module (data-subject access and erasure requests, DPDP). A module contributes one bean per store; the privacy service asks every locator.
 * {@link #find} reads only (counts and a short description, never full documents); {@link #erase} is called only when the erasure switch is on, for locators that say they can.
 */
public interface PersonalDataLocator {
    /** One place that holds data about the person. {@code items} is how many rows; {@code summary} says what they are (no personal values). */
    record Hit(String locator, String store, String description, long items, boolean erasable) {}

    String code();

    /** @param subject the login (username) or e-mail address of the person */
    List<Hit> find(String subject);

    /** Deletes or anonymises what {@link #find} reported as erasable; returns the number of rows. Default: nothing is erasable. */
    default long erase(String subject) { return 0; }
}
