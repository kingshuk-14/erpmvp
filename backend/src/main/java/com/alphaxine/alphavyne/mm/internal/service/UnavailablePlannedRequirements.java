package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.PlannedRequirements;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fail-closed default of {@link PlannedRequirements}: nothing is planned until production planning supplies an implementation. */
@Component
public class UnavailablePlannedRequirements implements PlannedRequirements {
    @Override public boolean available() { return false; }
    @Override public List<Planned> open(String plant) { return List.of(); }
}
