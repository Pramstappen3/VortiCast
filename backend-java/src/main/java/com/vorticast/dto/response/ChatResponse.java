package com.vorticast.dto.response;

import java.util.List;

/** {@code aiGenerated} is false when the answer is the stored facts themselves. */
public record ChatResponse(String answer, boolean aiGenerated, List<StormLink> storms) {

    public record StormLink(Integer id, String name) {
    }
}
