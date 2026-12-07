package jakarta.servlet.http;
public interface HttpServletResponse extends jakarta.servlet.ServletResponse {
    default void setStatus(int status) {}
    default void setHeader(String name, String value) {}
    default void setContentType(String type) {}
    default void setCharacterEncoding(String enc) {}
    default java.io.PrintWriter getWriter() throws java.io.IOException { return new java.io.PrintWriter(java.io.Writer.nullWriter()); }
}
