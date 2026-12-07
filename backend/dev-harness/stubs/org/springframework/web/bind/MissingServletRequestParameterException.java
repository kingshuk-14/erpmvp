package org.springframework.web.bind;

public class MissingServletRequestParameterException extends Exception {
    public MissingServletRequestParameterException(String m) { super(m); }
}
