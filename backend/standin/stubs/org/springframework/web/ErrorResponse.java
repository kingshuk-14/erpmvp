package org.springframework.web;

import org.springframework.http.HttpStatusCode;

/** Stand-in for org.springframework.web.ErrorResponse, which every Spring MVC exception that maps to an HTTP status implements (Spring 6). */
public interface ErrorResponse {
    HttpStatusCode getStatusCode();
    org.springframework.http.ProblemDetail getBody();   // abstract in the real interface too
}
