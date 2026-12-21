package com.alphaxine.alphavyne.app;

import com.alphaxine.alphavyne.fi.api.EventPosting;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.api.ReversalRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@link EventPosting} over Finance's {@link PostingApi}: the request is simulated first (account determination, period, balance); only when the simulation is clean is it posted. Lives in the wiring package so that
 * Materials and Sales depend on the interface only. With no determination rule for an event nothing is posted (A-2230 and the rows after it).
 */
@Component
public class FiEventPosting implements EventPosting {
    private final PostingApi posting;

    public FiEventPosting(PostingApi posting) { this.posting = posting; }

    @Override
    public List<String> problems(PostingRequest request) {
        PostingPreview p;
        try { p = posting.simulate(request); } catch (RuntimeException e) { return List.of(String.valueOf(e.getMessage())); }
        return p.ok() ? List.of() : List.copyOf(p.errors());
    }

    @Override
    public PostingResult post(PostingRequest request) {
        List<String> problems = problems(request);
        if (!problems.isEmpty()) throw new PlatformException.Conflict("Event " + request.businessEvent() + " cannot be posted for company code " + request.companyCode() + ": " + String.join("; ", problems));
        return posting.post(request);
    }

    @Override public PostingResult reverse(ReversalRequest request) { return posting.reverse(request); }
}
