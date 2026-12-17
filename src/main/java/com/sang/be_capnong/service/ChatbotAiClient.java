package com.sang.be_capnong.service;

import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.entity.ChatBot;
import com.sang.be_capnong.service.impl.ChatbotPersonaContext;

import java.util.List;

public interface ChatbotAiClient {
    AiDetectedIntent detectIntent(String userMessage);

    default AiDetectedIntent detectIntent(String userMessage,
                                          ChatbotPersonaContext personaContext,
                                          List<ChatBot> history,
                                          String currentPath) {
        return detectIntent(userMessage);
    }

    String generateAnswer(String userMessage, String ragContext, String catalogContext, List<ChatBot> history);

    default String generateAnswer(String userMessage,
                                  ChatbotPersonaContext personaContext,
                                  String ragContext,
                                  String catalogContext,
                                  List<ChatBot> history,
                                  boolean highFrustration) {
        return generateAnswer(userMessage, ragContext, catalogContext, history);
    }

    /**
     * Chỉ trả lời SOP từ Gemini hoặc đoạn tri thức RAG khớp thực sự; trả null khi chỉ có câu chào chung
     * để ChatbotServiceImpl không chèn câu chào vô nghĩa lên đầu thẻ Dashboard.
     */
    default String generateGroundedSopAnswer(String userMessage,
                                             ChatbotPersonaContext personaContext,
                                             String ragContext,
                                             List<ChatBot> history,
                                             boolean highFrustration) {
        return null;
    }

    /** Gợi ý món từ nguyên liệu của khách, tránh các chất gây dị ứng. Trả null khi AI không dùng được. */
    RecipeIdea suggestRecipe(String ingredients, List<String> allergens);

    record RecipeIdea(String dishName, String cookTime, String description, List<String> extraIngredients) {
    }
}
