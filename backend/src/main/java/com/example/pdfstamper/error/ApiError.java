package com.example.pdfstamper.error;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public record ApiError(Instant timestamp, int status, String error, String message) {

    public static ApiError of(HttpStatusCode status, String message) {
        HttpStatus known = HttpStatus.resolve(status.value());
        String reasonPhrase = known != null ? known.getReasonPhrase() : "Error";

        return new ApiError(Instant.now(), status.value(), reasonPhrase, message);
    }
}
