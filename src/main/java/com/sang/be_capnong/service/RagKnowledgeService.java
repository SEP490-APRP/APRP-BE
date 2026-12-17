package com.sang.be_capnong.service;

import com.sang.be_capnong.enums.ChatbotPersona;

public interface RagKnowledgeService {
    String buildKnowledgeContext(String userMessage);

    default String buildKnowledgeContext(String userMessage, ChatbotPersona persona) {
        return buildKnowledgeContext(userMessage);
    }

    String buildCatalogContext();

    default String buildRagContext(String userMessage) {
        String k = buildKnowledgeContext(userMessage);
        String c = buildCatalogContext();
        return (k != null ? k : "") + "\n\n" + (c != null ? c : "");
    }
}
