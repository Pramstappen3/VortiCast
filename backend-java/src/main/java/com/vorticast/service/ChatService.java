package com.vorticast.service;

import com.vorticast.client.ChatModelClient;
import com.vorticast.client.ChatModelClient.Message;
import com.vorticast.dto.request.ChatRequest;
import com.vorticast.dto.response.ChatResponse;
import com.vorticast.dto.response.ChatResponse.StormLink;
import com.vorticast.entity.Storm;
import com.vorticast.service.ChatFactsService.Facts;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** Answers a chat question with the language model, or with the stored facts when it is not available. */
@Service
public class ChatService {

    static final int MAX_TURNS = 6;
    static final int MAX_TURN_LENGTH = 800;

    private final ChatFactsService factsService;
    private final ChatModelClient model;
    private final String instructions = read("chat/instructions.txt");
    private final String about = read("chat/about.txt");

    public ChatService(ChatFactsService factsService, ChatModelClient model) {
        this.factsService = factsService;
        this.model = model;
    }

    public ChatResponse answer(ChatRequest request) {
        List<Message> history = history(request.history());
        Facts facts = factsService.collect(request.question(), history.reversed().stream().map(Message::content).toList(), request.stormId());

        List<Message> messages = new ArrayList<>();
        messages.add(new Message("system", "%s\n\nFACTS (current time %s)\n%s\n\n%s\n\n%s".formatted(
            instructions, Instant.now(), about, facts.overview(), facts.details())));
        messages.addAll(history);
        messages.add(new Message("user", request.question()));

        Optional<String> answer = model.answer(messages).map(ChatService::plain);
        String text = answer.orElseGet(() -> stored(facts));
        String upper = text.toUpperCase(Locale.ROOT);
        List<StormLink> links = facts.named().stream()
            .filter(s -> ChatFactsService.mentions(upper, s))
            .map(s -> new StormLink(s.getId(), label(s, facts.named())))
            .toList();
        return new ChatResponse(text, answer.isPresent(), links);
    }

    /** The storm's name, with its start date when another storm in the answer has the same name. */
    private static String label(Storm storm, List<Storm> shown) {
        String name = ChatFactsService.title(storm);
        boolean shared = shown.stream().filter(s -> ChatFactsService.title(s).equals(name)).count() > 1;
        return shared && storm.getStartTime() != null
            ? name + " (" + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC).format(storm.getStartTime()) + ")"
            : name;
    }

    /** Replaces the narrow spaces and special hyphens some models use, which the app's font draws badly. */
    private static String plain(String text) {
        return text.replaceAll("[\\u00A0\\u2007\\u2009\\u200A\\u202F]", " ").replaceAll("[\\u2010\\u2011]", "-");
    }

    private String stored(Facts facts) {
        String body = facts.details().isEmpty() ? facts.overview() + "\n\n" + about : facts.details();
        // The headings are written for the model
        return body.lines().filter(line -> !line.startsWith("STORM") && !line.equals("DATABASE")).reduce((a, b) -> a + "\n" + b).orElse("");
    }

    private static List<Message> history(List<ChatRequest.Turn> turns) {
        if (turns == null) {
            return List.of();
        }
        List<Message> messages = turns.stream()
            .filter(t -> t != null && t.content() != null && !t.content().isBlank() && ("user".equals(t.role()) || "assistant".equals(t.role())))
            .map(t -> new Message(t.role(), t.content().substring(0, Math.min(MAX_TURN_LENGTH, t.content().length()))))
            .toList();
        return messages.subList(Math.max(0, messages.size() - MAX_TURNS), messages.size());
    }

    private static String read(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8).trim();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
