package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.dto.request.ChatbotMessageRequest;
import com.sang.be_capnong.dto.response.ChatHistoryResponse;
import com.sang.be_capnong.dto.response.ChatbotConfigResponse;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.ChatBot;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.AiIntentType;
import com.sang.be_capnong.enums.AiItemType;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.ChatbotClient;
import com.sang.be_capnong.enums.ChatbotPersona;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.ChatBotRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.ChatbotActionService;
import com.sang.be_capnong.service.ChatbotAiClient;
import com.sang.be_capnong.service.ChatbotRoleOpsService;
import com.sang.be_capnong.service.ChatbotService;
import com.sang.be_capnong.service.RagKnowledgeService;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class ChatbotServiceImpl implements ChatbotService {

    ChatBotRepository chatBotRepository;
    UserRepository userRepository;
    RagKnowledgeService ragKnowledgeService;
    ChatbotAiClient chatbotAiClient;
    ChatbotActionService chatbotActionService;
    ChatbotPendingSelections pendingSelections;
    ChatbotPersonaResolver personaResolver;
    ChatbotInputGuard inputGuard;
    ChatbotPolicyGate policyGate;
    ChatbotRoleOpsService roleOpsService;
    ObjectMapper objectMapper;

    @Autowired
    public ChatbotServiceImpl(ChatBotRepository chatBotRepository,
                              UserRepository userRepository,
                              RagKnowledgeService ragKnowledgeService,
                              ChatbotAiClient chatbotAiClient,
                              ChatbotActionService chatbotActionService,
                              ChatbotPendingSelections pendingSelections,
                              ChatbotPersonaResolver personaResolver,
                              ChatbotInputGuard inputGuard,
                              ChatbotPolicyGate policyGate,
                              ChatbotRoleOpsService roleOpsService,
                              ObjectMapper objectMapper) {
        this.chatBotRepository = chatBotRepository;
        this.userRepository = userRepository;
        this.ragKnowledgeService = ragKnowledgeService;
        this.chatbotAiClient = chatbotAiClient;
        this.chatbotActionService = chatbotActionService;
        this.pendingSelections = pendingSelections;
        this.personaResolver = personaResolver;
        this.inputGuard = inputGuard;
        this.policyGate = policyGate;
        this.roleOpsService = roleOpsService;
        this.objectMapper = objectMapper;
    }

    /** Constructor tương thích cho các unit test cũ khởi tạo trực tiếp 6 tham số. */
    public ChatbotServiceImpl(ChatBotRepository chatBotRepository,
                              UserRepository userRepository,
                              RagKnowledgeService ragKnowledgeService,
                              ChatbotAiClient chatbotAiClient,
                              ChatbotActionService chatbotActionService,
                              ChatbotPendingSelections pendingSelections) {
        this(
                chatBotRepository,
                userRepository,
                ragKnowledgeService,
                chatbotAiClient,
                chatbotActionService,
                pendingSelections,
                new ChatbotPersonaResolver(),
                new ChatbotInputGuard(),
                new ChatbotPolicyGate(),
                null,
                new ObjectMapper().registerModule(new JavaTimeModule())
                        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ChatbotConfigResponse getConfig(Integer userId) {
        User user = (userId != null) ? userRepository.findById(userId).orElse(null) : null;
        ChatbotPersonaContext ctx = personaResolver.resolve(user);
        if (user != null && (user.getStatus() == UserStatus.LOCKED || user.getStatus() == UserStatus.INACTIVE)) {
            return ChatbotConfigResponse.builder()
                    .persona(ctx.getPersona().name())
                    .assistantTitle("Trợ Lý CapNong")
                    .assistantSubtitle("Tài khoản đang tạm khóa / ngưng hoạt động")
                    .roleBadge("Hạn chế")
                    .welcomeMessage(user.getStatus() == UserStatus.LOCKED
                            ? "Tài khoản của bạn hiện đang bị khóa nên các tính năng trợ lý tạm thời bị hạn chế. Vui lòng liên hệ bộ phận hỗ trợ CapNong để được kiểm tra."
                            : "Tài khoản của bạn hiện đang tạm ngưng hoạt động. Vui lòng liên hệ bộ phận hỗ trợ CapNong để được kích hoạt lại.")
                    .inputPlaceholder("Tài khoản hiện không thể sử dụng trợ lý...")
                    .suggestions(Collections.emptyList())
                    .build();
        }
        return personaResolver.buildConfig(ctx);
    }

    // Không đặt @Transactional ở đây: addToCart lỗi (hết hàng) sẽ đánh dấu rollback cả transaction chung,
    // khiến request trả lỗi 9999 dù lỗi đã được bắt và mất luôn lịch sử chat. Mỗi lần ghi tự có transaction riêng.
    @Override
    public ChatbotMessageResponse handleMessage(ChatbotMessageRequest request, Integer userId) {
        User user = (userId != null) ? userRepository.findById(userId).orElse(null) : null;
        ChatbotPersonaContext ctx = personaResolver.resolve(user);
        List<String> defaultQuickReplies = personaResolver.defaultQuickReplies(ctx);

        // 0. Chặn sớm tài khoản đã bị khóa hoặc ngừng hoạt động trước khi gọi LLM / thao tác giỏ hàng
        if (user != null && (user.getStatus() == UserStatus.LOCKED || user.getStatus() == UserStatus.INACTIVE)) {
            ChatbotMessageResponse handover = chatbotActionService.handleHumanHandover(ctx);
            ChatbotMessageResponse lockedResp = ChatbotMessageResponse.builder()
                    .type(AiResponseType.HUMAN_HANDOVER)
                    .persona(ctx.getPersona().name())
                    .message(user.getStatus() == UserStatus.LOCKED
                            ? "Tài khoản của bạn hiện đang bị khóa nên không thể đặt hàng hoặc tra cứu vận hành qua trợ lý. Vui lòng liên hệ bộ phận hỗ trợ CapNong để được kiểm tra."
                            : "Tài khoản của bạn hiện đang tạm ngưng hoạt động. Vui lòng liên hệ bộ phận hỗ trợ CapNong để được hỗ trợ kích hoạt lại.")
                    .humanHandover(handover != null ? handover.getHumanHandover() : null)
                    .timestamp(LocalDateTime.now())
                    .build();
            if (lockedResp.getHumanHandover() != null) {
                lockedResp.getHumanHandover().setTriggerP2pChat(false);
            }
            return adaptForClient(lockedResp, request.getClient());
        }

        // 1. Direct Option Selection (chỉ Buyer/Guest được phép chọn vào giỏ)
        if (request.getSelectedOptionId() != null && request.getSelectedOptionType() != null) {
            if (!ctx.getPersona().isBuyerOrGuest()) {
                return policyGate.check(ctx, AiIntentType.SELECT_OPTION, defaultQuickReplies)
                        .orElseGet(() -> ChatbotMessageResponse.text("Thao tác chọn sản phẩm chỉ áp dụng cho tài khoản Khách mua hàng."));
            }
            ChatbotMessageResponse response = chatbotActionService.selectItemOption(
                    request.getSelectedOptionId(),
                    request.getSelectedOptionType(),
                    request.getSelectedQuantity(),
                    userId
            );

            if (userId != null) {
                pendingSelections.clear(userId);
            }
            enrichResponse(response, ctx, defaultQuickReplies);
            if (user != null && response != null && response.getMessage() != null) {
                saveChatRecord(user, "assistant", response);
            }
            return adaptForClient(response, request.getClient());
        }

        String message = (request.getMessage() != null) ? request.getMessage().trim() : "";
        if (message.isEmpty()) {
            ChatbotMessageResponse emptyReply = ChatbotMessageResponse.text(personaResolver.buildConfig(ctx).getWelcomeMessage());
            enrichResponse(emptyReply, ctx, defaultQuickReplies);
            return emptyReply;
        }

        // 2. Fetch recent prior turns BEFORE saving current message so prompt history is not duplicated
        List<ChatBot> historyEntities = Collections.emptyList();
        if (user != null) {
            List<ChatBot> recentTop = chatBotRepository.findTop10ByUser_IdOrderByCreatedAtDescIdDesc(user.getId());
            if (recentTop != null && !recentTop.isEmpty()) {
                historyEntities = new ArrayList<>(recentTop);
                Collections.reverse(historyEntities);
            }
        }

        // 2.1. Persist user message to chat history
        if (user != null) {
            saveChatRecord(user, "user", message, null, null);
        }

        // 2.2. Input Guardrails (Prompt injection / Jailbreak / High frustration)
        ChatbotInputGuard.GuardResult guard = inputGuard.inspect(message);
        if (guard.blocked()) {
            ChatbotMessageResponse refused = inputGuard.buildInjectionRefusal(ctx, defaultQuickReplies);
            if (user != null) {
                saveChatRecord(user, "assistant", refused);
            }
            return adaptForClient(refused, request.getClient());
        }

        // Trả lời cho danh sách bot vừa đưa ra ("lấy cái đầu tiên") — chỉ Buyer
        Integer selection = (ctx.getPersona().isBuyerOrGuest() && userId != null && pendingSelections.has(userId))
                ? ChatbotSelectionParser.parse(message) : null;
        if (selection != null) {
            ChatbotMessageResponse selected = selectFromPending(userId, selection);
            enrichResponse(selected, ctx, defaultQuickReplies);
            if (user != null && selected.getMessage() != null) {
                saveChatRecord(user, "assistant", selected);
            }
            return adaptForClient(selected, request.getClient());
        }

        // 4. Role-aware & history-aware intent detection
        AiDetectedIntent detectedIntent = chatbotAiClient.detectIntent(message, ctx, historyEntities, request.getCurrentPath());
        if (detectedIntent == null) {
            detectedIntent = chatbotAiClient.detectIntent(message);
        }
        AiIntentType intent = detectedIntent != null && detectedIntent.getIntent() != null
                ? detectedIntent.getIntent()
                : AiIntentType.ASK_INFORMATION;
        log.info("Chatbot persona={} detected intent={}", ctx.getPersona(), intent);

        // 5. Role Policy Gate (chặn tuyệt đối nếu sai role / vượt phạm vi)
        Optional<ChatbotMessageResponse> policyBlocked = policyGate.check(ctx, intent, defaultQuickReplies);
        if (policyBlocked.isPresent()) {
            ChatbotMessageResponse refused = policyBlocked.get();
            if (user != null) {
                saveChatRecord(user, "assistant", refused);
            }
            return adaptForClient(refused, request.getClient());
        }

        ChatbotMessageResponse response;

        // 6. Dispatch by intent (only query RAG / Catalog lazily when needed)
        switch (intent) {
            case OUT_OF_SCOPE:
                response = policyGate.buildOutOfScopeResponse(ctx, defaultQuickReplies);
                break;

            case TRACK_ORDER:
                response = chatbotActionService.trackOrder(detectedIntent.getOrderId(), userId);
                break;

            case RETURN_REQUEST:
                response = chatbotActionService.handleReturnGuidance(userId);
                break;

            case CANCEL_ORDER:
                response = chatbotActionService.cancelOrder(detectedIntent.getOrderId(), userId);
                break;

            case BUDGET_COMBO:
                response = chatbotActionService.buildBudgetCombo(detectedIntent.getBudget(), message, userId);
                break;

            case RECIPE_SUGGESTION:
                response = chatbotActionService.suggestRecipe(detectedIntent.getIngredientsQuery(), userId);
                break;

            case MYSTERY_BOX_QA:
                response = chatbotActionService.getMysteryBoxQa(message, userId);
                break;

            case VOUCHER_SUGGESTION:
                response = chatbotActionService.getAvailableVouchers(detectedIntent.getKeyword(), message, userId);
                break;

            case SHIPPING_TIPS:
                response = chatbotActionService.getShippingTips(userId);
                break;

            case SAFETY_STANDARDS: {
                String ragContext = ragKnowledgeService.buildKnowledgeContext(message, ctx.getPersona());
                String catalogContext = ctx.getPersona().isBuyerOrGuest() ? ragKnowledgeService.buildCatalogContext() : "";
                String safetyAnswer = chatbotAiClient.generateAnswer(
                        message, ctx, ragContext, catalogContext, historyEntities, guard.highFrustration());
                if (safetyAnswer == null) {
                    safetyAnswer = chatbotAiClient.generateAnswer(message, ragContext, catalogContext, historyEntities);
                }
                response = ChatbotMessageResponse.builder()
                        .type(AiResponseType.SAFETY_STANDARDS)
                        .message(safetyAnswer != null && !safetyAnswer.isBlank()
                                ? safetyAnswer
                                : "'Xấu mã' là nói về hình thức của nông sản như cong queo hoặc không đều màu. Bạn có thể xem nhà vườn và thông tin từng sản phẩm tại trang chi tiết nhé!")
                        .timestamp(LocalDateTime.now())
                        .build();
                break;
            }

            case PRESERVATION_TIPS:
                response = chatbotActionService.getPreservationTips(message);
                break;

            case HUMAN_HANDOVER:
                response = chatbotActionService.handleHumanHandover(ctx);
                break;

            case ROLE_GUIDANCE:
                response = chatbotActionService.getRoleGuidance(message, userId);
                break;

            case REORDER_RECENT:
                response = chatbotActionService.reorderRecent(detectedIntent.getOrderId(), userId);
                break;

            case FLASH_RESCUE:
                response = chatbotActionService.getFlashRescueItems();
                break;

            case MEAL_PLAN_BRIDGE:
                response = chatbotActionService.bridgeMealPlan(message, userId);
                break;

            case SEASONAL_CALENDAR:
                response = chatbotActionService.getSeasonalCalendar(detectedIntent.getMonth(), message);
                break;

            case GREEN_IMPACT:
                response = chatbotActionService.getGreenImpact(userId);
                break;

            case PAYMENT_ASSISTANCE:
                response = chatbotActionService.assistPayment(detectedIntent.getOrderId(), userId);
                break;

            case WALLET_INFO:
                response = chatbotActionService.getWalletInfo(userId);
                break;

            case UPDATE_SHIPPING_INFO:
                response = chatbotActionService.handleUpdateShippingInfo(detectedIntent.getOrderId(), message, userId);
                break;

            case BUY_ITEM:
                response = chatbotActionService.buyItems(detectedIntent, userId);
                break;

            case SEARCH_ITEM:
                response = handleSearchItem(detectedIntent, message);
                break;

            case CHECKOUT:
                response = chatbotActionService.createCheckoutDraft(userId);
                break;

            case ACCOUNT_ACTION:
                response = chatbotActionService.handleAccountAction(detectedIntent.getAccountAction(), message, userId);
                break;

            // Các intent Chiến dịch, Affiliate & Điều phối đa role (Giai đoạn 2)
            case CAMPAIGN_OVERVIEW:
            case TRACK_PRE_ORDER:
            case REFERRAL_INFO:
            case SHOP_OPERATIONS:
            case SHOP_CAMPAIGN_OPS:
            case SHIPPER_OPERATIONS:
            case SHIPPER_CAMPAIGN_OPS:
            case ADMIN_OPERATIONS:
            case HUB_OPERATIONS:
            case CAMPAIGN_ADMIN_OPS: {
                ChatbotMessageResponse opsResponse = roleOpsService != null
                        ? roleOpsService.dispatch(detectedIntent, ctx, message)
                        : null;
                if (opsResponse != null) {
                    if (isProceduralQuestion(message)) {
                        String ragContext = ragKnowledgeService.buildKnowledgeContext(message, ctx.getPersona());
                        if (ragContext != null && !ragContext.isBlank()) {
                            String sopAnswer = chatbotAiClient.generateGroundedSopAnswer(
                                    message, ctx, ragContext, historyEntities, guard.highFrustration());
                            if (sopAnswer != null && !sopAnswer.isBlank()) {
                                opsResponse.setMessage(sopAnswer + "\n\n---\n" + opsResponse.getMessage());
                            }
                        }
                    }
                    response = opsResponse;
                } else {
                    String ragContext = ragKnowledgeService.buildKnowledgeContext(message, ctx.getPersona());
                    String answer = chatbotAiClient.generateAnswer(
                            message, ctx, ragContext, "", historyEntities, guard.highFrustration());
                    if (answer == null) {
                        answer = chatbotAiClient.generateAnswer(message, ragContext, "", historyEntities);
                    }
                    response = ChatbotMessageResponse.text((answer != null && !answer.isBlank())
                            ? answer
                            : personaResolver.buildConfig(ctx).getWelcomeMessage());
                }
                break;
            }

            case ASK_INFORMATION:
            case UNKNOWN:
            default: {
                String ragContext = ragKnowledgeService.buildKnowledgeContext(message, ctx.getPersona());
                String catalogContext = (ctx.getPersona().isBuyerOrGuest() && intent == AiIntentType.ASK_INFORMATION)
                        ? ragKnowledgeService.buildCatalogContext()
                        : "";
                String answer = chatbotAiClient.generateAnswer(
                        message, ctx, ragContext, catalogContext, historyEntities, guard.highFrustration());
                if (answer == null) {
                    answer = chatbotAiClient.generateAnswer(message, ragContext, catalogContext, historyEntities);
                }
                String reply = (answer != null && !answer.isBlank())
                        ? answer
                        : personaResolver.buildConfig(ctx).getWelcomeMessage();
                response = ChatbotMessageResponse.text(reply);
                break;
            }
        }

        // Nếu phát hiện người dùng đang rất bức xúc và chưa có thẻ hỗ trợ trực tiếp -> đính kèm thông tin CSKH (trừ Admin đang rà soát khiếu nại)
        if (guard.highFrustration() && !ctx.getPersona().isAdminFamily()
                && response != null && response.getHumanHandover() == null) {
            ChatbotMessageResponse handover = chatbotActionService.handleHumanHandover(ctx);
            if (handover != null && handover.getHumanHandover() != null) {
                response.setHumanHandover(handover.getHumanHandover());
            }
        }

        enrichResponse(response, ctx, defaultQuickReplies);

        // 7. Persist assistant reply (both text & rich card payload) to chat history
        if (user != null && response != null && response.getMessage() != null) {
            saveChatRecord(user, "assistant", response);
        }

        if (userId != null && response != null) {
            if (ctx.getPersona().isBuyerOrGuest() && response.getItemOptions() != null && !response.getItemOptions().isEmpty()) {
                pendingSelections.remember(userId, response.getItemOptions());
            } else {
                pendingSelections.clear(userId);
            }
        }

        return adaptForClient(response, request.getClient());
    }

    private static boolean isProceduralQuestion(String message) {
        if (message == null) return false;
        String lower = message.toLowerCase();
        return lower.contains("quy trình") || lower.contains("hướng dẫn") || lower.contains("làm sao")
                || lower.contains("thế nào") || lower.contains("như thế nào") || lower.contains("quy định")
                || lower.contains("biểu phí") || lower.contains("giới hạn") || lower.contains("shortfall")
                || lower.contains("tại sao") || lower.contains("quét qr") || lower.contains("cân đo");
    }

    private ChatbotMessageResponse handleSearchItem(AiDetectedIntent detectedIntent, String message) {
        String rawKw = detectedIntent.getKeyword();
        if (rawKw == null || rawKw.isBlank()) {
            rawKw = message;
        }
        String cleanedKw = GeminiChatbotAiClient.cleanSearchKeyword(rawKw);
        if (cleanedKw.isBlank()) {
            cleanedKw = GeminiChatbotAiClient.cleanSearchKeyword(message);
        }

        boolean isComboSearch = (rawKw != null && rawKw.toLowerCase().contains("combo"))
                || (message != null && message.toLowerCase().contains("combo"))
                || detectedIntent.getItemType() == AiItemType.BUILD_COMBO;

        AiItemType searchType = isComboSearch ? AiItemType.BUILD_COMBO
                : (detectedIntent.getItemType() != null ? detectedIntent.getItemType() : AiItemType.PRODUCT);

        List<ChatbotMessageResponse.ItemOptionDto> items = chatbotActionService.searchItems(cleanedKw, searchType);

        if (items.isEmpty() && isComboSearch) {
            String subKw = cleanedKw.toLowerCase().replace("combo", "").trim();
            if (!subKw.isEmpty()) {
                items = chatbotActionService.searchItems(subKw, AiItemType.BUILD_COMBO);
            }
            if (items.isEmpty() && !subKw.isEmpty()) {
                items = chatbotActionService.searchItems(subKw, AiItemType.PRODUCT);
            }
        }

        if (items.isEmpty()) {
            List<ChatbotMessageResponse.ItemOptionDto> fallbackItems = isComboSearch
                    ? chatbotActionService.searchItems(null, AiItemType.BUILD_COMBO)
                    : Collections.emptyList();

            if (fallbackItems.isEmpty()) {
                fallbackItems = chatbotActionService.searchItems(null, AiItemType.PRODUCT);
            }

            if (!fallbackItems.isEmpty()) {
                String msg = (!cleanedKw.isEmpty())
                        ? "Hiện tại sàn CapNong chưa có sẵn " + (isComboSearch ? "gói combo '" : "nông sản '") + cleanedKw
                        + "'. Bạn có thể tham khảo các " + (isComboSearch ? "combo và " : "") + "nông sản tươi ngon khác đang có sẵn trên sàn hôm nay nhé:"
                        : "Hiện tại chưa tìm thấy sản phẩm theo yêu cầu. Gợi ý bạn một số " + (isComboSearch ? "combo và " : "") + "nông sản tươi ngon hôm nay:";
                return ChatbotMessageResponse.builder()
                        .type(AiResponseType.ITEM_OPTIONS)
                        .message(msg)
                        .itemOptions(fallbackItems.stream().limit(4).collect(Collectors.toList()))
                        .timestamp(LocalDateTime.now())
                        .build();
            }
            return ChatbotMessageResponse.text("Hiện tại sàn CapNong chưa có sản phẩm '" + cleanedKw + "'. Bạn hãy tham khảo các sản phẩm khác trên trang chủ nhé!");
        }

        String msg = (!cleanedKw.isEmpty())
                ? "CapNong gửi bạn danh sách " + (isComboSearch ? "gói combo" : "nông sản") + " tìm thấy cho '" + cleanedKw + "':"
                : "CapNong gửi bạn danh sách " + (isComboSearch ? "gói combo" : "nông sản") + " đang có sẵn:";
        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ITEM_OPTIONS)
                .message(msg)
                .itemOptions(items)
                .timestamp(LocalDateTime.now())
                .build();
    }

    private void enrichResponse(ChatbotMessageResponse response, ChatbotPersonaContext ctx, List<String> defaultQuickReplies) {
        if (response == null) return;
        if (response.getPersona() == null) {
            response.setPersona(ctx.getPersona().name());
        }
        if (response.getQuickReplies() == null || response.getQuickReplies().isEmpty()) {
            response.setQuickReplies(defaultQuickReplies);
        }
        if (response.getTimestamp() == null) {
            response.setTimestamp(LocalDateTime.now());
        }
    }

    private ChatbotMessageResponse selectFromPending(int userId, int position) {
        ChatbotMessageResponse.ItemOptionDto picked = pendingSelections.pick(userId, position);
        if (picked == null) {
            return ChatbotMessageResponse.text("Số bạn chọn không có trong danh sách vừa rồi. Bạn xem lại danh sách và chọn lại nhé!");
        }
        pendingSelections.clear(userId);
        return chatbotActionService.selectItemOption(picked.getItemId(), picked.getItemType(), picked.getOrderQuantity(), userId);
    }

    /** Cả Web và Mobile hiện đều hỗ trợ đầy đủ Meal Plan & Rich Cards. */
    private ChatbotMessageResponse adaptForClient(ChatbotMessageResponse response, ChatbotClient client) {
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChatHistoryResponse> getChatHistory(Integer userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user != null) {
            if (user.getStatus() == UserStatus.LOCKED) {
                throw new AppException(ErrorCode.USER_LOCKED);
            }
            if (user.getStatus() == UserStatus.INACTIVE) {
                throw new AppException(ErrorCode.USER_NOT_ACTIVE);
            }
        }

        List<ChatBot> latest = chatBotRepository.findTop50ByUser_IdOrderByCreatedAtDescIdDesc(userId);
        if (latest == null || latest.isEmpty()) {
            return Collections.emptyList();
        }
        List<ChatBot> chronological = new ArrayList<>(latest);
        Collections.reverse(chronological);
        return chronological.stream()
                .map(this::toHistoryResponse)
                .collect(Collectors.toList());
    }

    private ChatHistoryResponse toHistoryResponse(ChatBot entity) {
        AiResponseType resType = null;
        if (entity.getResponseType() != null && !entity.getResponseType().isBlank()) {
            try {
                resType = AiResponseType.valueOf(entity.getResponseType());
            } catch (IllegalArgumentException ignored) {}
        }
        ChatbotMessageResponse payload = null;
        if (entity.getPayloadJson() != null && !entity.getPayloadJson().isBlank()) {
            try {
                payload = objectMapper.readValue(entity.getPayloadJson(), ChatbotMessageResponse.class);
            } catch (Exception e) {
                log.debug("Could not deserialize chat payload id={}: {}", entity.getId(), e.getMessage());
            }
        }
        return new ChatHistoryResponse(
                entity.getId(),
                entity.getRole(),
                entity.getContent(),
                entity.getCreatedAt(),
                resType,
                payload
        );
    }

    @Override
    @Transactional
    public void clearChatHistory(Integer userId) {
        if (userId != null) {
            User user = userRepository.findById(userId).orElse(null);
            if (user != null) {
                if (user.getStatus() == UserStatus.LOCKED) {
                    throw new AppException(ErrorCode.USER_LOCKED);
                }
                if (user.getStatus() == UserStatus.INACTIVE) {
                    throw new AppException(ErrorCode.USER_NOT_ACTIVE);
                }
            }
            chatBotRepository.deleteByUser_Id(userId);
        }
    }

    private void saveChatRecord(User user, String role, ChatbotMessageResponse response) {
        String typeName = response.getType() != null ? response.getType().name() : AiResponseType.TEXT.name();
        String payloadJson = null;
        if (hasRichPayload(response)) {
            try {
                payloadJson = objectMapper.writeValueAsString(response);
                // Bảo vệ kích thước theo UTF-8 bytes (cột MEDIUMTEXT hỗ trợ tới 16MB)
                if (payloadJson.getBytes(StandardCharsets.UTF_8).length > 500_000) {
                    payloadJson = null;
                }
            } catch (Exception e) {
                log.warn("Failed to serialize chatbot payload: {}", e.getMessage());
            }
        }
        saveChatRecord(user, role, response.getMessage(), typeName, payloadJson);
    }

    private static boolean hasRichPayload(ChatbotMessageResponse r) {
        if (r == null || r.getType() == null || r.getType() == AiResponseType.ERROR) {
            return false;
        }
        return r.getType() != AiResponseType.TEXT || r.getHumanHandover() != null;
    }

    private void saveChatRecord(User user, String role, String content, String responseType, String payloadJson) {
        try {
            ChatBot chat = ChatBot.builder()
                    .user(user)
                    .role(role)
                    .content(content)
                    .responseType(responseType)
                    .payloadJson(payloadJson)
                    .createdAt(LocalDateTime.now())
                    .build();
            chatBotRepository.save(chat);
        } catch (Exception e) {
            log.error("Failed to save chatbot message record: {}", e.getMessage());
        }
    }
}
