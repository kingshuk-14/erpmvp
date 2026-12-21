package com.alphaxine.alphavyne.fi.api;

/**
 * The only way business modules put money into the ledger (ARCHITECTURE section 3.3). Modules never write GL lines.
 *
 * <p>{@link #post} and {@link #reverse} must run inside the caller's transaction (they require one): the FI document, its
 * open items, the source-document register and the document-flow links commit or roll back together with the caller's own
 * business document. If account determination or validation fails, a 422 {@code PlatformException} is thrown with every
 * problem found and nothing has been written; because it propagates through the transactional boundary the caller's
 * transaction is marked rollback-only even if the caller catches the exception.
 *
 * <p>Posting takes the company's ledger lock until the caller's transaction ends: call it late in the business transaction
 * (after validation, just before returning) to keep the lock window short.
 */
public interface PostingApi {
    PostingResult post(PostingRequest request);

    PostingResult reverse(ReversalRequest request);

    /** Runs determination and validation exactly like {@link #post} but writes nothing. Never throws for business problems. */
    PostingPreview simulate(PostingRequest request);

    /**
     * Posts ONE balanced opening-balance document (entry type MIGRATION, number prefix MG) with explicitly named accounts, for data migration at cut-over.
     * This is the single exception to "business modules never name GL accounts": there is no business event behind an opening balance, only the
     * legacy ledger's balances. Lines on AP / AR reconciliation accounts must carry the business partner and create the open items. The document
     * is recorded in the source-document register under {@code sourceModule:sourceType:sourceId} (posted at most once) and can be reversed with
     * {@link #reverse} by the same module. Same transaction rules as {@link #post}.
     */
    PostingResult postOpening(OpeningBalanceRequest request);
}
