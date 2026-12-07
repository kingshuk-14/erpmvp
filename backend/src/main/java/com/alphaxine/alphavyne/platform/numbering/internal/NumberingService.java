package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.Validation;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NumberingService implements NumberingApi {
    static final Pattern OBJECT_KEY = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");
    static final Pattern SCOPE = Pattern.compile("\\*|[A-Z0-9]{2,6}");
    static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9/_-]{0,10}");

    private final NumberRangeStore store;
    private final AuditLog audit;

    public NumberingService(NumberRangeStore store, AuditLog audit) {
        this.store = store;
        this.audit = audit;
    }

    @Override
    @Transactional
    public String next(String objectKey, String scope, int fiscalYear) {
        return store.next(objectKey, scope == null ? "*" : scope, fiscalYear);
    }

    @Override
    @Transactional
    public void ensureRange(String objectKey, String scope, int fiscalYear, String prefix, int padLength, String description) {
        String sc = scope == null || scope.isBlank() ? "*" : scope;
        if (store.list().stream().anyMatch(r -> r.objectKey().equals(objectKey) && r.scope().equals(sc) && r.fiscalYear() == fiscalYear)) return;
        create(new RangeRequest(objectKey, sc, fiscalYear, prefix, padLength, 1L, null, true, description, null), "system");
    }

    public List<NumberRange> list() { return store.list(); }

    public record RangeRequest(String objectKey, String scope, Integer fiscalYear, String prefix, Integer padLength,
                               Long nextValue, Long maxValue, Boolean active, String description, Integer version) {}

    @Transactional
    public NumberRange create(RangeRequest q, String actor) {
        String scope = q.scope() == null || q.scope().isBlank() ? "*" : q.scope().trim();
        int fy = q.fiscalYear() == null ? 0 : q.fiscalYear();
        String prefix = q.prefix() == null ? "" : q.prefix().trim();
        int pad = q.padLength() == null ? 6 : q.padLength();
        long next = q.nextValue() == null ? 1 : q.nextValue();
        long max = q.maxValue() == null ? allNines(pad) : q.maxValue();
        Validation v = Validation.start();
        v.require(q.objectKey() != null && OBJECT_KEY.matcher(q.objectKey()).matches(),
                "Object key must be 2-40 characters: A-Z, 0-9, _ and start with a letter.");
        v.require(SCOPE.matcher(scope).matches(), "Scope must be * or a company code (2-6 characters A-Z, 0-9).");
        v.require(fy == 0 || (fy >= 2000 && fy <= 2100), "Fiscal year must be 0 (not year-dependent) or between 2000 and 2100.");
        v.require(PREFIX.matcher(prefix).matches(), "Prefix may hold up to 10 characters: letters, digits, / _ -");
        v.require(pad >= 1 && pad <= 18, "Width must be between 1 and 18.");
        v.require(next >= 1, "Next value must be at least 1.");
        v.require(max >= next, "Maximum must not be below the next value.");
        v.require(String.valueOf(max).length() <= pad, "Width is too small to hold the maximum value " + max + ".");
        v.check();
        boolean dup = store.list().stream().anyMatch(r -> r.objectKey().equals(q.objectKey()) && r.scope().equals(scope) && r.fiscalYear() == fy);
        if (dup) throw new PlatformException.Conflict("A range for " + q.objectKey() + " / " + scope + " / " + fy + " already exists.");
        NumberRange saved = store.insert(new NumberRange(0, q.objectKey(), scope, fy, prefix, pad, next, max,
                q.active() == null || q.active(), q.description() == null ? "" : q.description().trim(), 0));
        audit.record(AuditEvent.of(actor, "numbering", "RANGE_CREATED", "number_range", String.valueOf(saved.id())).withAfter(snapshot(saved)));
        return saved;
    }

    @Transactional
    public NumberRange update(long id, RangeRequest q, String actor) {
        NumberRange cur = store.find(id).orElseThrow(() -> new PlatformException.NotFound("Number range not found."));
        String prefix = q.prefix() == null ? cur.prefix() : q.prefix().trim();
        int pad = q.padLength() == null ? cur.padLength() : q.padLength();
        long next = q.nextValue() == null ? cur.nextValue() : q.nextValue();
        long max = q.maxValue() == null ? cur.maxValue() : q.maxValue();
        Validation v = Validation.start();
        v.require(PREFIX.matcher(prefix).matches(), "Prefix may hold up to 10 characters: letters, digits, / _ -");
        v.require(pad >= 1 && pad <= 18, "Width must be between 1 and 18.");
        v.require(next >= cur.nextValue(), "The next value can only be raised, never lowered (numbers are never reused).");
        v.require(next <= max + 1, "Maximum must not be more than one below the next value.");
        v.require(String.valueOf(max).length() <= pad, "Width is too small to hold the maximum value " + max + ".");
        boolean used = cur.nextValue() > 1;
        v.require(!used || (prefix.equals(cur.prefix()) && pad == cur.padLength()),
                "Prefix and width cannot change once numbers have been issued from this range.");
        v.check();
        NumberRange n = new NumberRange(cur.id(), cur.objectKey(), cur.scope(), cur.fiscalYear(), prefix, pad, next, max,
                q.active() == null ? cur.active() : q.active(), q.description() == null ? cur.description() : q.description().trim(),
                q.version() == null ? cur.version() : q.version());
        if (!store.update(n)) throw new PlatformException.Conflict("The range was changed by someone else; reload and retry.");
        NumberRange saved = store.find(id).orElseThrow();
        audit.record(AuditEvent.of(actor, "numbering", "RANGE_UPDATED", "number_range", String.valueOf(id))
                .withBefore(snapshot(cur)).withAfter(snapshot(saved)));
        return saved;
    }

    /** Largest number that fits the width: 6 -> 999999. */
    static long allNines(int width) {
        long m = 1;
        for (int i = 0; i < Math.min(Math.max(width, 1), 18); i++) m *= 10;
        return m - 1;
    }

    private static Map<String, Object> snapshot(NumberRange r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("objectKey", r.objectKey()); m.put("scope", r.scope()); m.put("fiscalYear", r.fiscalYear());
        m.put("prefix", r.prefix()); m.put("padLength", r.padLength()); m.put("nextValue", r.nextValue());
        m.put("maxValue", r.maxValue()); m.put("active", r.active());
        return m;
    }
}
