package jakarta.servlet.http;
public interface HttpServletRequest extends jakarta.servlet.ServletRequest {
    String getHeader(String name);
    default String getRequestURI() { return ""; }
    default String getMethod() { return "GET"; }
}
