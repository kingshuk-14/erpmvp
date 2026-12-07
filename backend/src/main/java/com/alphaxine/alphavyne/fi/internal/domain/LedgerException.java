package com.alphaxine.alphavyne.fi.internal.domain;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.List;

/** A business-rule violation. Carries every problem found so the UI can show them all at once. */
public class LedgerException extends PlatformException {
    public LedgerException(List<String> errors) {
        super(422, errors);
    }

    public LedgerException(String error) { this(List.of(error)); }
}
