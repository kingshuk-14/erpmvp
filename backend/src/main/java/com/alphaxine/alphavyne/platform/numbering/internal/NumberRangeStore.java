package com.alphaxine.alphavyne.platform.numbering.internal;

import java.util.List;
import java.util.Optional;

public interface NumberRangeStore {
    List<NumberRange> list();

    Optional<NumberRange> find(long id);

    NumberRange insert(NumberRange r);

    /** Optimistic update on (id, version); returns false if the version is stale. */
    boolean update(NumberRange r);

    /**
     * Takes the next number from the range in the current transaction. Must serialise concurrent callers and
     * throw {@link com.alphaxine.alphavyne.platform.common.PlatformException} (422) for missing / inactive / exhausted ranges.
     */
    String next(String objectKey, String scope, int fiscalYear);
}
