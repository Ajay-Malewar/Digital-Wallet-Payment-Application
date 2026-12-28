package com.walletplatform.assistant.rag;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
class FaqLoader implements ApplicationRunner {

    private final VectorStore store;
    private final Resource faq;

    FaqLoader(VectorStore store, @Value("classpath:faq.md") Resource faq) {
        this.store = store;
        this.faq = faq;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        var docs = Arrays.stream(faq.getContentAsString(StandardCharsets.UTF_8).split("(?m)^## "))
                .filter(s -> !s.isBlank())
                // Same heading gives the same ID, so restarts don't duplicate
                .map(s -> new Document(
                        UUID.nameUUIDFromBytes(s.lines().findFirst().orElseThrow()
                                .getBytes(StandardCharsets.UTF_8)).toString(),
                        s.strip(), java.util.Map.of()))
                .toList();
        store.add(docs);
    }
}