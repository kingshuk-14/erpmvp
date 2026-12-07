package com.alphaxine.alphavyne.mm.api;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;

/** A rule checked when a purchase order is released (vendor standing, for instance). Throws a conflict to refuse the release; returns warnings that are recorded on the order. */
public interface PoReleaseGuard {
    List<String> check(Doc po);
}
