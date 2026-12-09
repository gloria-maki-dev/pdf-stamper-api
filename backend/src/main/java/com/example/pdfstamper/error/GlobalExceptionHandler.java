package com.example.pdfstamper.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// Preserve Spring MVC status codes while returning our error format.
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String INTERNAL_ERROR_MESSAGE =
            "Internal error while processing the request. Please try again or contact support.";

    @ExceptionHandler({InvalidPdfException.class, InvalidStampTextException.class})
    public ResponseEntity<ApiError> badRequest(RuntimeException ex) {
        // The cause carries the parse failure: useful for support, not for the caller.
        Throwable cause = ex.getCause();
        if (cause != null) {
            log.warn("Request rejected: {} Cause: {}", ex.getMessage(), cause.getMessage());
        } else {
            log.warn("Request rejected: {}", ex.getMessage());
        }

        return response(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    // A malformed multipart body has no status of its own and would reach the catch-all as 500.
    // MaxUploadSizeExceededException extends it, but the base class handles that one as 413.
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiError> invalidMultipart(MultipartException ex) {
        log.warn("Invalid multipart request: {}", ex.getMessage());
        return response(HttpStatus.BAD_REQUEST,
                "The request is not a valid multipart/form-data form.");
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(
            MissingServletRequestPartException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {

        return jsonBody(HttpStatus.BAD_REQUEST, headers,
                "Missing required field '" + ex.getRequestPartName()
                        + "' in the multipart form.");
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {

        return jsonBody(HttpStatus.BAD_REQUEST, headers,
                "Missing required field '" + ex.getParameterName()
                        + "' in the multipart form.");
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, @Nullable Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {

        if (statusCode.is5xxServerError()) {
            log.error("Spring MVC failure with status {}", statusCode, ex);
            return jsonBody(statusCode, headers, INTERNAL_ERROR_MESSAGE);
        }

        log.warn("Request rejected with status {}: {}", statusCode, ex.getMessage());
        return jsonBody(statusCode, headers, safeMessageOf(ex, statusCode));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpectedError(Exception ex) {
        log.error("Unexpected error while processing the request", ex);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR_MESSAGE);
    }

    // Spring writes the ErrorResponse detail for the client, so it is safe to return.
    private String safeMessageOf(Exception ex, HttpStatusCode statusCode) {
        if (ex instanceof ErrorResponse errorResponse) {
            String detail = errorResponse.getBody().getDetail();
            if (detail != null && !detail.isBlank()) {
                return detail;
            }
        }

        HttpStatus known = HttpStatus.resolve(statusCode.value());
        return known != null ? known.getReasonPhrase() : "Invalid request.";
    }

    private ResponseEntity<ApiError> response(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(status, message));
    }

    // An explicit content type stops negotiation, so an impossible Accept still gets JSON.
    // Headers set by the base class, such as Allow on a 405, are preserved.
    private ResponseEntity<Object> jsonBody(
            HttpStatusCode status, @Nullable HttpHeaders originalHeaders, String message) {

        HttpHeaders headers = new HttpHeaders();
        if (originalHeaders != null) {
            headers.addAll(originalHeaders);
        }
        headers.setContentType(MediaType.APPLICATION_JSON);

        return new ResponseEntity<>(ApiError.of(status, message), headers, status);
    }
}
