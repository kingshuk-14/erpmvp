package org.springframework.http;

public class ProblemDetail {
    private final int status;
    private ProblemDetail(int status) { this.status = status; }
    public static ProblemDetail forStatus(HttpStatusCode status) { return new ProblemDetail(status.value()); }
    public int getStatus() { return status; }
}
