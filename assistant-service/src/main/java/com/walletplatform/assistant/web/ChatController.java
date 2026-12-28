package com.walletplatform.assistant.web;

import org.springframework.ai.chat.client.ChatClient;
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

    ChatController(ChatClient.Builder builder) {
        this.chat = builder
                .defaultSystem("You are the support assistant for a digital wallet. Answer briefly. "
                        + "If you don't know, say so. You cannot move money.")
                .build();
    }

    @PostMapping("/chat")
    ChatReply chat(@RequestBody ChatRequest request) {
        return new ChatReply(chat.prompt().user(request.message()).call().content());
    }
}