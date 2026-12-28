package com.walletplatform.assistant.web;

import java.util.stream.Collectors;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/assistant")
class ChatController {

    record ChatRequest(String message) {}
    record ChatReply(String reply) {}

    private final ChatClient chat;
    private final VectorStore store;

    ChatController(ChatClient.Builder builder, VectorStore store) {
        this.chat = builder.build();
        this.store = store;
    }

    @PostMapping("/chat")
    ChatReply chat(@RequestBody ChatRequest request) {
        String context = store.similaritySearch(
                        SearchRequest.builder().query(request.message()).topK(3).build())
                .stream().map(Document::getText).collect(Collectors.joining("\n\n"));

        String reply = chat.prompt()
                .system("You are a digital wallet support assistant. Answer briefly, using only the FAQ below. "
                        + "If the answer is not there, say you don't know.\n\nFAQ:\n" + context)
                .user(request.message())
                .call().content();
        return new ChatReply(reply);
    }
}