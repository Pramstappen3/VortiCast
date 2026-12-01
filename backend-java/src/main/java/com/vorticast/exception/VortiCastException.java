package com.vorticast.exception;

import java.util.Map;

public class VortiCastException extends RuntimeException {

    private final String errorCode;
    private final Map<String, Object> details;

    public VortiCastException(String message, String errorCode, Map<String, Object> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details != null ? details : Map.of();
    }

    public String getErrorCode() { return errorCode; }
    public Map<String, Object> getDetails() { return details; }
}

