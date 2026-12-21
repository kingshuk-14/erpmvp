package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;

/** What the close check needs from project settlement (an interface so the close check can reach it lazily, without a construction cycle). */
public interface UnsettledCost {
    /** Posted project cost not yet settled up to the date (all when null). */
    long unsettled(Doc project, LocalDate upTo);
}
