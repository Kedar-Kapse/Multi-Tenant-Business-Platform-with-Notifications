package com.kedar.kapse.platform_core.exception;

import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;


import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Shared exception handler for all microservices.
 * Returns consistent error response structure:
 * { timestamp, status, error, message, fieldErrors (optional) }
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationErrors(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining(", "));

        Map<String, String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        fe -> fe.getField(),
                        fe -> fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "Invalid value",
                        (a, b) -> a));

        log.warn("Validation failed: {}", message);

        Map<String, Object> body = buildBody(HttpStatus.BAD_REQUEST, "Validation Failed", message);
        body.put("fieldErrors", fieldErrors);
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleBadJson(HttpMessageNotReadableException ex) {
        String detail = ex.getMostSpecificCause().getMessage();
        String message = "Invalid request body. Please check the data format.";

        // Extract meaningful info from enum deserialization failures
        if (detail != null && detail.contains("not one of the values accepted")) {
            message = detail.substring(0, Math.min(detail.length(), 200));
        }

        log.warn("Bad request body: {}", detail);
        return ResponseEntity.badRequest().body(buildBody(HttpStatus.BAD_REQUEST, "Bad Request", message));
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(EntityNotFoundException ex) {
        log.warn("Entity not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(buildBody(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(IllegalArgumentException ex) {
        log.warn("Business rule violation: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(buildBody(HttpStatus.CONFLICT, "Conflict", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalState(IllegalStateException ex) {
        log.warn("Illegal state: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(buildBody(HttpStatus.UNPROCESSABLE_ENTITY, "Unprocessable Entity", ex.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrity(DataIntegrityViolationException ex) {
        String message = "Data integrity violation. A record with this data may already exist.";
        String detail = ex.getMostSpecificCause().getMessage();

        if (detail != null && detail.contains("uk_staff_email")) {
            message = "A staff member with this email already exists.";
        } else if (detail != null && detail.contains("unique") || detail != null && detail.contains("duplicate")) {
            message = "A record with this data already exists. " + extractConstraintName(detail);
        }

        log.error("Data integrity violation: {}", detail);
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(buildBody(HttpStatus.CONFLICT, "Data Conflict", message));
    }

    // Without this, the RuntimeException handler below turns e.g. a deliberate 403 into a 500.
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException ex) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        log.warn("{}: {}", status, ex.getReason());
        return ResponseEntity.status(status)
                .body(buildBody(status, status.getReasonPhrase(), ex.getReason()));
    }

    // Bad request input: wrong type (e.g. not a UUID), missing parameter, unknown sort field.
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class,
            PropertyReferenceException.class})
    public ResponseEntity<Map<String, Object>> handleBadParameter(Exception ex) {
        String message = ex instanceof MethodArgumentTypeMismatchException m
                ? "Invalid value for '" + m.getName() + "'"
                : ex instanceof MissingServletRequestParameterException m
                        ? "Missing parameter '" + m.getParameterName() + "'"
                        : "Invalid sort or filter field";
        return ResponseEntity.badRequest().body(buildBody(HttpStatus.BAD_REQUEST, "Bad Request", message));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(buildBody(HttpStatus.METHOD_NOT_ALLOWED, "Method Not Allowed", ex.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(buildBody(HttpStatus.NOT_FOUND, "Not Found", "No such endpoint"));
    }

    // Not logged in (no token, or only the anonymous login): 401 "log in first", not 403.
    // Catches ONLY NotAuthenticatedException, so other security errors keep their current answers.
    @ExceptionHandler(NotAuthenticatedException.class)
    public ResponseEntity<Map<String, Object>> handleNotAuthenticated(NotAuthenticatedException ex) {
        log.warn("Not authenticated: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(buildBody(HttpStatus.UNAUTHORIZED, "Unauthorized",
                        "You must be logged in to perform this action."));
    }

    // @PreAuthorize denials: "you are logged in but not allowed" is 403, not a server error.
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(buildBody(HttpStatus.FORBIDDEN, "Forbidden",
                        "You do not have permission to perform this action."));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> handleRuntime(RuntimeException ex) {
        return internalError(ex);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneric(Exception ex) {
        return internalError(ex);
    }

    /**
     * 500: never send the exception text to the caller — it can show class names, internal URLs,
     * SQL or Keycloak details. The caller gets a short errorId (also inside the message, so screens
     * that show "message" show it too); the log gets the same errorId with the full stack trace.
     */
    private ResponseEntity<Map<String, Object>> internalError(Exception ex) {
        String errorId = UUID.randomUUID().toString().substring(0, 8);
        log.error("Unhandled error [errorId={}]: {} — {}", errorId, ex.getClass().getSimpleName(), ex.getMessage(), ex);
        Map<String, Object> body = buildBody(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "Something went wrong on our side. Please try again, or contact support with reference " + errorId + ".");
        body.put("errorId", errorId);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    private Map<String, Object> buildBody(HttpStatus status, String error, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", error);
        body.put("message", message);
        return body;
    }

    private String extractConstraintName(String detail) {
        if (detail == null) return "";
        int idx = detail.indexOf("constraint");
        if (idx > 0) {
            return detail.substring(idx, Math.min(detail.length(), idx + 80));
        }
        return "";
    }
}
