package com.walletplatform.assistant.web;

import com.walletplatform.assistant.tools.AccountTools;
import java.util.stream.Collectors;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@RestController
@RequestMapping("/api/v1/assistant")
class ChatController {

    record ChatRequest(String message) {}
    record ChatReply(String reply) {}

    private static final String RULES = """
            You are a read-only digital wallet support assistant. Answer briefly.
            You can never send, transfer or add money, whatever the balance.
            If asked to do so, reply: "I can't move money. Please use the transfer or top-up option."
            For the user's own balance or transactions, use the tools.
            For other questions, use only the FAQ below. If you don't know, say so.

            FAQ:
            """;

    private final ChatClient chat;
    private final VectorStore store;
    private final RestClient wallet;

    ChatController(ChatClient.Builder builder, VectorStore store,
            @Value("${app.wallet-url:http://localhost:8082}") String walletUrl) {
        this.chat = builder.build();
        this.store = store;
        this.wallet = RestClient.create(walletUrl);
    }

    @PostMapping("/chat")
    ChatReply chat(@RequestBody ChatRequest request, @AuthenticationPrincipal Jwt jwt) {
        String context = store.similaritySearch(
                        SearchRequest.builder().query(request.message()).topK(3).build())
                .stream().map(Document::getText).collect(Collectors.joining("\n\n"));

        String reply = chat.prompt()
                .system(RULES + context)
                .user(request.message())
                .tools(new AccountTools(wallet, jwt.getTokenValue()))
                .call().content();
        return new ChatReply(reply);
    }
}