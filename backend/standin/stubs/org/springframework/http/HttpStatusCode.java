package org.springframework.http;

/** Stand-in for the real interface (value(), is4xxClientError()...). HttpStatus does not implement it here; the real enum does. */
public interface HttpStatusCode {
    int value();
}
