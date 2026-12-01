package com.vorticast.exception;

import java.util.Map;

public class ResourceNotFoundException extends VortiCastException {
    public ResourceNotFoundException(String resourceType, Object resourceId) {
        super(
            resourceType + " with identifier '" + resourceId + "' was not found.",
            "RESOURCE_NOT_FOUND",
            Map.of("resource_type", resourceType, "identifier", String.valueOf(resourceId))
        );
    }
}

