package com.vigil.api.error;

import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.vigil.api.JsonBodyLimit.PayloadTooLarge;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> unauthorized() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return response(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required or invalid.",
                Map.of(), headers);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> forbidden() {
        return problem(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access is forbidden.");
    }

    @ExceptionHandler(RateLimitException.class)
    ResponseEntity<Object> rateLimited(RateLimitException ex) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Integer.toString(ex.retryAfterSeconds()));
        return response(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many authentication requests.",
                Map.of(), headers);
    }

    private static final Set<String> INPUT_FIELDS = Set.of("email", "password", "name", "url",
            "intervalSeconds", "expectedStatus", "alertsEnabled", "from", "to", "cursor", "limit", "id");

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<Object> invalidRequest() {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request is invalid.");
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    ResponseEntity<Object> missing() {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", "The requested resource was not found.");
    }

    @ExceptionHandler(ConflictException.class)
    ResponseEntity<Object> conflict() {
        return problem(HttpStatus.CONFLICT, "CONFLICT", "The request conflicts with an existing resource.");
    }

    @ExceptionHandler(PayloadTooLarge.class)
    ResponseEntity<Object> payloadTooLarge() {
        return problem(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", "The JSON request exceeds 16 KiB.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex) {
        logger.error("Unhandled request failure (" + ex.getClass().getSimpleName() + ")");
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "The request could not be completed.");
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    ResponseEntity<Object> unavailable() {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "The service is temporarily unavailable.");
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        HttpStatus http = HttpStatus.valueOf(status.value());
        String code = http.name();
        String detail = http.getReasonPhrase() + ".";
        if (ex instanceof MethodArgumentNotValidException invalid) {
            code = "VALIDATION_FAILED";
            detail = "One or more fields are invalid.";
            for (FieldError error : invalid.getBindingResult().getFieldErrors()) {
                String field = switch (error.getField()) {
                    case "changePresent" -> "body";
                    case "validRange" -> "to";
                    default -> error.getField();
                };
                fields.putIfAbsent(field, error.isBindingFailure() ? "Invalid value." : error.getDefaultMessage());
            }
        } else if (ex instanceof HttpMessageNotReadableException unreadable) {
            code = "INVALID_JSON";
            detail = "The request body is missing or invalid.";
            if (unreadable.getCause() instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
                addKnownField(fields, mismatch.getPath().getFirst().getFieldName());
            }
        } else if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            code = "INVALID_REQUEST";
            addKnownField(fields, mismatch.getName());
        } else if (ex instanceof HandlerMethodValidationException invalid && !invalid.isForReturnValue()) {
            code = "VALIDATION_FAILED";
            for (var result : invalid.getParameterValidationResults()) {
                addKnownField(fields, result.getMethodParameter().getParameterName());
            }
        } else if (http == HttpStatus.NOT_FOUND) {
            return missing();
        }
        return response(http, code, detail, fields, headers);
    }

    private static void addKnownField(Map<String, String> fields, String name) {
        if (name != null && INPUT_FIELDS.contains(name)) {
            fields.putIfAbsent(name, "Invalid value.");
        }
    }

    private static ResponseEntity<Object> problem(HttpStatus status, String code, String detail) {
        return response(status, code, detail, Map.of(), HttpHeaders.EMPTY);
    }

    private static ResponseEntity<Object> response(HttpStatus status, String code, String detail,
                                                   Map<String, String> fields, HttpHeaders headers) {
        ApiProblem body = new ApiProblem("about:blank", status.getReasonPhrase(), status.value(), detail, code, fields);
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
