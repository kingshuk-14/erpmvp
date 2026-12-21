package com.alphaxine.alphavyne.platform.ops.api;

/**
 * The application log with severity and object (PLATFORM-065, SAP SLG1): a module records something an administrator or support should be able to read in the Admin Console without
 * access to the log aggregation (a failed import row batch, a skipped notification, a rejected webhook). Off until ops.log.enabled; never throws; never put personal data in the message.
 */
public interface AppLog {
    enum Level { INFO, WARN, ERROR }

    /** @param source the module or job, e.g. notify; @param object what it is about, e.g. NOTIFY_RULE R-1 (may be null) */
    void log(Level level, String source, String object, String message);
}
