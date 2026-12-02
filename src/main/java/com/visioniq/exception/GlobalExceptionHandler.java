package com.visioniq.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(LocationValidationException.class)
    public ResponseEntity<Map<String, Object>> handleLocationValidation(LocationValidationException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("status", "VALIDATION_ERROR");
        body.put("errorType", ex.getErrorType());
        body.put("field", ex.getField());
        body.put("message", ex.getMessage());
        body.put("suggestions", ex.getSuggestions());
        body.put("timestamp", OffsetDateTime.now(ZoneId.of("Asia/Kolkata")).toString());

        return ResponseEntity.status(ex.getHttpStatus()).body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new HashMap<>();
        String primaryField = "route";
        String firstMsg = "Invalid route parameters.";
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(error.getField(), error.getDefaultMessage());
            if ("origin".equals(error.getField()) || "destination".equals(error.getField())) {
                primaryField = error.getField();
                firstMsg = error.getDefaultMessage();
            }
        }

        Map<String, Object> body = new HashMap<>();
        body.put("status", "VALIDATION_ERROR");
        body.put("errorType", "INVALID_FORMAT");
        body.put("field", primaryField);
        body.put("message", firstMsg);
        body.put("timestamp", OffsetDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        body.put("errors", fieldErrors);

        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleConfigurationFailure(IllegalStateException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("status", "CONFIGURATION_ERROR");
        body.put("timestamp", OffsetDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        body.put("message", ex.getMessage());

        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoResourceFound(NoResourceFoundException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("status", "NOT_FOUND");
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("status", "ERROR");
        body.put("timestamp", OffsetDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        body.put("message", "Unexpected server error: " + ex.getMessage());

        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
