package com.vorticast.client;

import java.util.List;
import java.util.Optional;

public interface ChatModelClient {

    record Message(String role, String content) {
    }

    /** The model's answer, or empty when no key is set or the service did not answer. */
    Optional<String> answer(List<Message> messages);
}
