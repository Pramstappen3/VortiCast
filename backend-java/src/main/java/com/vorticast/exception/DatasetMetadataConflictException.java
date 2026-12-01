package com.vorticast.exception;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class DatasetMetadataConflictException extends VortiCastException {
    public DatasetMetadataConflictException(String message) {
        super("METADATA_CONFLICT", message, Map.of());
    }
}
