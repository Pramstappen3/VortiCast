package com.vorticast.dto.request;

import java.util.List;

/** A question, the storm open on the page (or null) and the latest messages of the conversation. */
public record ChatRequest(String question, Integer stormId, List<Turn> history) {

    public record Turn(String role, String content) {
    }
}
