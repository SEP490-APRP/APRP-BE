package com.sang.be_capnong.service;

import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.service.impl.ChatbotPersonaContext;

public interface ChatbotRoleOpsService {

    ChatbotMessageResponse dispatch(AiDetectedIntent intent, ChatbotPersonaContext ctx, String rawMessage);
}
