package com.vorticast.exception;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(VortiCastException.class)
    public ResponseEntity<Map<String, Object>> handleVortiCastException(VortiCastException exc) {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        if (exc instanceof ResourceNotFoundException) {
            status = HttpStatus.NOT_FOUND;
        } else if (exc instanceof DuplicateEvaluationException) {
            status = HttpStatus.CONFLICT;
        } else if (exc instanceof InsufficientObservationsException || exc instanceof IncompatibleForecastComparisonException
            || exc instanceof UnsupportedForecastHorizonException) {
            status = HttpStatus.BAD_REQUEST;
        } else if (exc instanceof MlServiceUnavailableException) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
        }

        return ResponseEntity.status(status).body(Map.of(
            "error", exc.getErrorCode(),
            "message", exc.getMessage(),
            "details", exc.getDetails()
        ));
    }
}

