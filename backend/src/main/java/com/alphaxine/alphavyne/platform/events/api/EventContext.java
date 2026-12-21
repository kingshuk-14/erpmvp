package com.alphaxine.alphavyne.platform.events.api;

/** The id of the outbox event being delivered to a subscriber right now (null outside a delivery). Lets a subscriber that forwards events keep one stable id per event across retries. */
public final class EventContext {
    private static final ThreadLocal<String> ID = new ThreadLocal<>();
    private EventContext() {}
    public static String eventId() { return ID.get(); }
    public static void set(String id) { if (id == null) ID.remove(); else ID.set(id); }
}
