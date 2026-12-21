package com.alphaxine.alphavyne.platform.privacy.api;

/** Legal holds (PLATFORM-072): while a hold covers a person, erasure and anonymisation of their data are refused by every module that asks. */
public interface LegalHolds {
    /** True when an active hold names this subject (login, e-mail or employee number, case-insensitive) or covers everyone. */
    boolean isHeld(String subject);

    /** The refusal text for a held subject, or null when there is no hold. */
    String refusal(String subject);
}
