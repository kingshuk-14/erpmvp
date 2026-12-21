package com.alphaxine.alphavyne.fi.api;

import java.util.List;

/**
 * Posting of the commercial business events that need account determination which the owner has to configure (return to vendor, free receipt, scrap, revaluation, landed cost, down payment, dunning fee, intercompany billing ...).
 * It FAILS CLOSED: an event that Finance does not know, or for which an account key has no determination rule for the company, is refused with a message that names what is missing, and nothing is posted.
 * No module names an account. Same transaction rules as {@link PostingApi#post}. The Finance wiring (app.FiEventPosting) checks with {@link PostingApi#simulate} first, so a refusal never leaves a partial document.
 */
public interface EventPosting {
    /** What stops this request from posting now (event unknown, account determination missing, period closed ...). Empty = it can be posted. Never throws for business problems. */
    List<String> problems(PostingRequest request);

    /** Posts when {@link #problems} is empty, else throws a Conflict that lists the problems. */
    PostingResult post(PostingRequest request);

    PostingResult reverse(ReversalRequest request);
}
