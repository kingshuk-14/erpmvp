package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoCommitmentSource;
import java.util.List;
import org.springframework.stereotype.Component;

/** The commitment source that ships with Controlling: none. The purchasing module can register its own (A-1704); until then availability counts plan and actual only. */
@Component
public class NoCommitments implements CoCommitmentSource {
    @Override public List<Commitment> openFor(String companyCode) { return List.of(); }
}
