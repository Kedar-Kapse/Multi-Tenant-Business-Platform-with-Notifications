package com.kedar.kapse.platform_core.exception;

import org.springframework.security.core.AuthenticationException;

/**
 * The caller is not logged in (no token, or only Spring's anonymous login).
 *
 * GlobalExceptionHandler turns this into 401 Unauthorized ("log in first"),
 * which is different from AccessDeniedException -> 403 Forbidden
 * ("you are logged in, but you are not allowed to do this").
 *
 * It is its own class on purpose: the 401 handler catches ONLY this, so the way
 * other security errors (@PreAuthorize etc.) are answered does not change.
 */
public class NotAuthenticatedException extends AuthenticationException {

    public NotAuthenticatedException(String message) {
        super(message);
    }
}
