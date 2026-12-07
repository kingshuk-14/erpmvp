package com.alphaxine.alphavyne.platform.migration.api;

/** What "roll back a batch" means for an importer. */
public enum RollbackSupport {
    /** The module does not allow it (posted or referenced data is immutable); correct with the module's own corrections. */
    NONE,
    /** The created master data is switched off (never deleted); its numbers stay used. */
    DEACTIVATE,
    /** The posted FI documents are reversed (counter-postings); the originals stay in the ledger. */
    REVERSE
}
