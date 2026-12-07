package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberRange;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberRangeStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Mirrors numbering.next_number(): serialised, gapless, errors for missing / inactive / exhausted. Seeds the same defaults as the migration. */
public class InMemoryNumberRangeStore implements NumberRangeStore {
    private final List<NumberRange> ranges = new ArrayList<>();
    private long seq = 0;

    public InMemoryNumberRangeStore() {
        insert(new NumberRange(0, "BUSINESS_PARTNER", "*", 0, "BP", 8, 1, 99999999, true, "seed", 0));
        insert(new NumberRange(0, "MATERIAL", "*", 0, "MAT", 8, 1, 99999999, true, "seed", 0));
    }

    @Override public synchronized List<NumberRange> list() { return new ArrayList<>(ranges); }
    @Override public synchronized Optional<NumberRange> find(long id) { return ranges.stream().filter(r -> r.id() == id).findFirst(); }
    @Override public synchronized NumberRange insert(NumberRange r) {
        NumberRange n = new NumberRange(++seq, r.objectKey(), r.scope(), r.fiscalYear(), r.prefix(), r.padLength(), r.nextValue(), r.maxValue(), r.active(), r.description(), 0);
        ranges.add(n);
        return n;
    }
    @Override public synchronized boolean update(NumberRange r) {
        for (int i = 0; i < ranges.size(); i++) {
            NumberRange c = ranges.get(i);
            if (c.id() != r.id()) continue;
            if (c.version() != r.version()) return false;
            ranges.set(i, new NumberRange(c.id(), c.objectKey(), c.scope(), c.fiscalYear(), r.prefix(), r.padLength(), r.nextValue(), r.maxValue(), r.active(), r.description(), c.version() + 1));
            return true;
        }
        return false;
    }
    @Override public synchronized String next(String objectKey, String scope, int fy) {
        for (int i = 0; i < ranges.size(); i++) {
            NumberRange c = ranges.get(i);
            if (!c.objectKey().equals(objectKey) || !c.scope().equals(scope) || c.fiscalYear() != fy) continue;
            if (!c.active()) throw new PlatformException.Invalid("Number range " + objectKey + " / " + scope + " / " + fy + " is inactive");
            if (c.nextValue() > c.maxValue()) throw new PlatformException.Invalid("Number range " + objectKey + " / " + scope + " / " + fy + " is exhausted");
            ranges.set(i, new NumberRange(c.id(), c.objectKey(), c.scope(), c.fiscalYear(), c.prefix(), c.padLength(), c.nextValue() + 1, c.maxValue(), true, c.description(), c.version() + 1));
            return c.format(c.nextValue());
        }
        throw new PlatformException.Invalid("No number range configured for " + objectKey + " / " + scope + " / " + fy);
    }
}
