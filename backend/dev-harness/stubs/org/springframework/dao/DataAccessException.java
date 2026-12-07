package org.springframework.dao;

public class DataAccessException extends RuntimeException {
    public DataAccessException(String m) { super(m); }
    public Throwable getMostSpecificCause() { return this; }
}
