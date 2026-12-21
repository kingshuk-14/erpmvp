package com.alphaxine.alphavyne.platform.mail.internal;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict address handling. No CR, LF, quotes, angle brackets or commas inside an address, so a value can never inject a header or a recipient. ASCII addresses only. */
final class MailAddress {
    static final Pattern ADDR = Pattern.compile("[A-Za-z0-9._%+'\\-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9\\-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9\\-]{0,61}[A-Za-z0-9])?)+");
    private static final Pattern IDENTITY = Pattern.compile("^\\s*(?:\"?([^\"<>\\r\\n,;]*?)\"?\\s*)?<([^<>\\s]+)>\\s*$");

    /** A parsed sender identity: display name (may be empty) and address. */
    record Identity(String name, String address) {
        String display() { return name.isEmpty() ? address : name + " <" + address + ">"; }
    }

    private MailAddress() {}

    static boolean valid(String a) { return a != null && a.length() <= 254 && !a.contains("..") && ADDR.matcher(a).matches(); }

    /** A-800: a reply-to must reach a person. Local parts that start with no-reply, noreply or donotreply (any of - _ . between the words) are refused. */
    static boolean noReply(String a) {
        if (a == null || !a.contains("@")) return false;
        String local = a.substring(0, a.indexOf('@')).toLowerCase(java.util.Locale.ROOT).replaceAll("[-_.]", "");
        return local.startsWith("noreply") || local.startsWith("donotreply");
    }

    /** A-800: the shipped sender placeholders use the reserved TLD .invalid, which can never be a real mail domain, so a mailbox nobody configured fails closed. */
    static boolean placeholderDomain(String a) { return a != null && a.contains("@") && domain(a).endsWith(".invalid"); }

    static String domain(String a) { return a.substring(a.indexOf('@') + 1).toLowerCase(java.util.Locale.ROOT); }

    /** "Name <a@b.c>" or "a@b.c". */
    static Optional<Identity> identity(String s) {
        if (s == null || s.isBlank()) return Optional.empty();
        String t = s.trim();
        if (valid(t)) return Optional.of(new Identity("", t));
        Matcher m = IDENTITY.matcher(t);
        if (m.matches() && valid(m.group(2))) return Optional.of(new Identity(m.group(1) == null ? "" : m.group(1).trim(), m.group(2)));
        return Optional.empty();
    }
}
