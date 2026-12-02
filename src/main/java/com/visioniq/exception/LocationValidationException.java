package com.visioniq.exception;

import org.springframework.http.HttpStatus;

import java.util.List;

public class LocationValidationException extends RuntimeException {

    private final HttpStatus httpStatus;
    private final String errorType;
    private final String field;
    private final List<String> suggestions;

    public LocationValidationException(HttpStatus httpStatus, String errorType, String field, String message, List<String> suggestions) {
        super(message);
        this.httpStatus = httpStatus;
        this.errorType = errorType;
        this.field = field;
        this.suggestions = suggestions != null ? suggestions : List.of();
    }

    public HttpStatus getHttpStatus() { return httpStatus; }
    public String getErrorType() { return errorType; }
    public String getField() { return field; }
    public List<String> getSuggestions() { return suggestions; }
}
