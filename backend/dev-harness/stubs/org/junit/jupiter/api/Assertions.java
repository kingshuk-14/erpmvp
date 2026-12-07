package org.junit.jupiter.api;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.junit.jupiter.api.function.Executable;

/**
 * Harness stand-in for org.junit.jupiter.api.Assertions (see dev-harness/README.txt). It declares the SAME overload set as
 * JUnit 5.10 (every primitive and boxed combination, message and Supplier forms, delta forms) so that javac reports the same "reference to assertEquals
 * is ambiguous" errors the real library would. Bodies are minimal; only the signatures matter for that.
 */
public final class Assertions {
    private Assertions() {}
    private static String msg(String m, String d) { return (m == null || m.isEmpty() ? "" : m + " ==> ") + d; }
    private static String msg(Supplier<String> m, String d) { return msg(m == null ? null : m.get(), d); }
    private static AssertionError err(String m, Object e, Object a) { return new AssertionError(msg(m, "expected: <" + e + "> but was: <" + a + ">")); }

    public static <V> V fail() { throw new AssertionError(); }
    public static <V> V fail(String m) { throw new AssertionError(m); }
    public static <V> V fail(String m, Throwable t) { throw new AssertionError(m, t); }
    public static <V> V fail(Throwable t) { throw new AssertionError(t); }
    public static <V> V fail(Supplier<String> m) { throw new AssertionError(m == null ? null : m.get()); }

    public static void assertTrue(boolean c) { assertTrue(c, (String) null); }
    public static void assertTrue(boolean c, String m) { if (!c) throw new AssertionError(msg(m, "expected: <true> but was: <false>")); }
    public static void assertTrue(boolean c, Supplier<String> m) { assertTrue(c, m == null ? null : m.get()); }
    public static void assertTrue(BooleanSupplier c) { assertTrue(c.getAsBoolean(), (String) null); }
    public static void assertTrue(BooleanSupplier c, String m) { assertTrue(c.getAsBoolean(), m); }
    public static void assertTrue(BooleanSupplier c, Supplier<String> m) { assertTrue(c.getAsBoolean(), m); }
    public static void assertFalse(boolean c) { assertFalse(c, (String) null); }
    public static void assertFalse(boolean c, String m) { if (c) throw new AssertionError(msg(m, "expected: <false> but was: <true>")); }
    public static void assertFalse(boolean c, Supplier<String> m) { assertFalse(c, m == null ? null : m.get()); }
    public static void assertFalse(BooleanSupplier c) { assertFalse(c.getAsBoolean(), (String) null); }
    public static void assertFalse(BooleanSupplier c, String m) { assertFalse(c.getAsBoolean(), m); }
    public static void assertFalse(BooleanSupplier c, Supplier<String> m) { assertFalse(c.getAsBoolean(), m); }

    public static void assertNull(Object o) { assertNull(o, (String) null); }
    public static void assertNull(Object o, String m) { if (o != null) throw err(m, null, o); }
    public static void assertNull(Object o, Supplier<String> m) { assertNull(o, m == null ? null : m.get()); }
    public static void assertNotNull(Object o) { assertNotNull(o, (String) null); }
    public static void assertNotNull(Object o, String m) { if (o == null) throw new AssertionError(msg(m, "expected: not <null>")); }
    public static void assertNotNull(Object o, Supplier<String> m) { assertNotNull(o, m == null ? null : m.get()); }
    public static void assertSame(Object e, Object a) { assertSame(e, a, (String) null); }
    public static void assertSame(Object e, Object a, String m) { if (e != a) throw err(m, e, a); }
    public static void assertSame(Object e, Object a, Supplier<String> m) { assertSame(e, a, m == null ? null : m.get()); }
    public static void assertNotSame(Object e, Object a) { assertNotSame(e, a, (String) null); }
    public static void assertNotSame(Object e, Object a, String m) { if (e == a) throw new AssertionError(msg(m, "expected: not same")); }
    public static void assertNotSame(Object e, Object a, Supplier<String> m) { assertNotSame(e, a, m == null ? null : m.get()); }

    public static void assertEquals(Object e, Object a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Object e, Object a, String m) { if (!Objects.equals(e, a)) throw err(m, e, a); }
    public static void assertEquals(Object e, Object a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Object u, Object a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Object u, Object a, String m) { if (Objects.equals(u, a)) throw new AssertionError(msg(m, "expected: not equal but was: <" + a + ">")); }
    public static void assertNotEquals(Object u, Object a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }

    public static void assertEquals(byte e, byte a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(byte e, byte a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(byte e, byte a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(byte e, Byte a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(byte e, Byte a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(byte e, Byte a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Byte e, byte a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Byte e, byte a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Byte e, byte a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Byte e, Byte a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Byte e, Byte a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Byte e, Byte a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(byte u, byte a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(byte u, byte a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(byte u, byte a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(byte u, Byte a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(byte u, Byte a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(byte u, Byte a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Byte u, byte a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Byte u, byte a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Byte u, byte a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Byte u, Byte a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Byte u, Byte a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Byte u, Byte a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(short e, short a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(short e, short a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(short e, short a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(short e, Short a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(short e, Short a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(short e, Short a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Short e, short a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Short e, short a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Short e, short a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Short e, Short a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Short e, Short a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Short e, Short a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(short u, short a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(short u, short a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(short u, short a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(short u, Short a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(short u, Short a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(short u, Short a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Short u, short a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Short u, short a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Short u, short a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Short u, Short a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Short u, Short a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Short u, Short a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(int e, int a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(int e, int a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(int e, int a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(int e, Integer a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(int e, Integer a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(int e, Integer a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Integer e, int a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Integer e, int a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Integer e, int a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Integer e, Integer a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Integer e, Integer a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Integer e, Integer a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(int u, int a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(int u, int a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(int u, int a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(int u, Integer a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(int u, Integer a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(int u, Integer a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Integer u, int a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Integer u, int a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Integer u, int a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Integer u, Integer a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Integer u, Integer a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Integer u, Integer a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(long e, long a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(long e, long a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(long e, long a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(long e, Long a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(long e, Long a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(long e, Long a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Long e, long a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Long e, long a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Long e, long a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Long e, Long a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Long e, Long a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Long e, Long a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(long u, long a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(long u, long a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(long u, long a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(long u, Long a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(long u, Long a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(long u, Long a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Long u, long a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Long u, long a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Long u, long a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Long u, Long a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Long u, Long a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Long u, Long a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(float e, float a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(float e, float a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(float e, float a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(float e, Float a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(float e, Float a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(float e, Float a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Float e, float a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Float e, float a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Float e, float a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Float e, Float a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Float e, Float a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Float e, Float a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(float u, float a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(float u, float a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(float u, float a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(float u, Float a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(float u, Float a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(float u, Float a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Float u, float a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Float u, float a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Float u, float a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Float u, Float a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Float u, Float a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Float u, Float a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(double e, double a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(double e, double a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(double e, double a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(double e, Double a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(double e, Double a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(double e, Double a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Double e, double a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Double e, double a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Double e, double a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Double e, Double a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Double e, Double a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Double e, Double a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(double u, double a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(double u, double a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(double u, double a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(double u, Double a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(double u, Double a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(double u, Double a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Double u, double a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Double u, double a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Double u, double a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Double u, Double a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Double u, Double a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Double u, Double a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(char e, char a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(char e, char a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(char e, char a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(char e, Character a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(char e, Character a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(char e, Character a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Character e, char a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Character e, char a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Character e, char a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertEquals(Character e, Character a) { assertEquals(e, a, (String) null); }
    public static void assertEquals(Character e, Character a, String m) { if (!Objects.equals((Object) e, (Object) a)) throw err(m, e, a); }
    public static void assertEquals(Character e, Character a, Supplier<String> m) { assertEquals(e, a, m == null ? null : m.get()); }
    public static void assertNotEquals(char u, char a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(char u, char a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(char u, char a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(char u, Character a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(char u, Character a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(char u, Character a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Character u, char a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Character u, char a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Character u, char a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertNotEquals(Character u, Character a) { assertNotEquals(u, a, (String) null); }
    public static void assertNotEquals(Character u, Character a, String m) { if (Objects.equals((Object) u, (Object) a)) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Character u, Character a, Supplier<String> m) { assertNotEquals(u, a, m == null ? null : m.get()); }
    public static void assertEquals(float e, float a, float d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(float e, float a, float d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(float e, float a, float d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(float e, Float a, float d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(float e, Float a, float d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(float e, Float a, float d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(Float e, float a, float d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(Float e, float a, float d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(Float e, float a, float d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(Float e, Float a, float d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(Float e, Float a, float d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(Float e, Float a, float d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(float u, float a, float d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(float u, float a, float d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(float u, float a, float d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(float u, Float a, float d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(float u, Float a, float d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(float u, Float a, float d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(Float u, float a, float d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(Float u, float a, float d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Float u, float a, float d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(Float u, Float a, float d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(Float u, Float a, float d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Float u, Float a, float d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertEquals(double e, double a, double d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(double e, double a, double d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(double e, double a, double d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(double e, Double a, double d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(double e, Double a, double d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(double e, Double a, double d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(Double e, double a, double d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(Double e, double a, double d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(Double e, double a, double d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertEquals(Double e, Double a, double d) { assertEquals(e, a, d, (String) null); }
    public static void assertEquals(Double e, Double a, double d, String m) { if (Math.abs(e - a) > d) throw err(m, e, a); }
    public static void assertEquals(Double e, Double a, double d, Supplier<String> m) { assertEquals(e, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(double u, double a, double d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(double u, double a, double d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(double u, double a, double d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(double u, Double a, double d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(double u, Double a, double d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(double u, Double a, double d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(Double u, double a, double d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(Double u, double a, double d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Double u, double a, double d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }
    public static void assertNotEquals(Double u, Double a, double d) { assertNotEquals(u, a, d, (String) null); }
    public static void assertNotEquals(Double u, Double a, double d, String m) { if (Math.abs(u - a) <= d) throw new AssertionError(msg(m, "expected: not equal")); }
    public static void assertNotEquals(Double u, Double a, double d, Supplier<String> m) { assertNotEquals(u, a, d, m == null ? null : m.get()); }

    public static void assertArrayEquals(Object[] e, Object[] a) { if (!java.util.Arrays.deepEquals(e, a)) throw err(null, java.util.Arrays.deepToString(e), java.util.Arrays.deepToString(a)); }
    public static void assertArrayEquals(byte[] e, byte[] a) { if (!java.util.Arrays.equals(e, a)) throw err(null, java.util.Arrays.toString(e), java.util.Arrays.toString(a)); }
    public static void assertArrayEquals(int[] e, int[] a) { if (!java.util.Arrays.equals(e, a)) throw err(null, java.util.Arrays.toString(e), java.util.Arrays.toString(a)); }
    public static void assertArrayEquals(long[] e, long[] a) { if (!java.util.Arrays.equals(e, a)) throw err(null, java.util.Arrays.toString(e), java.util.Arrays.toString(a)); }
    public static void assertIterableEquals(Iterable<?> e, Iterable<?> a) {
        java.util.Iterator<?> i = e.iterator(), j = a.iterator();
        while (i.hasNext() && j.hasNext()) if (!Objects.equals(i.next(), j.next())) throw err(null, e, a);
        if (i.hasNext() || j.hasNext()) throw err(null, e, a);
    }
    public static void assertAll(Executable... es) { for (Executable e : es) try { e.execute(); } catch (Throwable t) { throw new AssertionError(t); } }
    public static <T> T assertInstanceOf(Class<T> type, Object o) { if (!type.isInstance(o)) throw err(null, type, o); return type.cast(o); }

    public static <T extends Throwable> T assertThrows(Class<T> type, Executable e) { return assertThrows(type, e, (String) null); }
    public static <T extends Throwable> T assertThrows(Class<T> type, Executable e, String message) {
        try { e.execute(); } catch (Throwable t) {
            if (type.isInstance(t)) return type.cast(t);
            throw new AssertionError(msg(message, "Unexpected exception type thrown, expected: <" + type.getName() + "> but was: <" + t + ">"), t);
        }
        throw new AssertionError(msg(message, "Expected " + type.getName() + " to be thrown, but nothing was thrown."));
    }
    public static <T extends Throwable> T assertThrows(Class<T> type, Executable e, Supplier<String> m) { return assertThrows(type, e, m == null ? null : m.get()); }
    public static <T extends Throwable> T assertThrowsExactly(Class<T> type, Executable e) {
        T t = assertThrows(type, e);
        if (t.getClass() != type) throw err(null, type, t.getClass());
        return t;
    }
    public static void assertDoesNotThrow(Executable e) { try { e.execute(); } catch (Throwable t) { throw new AssertionError("Unexpected exception thrown: " + t, t); } }
    public static <T> T assertDoesNotThrow(org.junit.jupiter.api.function.ThrowingSupplier<T> s) { try { return s.get(); } catch (Throwable t) { throw new AssertionError("Unexpected exception thrown: " + t, t); } }
}

