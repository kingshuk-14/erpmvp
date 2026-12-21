package org.springframework.security.authorization;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;
public interface AuthorizationManager<T> { AuthorizationDecision check(Supplier<Authentication> authentication, T object); }
