package com.apiprobe.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.apiprobe.dto.ApiErrorDto;

/**
 * Central error handling for every REST endpoint.
 *
 * Instead of letting Spring return its default {timestamp, status, error}
 * page (or a stack trace), every failure is translated into our stable
 * contract: { errorCode, message, timestamp }.
 *
 * Rules:
 *   - messages must be understandable and safe to show to the user,
 *   - no stack traces and no SQL in responses,
 *   - validation problems are 400, missing records 404, storage problems 500.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Application exceptions carry their own error code and safe message. */
    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiErrorDto> handleAppException(AppException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DATABASE_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
            log.error("Database error: {}", e.getMessage());
        }
        return ResponseEntity.status(status)
                .body(new ApiErrorDto(e.getErrorCode().name(), e.getMessage()));
    }

    /** @Valid failures on the request DTO (missing URL, blank names, ...). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorDto> handleValidation(MethodArgumentNotValidException e) {
        // Show the first field error - usually enough for the user to fix the form.
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("The request payload is invalid.");
        return badRequest(ErrorCode.VALIDATION_ERROR, message);
    }

    /** Malformed JSON or an unknown enum value in the payload. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorDto> handleUnreadable(HttpMessageNotReadableException e) {
        return badRequest(ErrorCode.INVALID_JSON,
                "The request body is not valid JSON or contains an unsupported value.");
    }

    /** Wrong query/path parameter type, e.g. ?page=abc. */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiErrorDto> handleTypeMismatch(Exception e) {
        return badRequest(ErrorCode.VALIDATION_ERROR, "A parameter has an invalid value.");
    }

    /** Path exists but not for this HTTP method, e.g. GET on a PUT-only route. */
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorDto> handleMethodNotSupported(
            org.springframework.web.HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ApiErrorDto(ErrorCode.METHOD_NOT_ALLOWED.name(),
                        "This endpoint does not support the " + e.getMethod() + " method."));
    }

    /** SQLite failures that escape the service layer. */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiErrorDto> handleDatabase(DataAccessException e) {
        log.error("Database access failed: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorDto(ErrorCode.DATABASE_ERROR.name(),
                        "A database error occurred. Please try again."));
    }

    /** Unknown REST paths (e.g. a typo in a fetch() URL). */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorDto> handleNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiErrorDto(ErrorCode.NOT_FOUND.name(), "The requested endpoint does not exist."));
    }

    /** Anything unexpected: generic 500 without leaking internals. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorDto> handleUnexpected(Exception e) {
        log.error("Unhandled exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorDto(ErrorCode.INTERNAL_ERROR.name(),
                        "Something went wrong on the server. Check the application logs."));
    }

    private ResponseEntity<ApiErrorDto> badRequest(ErrorCode code, String message) {
        return ResponseEntity.badRequest().body(new ApiErrorDto(code.name(), message));
    }
}
