package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.dto.request.CartAddRequest;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.dto.response.ReturnRequestResponse;
import com.sang.be_capnong.entity.Allergen;
import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.Product;
import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.entity.Role;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.entity.WalletTransaction;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.entity.UserAllergy;
import com.sang.be_capnong.enums.AiIntentType;
import com.sang.be_capnong.enums.AiItemType;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.WalletStatus;
import com.sang.be_capnong.enums.WalletTransactionType;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.ReturnRequestMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.CartService;
import com.sang.be_capnong.service.ChatbotAiClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatbotActionServiceImplTest {

    private static final int BUYER_ID = 7;

    @Mock ProductRepository productRepository;
    @Mock MysteryBoxRepository mysteryBoxRepository;
    @Mock CartService cartService;
    @Mock OrderRepository orderRepository;
    @Mock OrderDetailRepository orderDetailRepository;
    @Mock UserRepository userRepository;
    @Mock VoucherRepository voucherRepository;
    @Mock VoucherUserRepository voucherUserRepository;
    @Mock UserAllergyRepository userAllergyRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock SavedAddressRepository savedAddressRepository;
    @Mock BuildComboRepository buildComboRepository;
    @Mock ChatbotAiClient chatbotAiClient;
    @Mock ChatbotSupportProperties supportProperties;
    @Mock WalletRepository walletRepository;
    @Mock WalletTransactionRepository walletTransactionRepository;
    @Mock ReturnRequestRepository returnRequestRepository;
    @Mock ReturnRequestMapper returnRequestMapper;
    @Mock UserBankAccountRepository userBankAccountRepository;
    @Mock UserHealthConditionRepository userHealthConditionRepository;
    @Mock BuildPlanRepository buildPlanRepository;

    @InjectMocks ChatbotActionServiceImpl service;

    private static User user(int id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private static Order order(int id, int buyerId, OrderStatus status) {
        Order order = new Order();
        order.setOrderId(id);
        order.setBuyer(user(buyerId));
        order.setStatus(status);
        order.setTotalAmount(BigDecimal.valueOf(120000));
        return order;
    }

    private static Product product(int id, String name, String unit) {
        Product product = new Product();
        product.setProductId(id);
        product.setProductName(name);
        product.setUnit(unit);
        product.setSellingPrice(BigDecimal.valueOf(100000));
        product.setStockQuantity(50);
        product.setStatus("ACTIVE");
        return product;
    }

    @SuppressWarnings("unchecked")
    private void catalogReturns(Product... products) {
        Page<Product> page = new PageImpl<>(List.of(products));
        when(productRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
    }

    private static AiDetectedIntent buy(String name, Double quantity, String unit) {
        return AiDetectedIntent.builder()
                .intent(AiIntentType.BUY_ITEM)
                .itemType(AiItemType.PRODUCT)
                .buyItems(List.of(AiDetectedIntent.ItemBuyCommand.builder().name(name).quantity(quantity).unit(unit).build()))
                .build();
    }

    @Test
    @DisplayName("Hủy đơn: không lộ thông tin đơn của người khác")
    void cancelOrderNguoiKhac() {
        when(orderRepository.findById(99)).thenReturn(Optional.of(order(99, 1, OrderStatus.PENDING)));

        ChatbotMessageResponse res = service.cancelOrder(99, BUYER_ID);

        assertNull(res.getOrderCancel());
        assertEquals(AiResponseType.NAVIGATION, res.getType());
        assertFalse(res.getMessage().contains("PENDING"));
    }

    @Test
    @DisplayName("Hủy đơn: tài khoản chưa có đơn thì không tạo đơn giả")
    void cancelOrderKhongCoDon() {
        when(orderRepository.findByBuyer_Id(eq(BUYER_ID), any())).thenReturn(Page.empty());

        ChatbotMessageResponse res = service.cancelOrder(null, BUYER_ID);

        assertNull(res.getOrderCancel());
        assertFalse(res.getMessage().contains("#15"));
    }

    @Test
    @DisplayName("Hủy đơn: chỉ có số tiền hoàn khi đơn đã thanh toán")
    void cancelOrderHoanTien() {
        when(orderRepository.findById(5)).thenReturn(Optional.of(order(5, BUYER_ID, OrderStatus.PENDING)));
        assertNull(service.cancelOrder(5, BUYER_ID).getOrderCancel().getRefundAmount());

        when(orderRepository.findById(6)).thenReturn(Optional.of(order(6, BUYER_ID, OrderStatus.PAID)));
        assertEquals(BigDecimal.valueOf(120000), service.cancelOrder(6, BUYER_ID).getOrderCancel().getRefundAmount());
    }

    @Test
    @DisplayName("Tra đơn: mã đơn không thuộc tài khoản thì báo không tìm thấy, không trả đơn khác")
    void trackOrderNguoiKhac() {
        when(orderRepository.findById(99)).thenReturn(Optional.of(order(99, 1, OrderStatus.SHIPPING)));

        ChatbotMessageResponse res = service.trackOrder(99, BUYER_ID);

        assertNull(res.getOrderTracking());
        assertEquals("/orders", res.getNavigation().getUrl());
        verify(orderRepository, never()).findByBuyer_Id(anyInt(), any());
    }

    @Test
    @DisplayName("Mua hàng: 500g với sản phẩm bán theo kg thì không thêm vào giỏ")
    void buy500g() {
        catalogReturns(product(1, "Gừng", "kg"));

        ChatbotMessageResponse res = service.buyItems(buy("gừng", 500d, "g"), BUYER_ID);

        verify(cartService, never()).addToCart(any());
        assertEquals(AiResponseType.ITEM_OPTIONS, res.getType());
        assertEquals(1, res.getItemOptions().size());
        assertNull(res.getItemOptions().get(0).getOrderQuantity());
    }

    @Test
    @DisplayName("Mua hàng: đúng đơn vị thì thêm đúng số lượng vào giỏ")
    void buyDungSoLuong() {
        catalogReturns(product(1, "Cà chua", "kg"));

        ChatbotMessageResponse res = service.buyItems(buy("cà chua", 2d, "kg"), BUYER_ID);

        ArgumentCaptor<CartAddRequest> captor = ArgumentCaptor.forClass(CartAddRequest.class);
        verify(cartService).addToCart(captor.capture());
        assertEquals(2, captor.getValue().getQuantity());
        assertEquals(AiResponseType.CART_UPDATED, res.getType());
    }

    @Test
    @DisplayName("Mua hàng: xử lý tất cả các món và báo món không tìm thấy")
    @SuppressWarnings("unchecked")
    void buyNhieuMon() {
        when(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(product(1, "Cà chua", "kg"))))
                .thenReturn(new PageImpl<>(List.of(product(2, "Rau muống", "bó"))))
                .thenReturn(Page.empty())
                .thenReturn(Page.empty());

        AiDetectedIntent intent = AiDetectedIntent.builder()
                .intent(AiIntentType.BUY_ITEM)
                .itemType(AiItemType.PRODUCT)
                .buyItems(List.of(
                        AiDetectedIntent.ItemBuyCommand.builder().name("cà chua").quantity(2d).unit("kg").build(),
                        AiDetectedIntent.ItemBuyCommand.builder().name("rau muống").quantity(1d).unit("bó").build(),
                        AiDetectedIntent.ItemBuyCommand.builder().name("sầu riêng").quantity(1d).build()))
                .build();

        ChatbotMessageResponse res = service.buyItems(intent, BUYER_ID);

        verify(cartService, times(2)).addToCart(any());
        assertTrue(res.getMessage().contains("sầu riêng"));
        assertEquals(AiResponseType.CART_UPDATED, res.getType());
    }

    @Test
    @DisplayName("Mua hàng: nhiều loại khớp thì giữ số lượng khách đã nói trên từng lựa chọn")
    void buyNhieuLoai() {
        catalogReturns(product(1, "Cà chua bi", "kg"), product(2, "Cà chua thường", "kg"));

        ChatbotMessageResponse res = service.buyItems(buy("cà chua", 2d, "kg"), BUYER_ID);

        verify(cartService, never()).addToCart(any());
        assertEquals(2, res.getItemOptions().get(0).getOrderQuantity());
        assertFalse(res.getMessage().contains("số nguyên"));
    }

    @Test
    @DisplayName("Mua hàng: 1.5kg mà có nhiều loại khớp thì không thêm vào giỏ và báo chỉ thêm được số nguyên")
    void buySoLeNhieuLoai() {
        catalogReturns(product(1, "Cà chua bi", "kg"), product(2, "Combo canh chua", "combo"));

        ChatbotMessageResponse res = service.buyItems(buy("cà chua", 1.5d, "kg"), BUYER_ID);

        verify(cartService, never()).addToCart(any());
        assertEquals(AiResponseType.ITEM_OPTIONS, res.getType());
        assertNull(res.getItemOptions().get(0).getOrderQuantity());
        assertTrue(res.getMessage().contains("1.5 kg"));
        assertTrue(res.getMessage().contains("số nguyên"));
    }

    @Test
    @DisplayName("Mua hàng: 2kg với cả loại bán theo kg và combo thì chỉ báo cho loại không quy đổi được")
    void buyNhieuLoaiKhacDonVi() {
        catalogReturns(product(1, "Cà chua bi", "kg"), product(2, "Combo canh chua", "combo"));

        ChatbotMessageResponse res = service.buyItems(buy("cà chua", 2d, "kg"), BUYER_ID);

        assertEquals(2, res.getItemOptions().get(0).getOrderQuantity());
        assertNull(res.getItemOptions().get(1).getOrderQuantity());
        assertTrue(res.getMessage().contains("Một số loại"));
    }

    @Test
    @DisplayName("Mua hàng: hết hàng thì trả ERROR kèm lý do, không ném exception")
    void buyHetHang() {
        catalogReturns(product(1, "Cà chua", "kg"));
        when(cartService.addToCart(any())).thenThrow(new AppException(ErrorCode.OUT_OF_STOCK));

        ChatbotMessageResponse res = service.buyItems(buy("cà chua", 2d, "kg"), BUYER_ID);

        assertEquals(AiResponseType.ERROR, res.getType());
        assertTrue(res.getMessage().contains("không đủ hàng"));
    }

    @Test
    @DisplayName("Giá: không áp giảm giá ngoài khoảng ngày khuyến mãi")
    void giaKhuyenMai() {
        Product expired = product(1, "Cà chua", "kg");
        expired.setDiscountPercent(50);
        expired.setDiscountStartDate(LocalDateTime.now().minusDays(10));
        expired.setDiscountEndDate(LocalDateTime.now().minusDays(1));
        Product active = product(2, "Khoai", "kg");
        active.setDiscountPercent(50);
        active.setDiscountStartDate(LocalDateTime.now().minusDays(1));
        active.setDiscountEndDate(LocalDateTime.now().plusDays(1));
        catalogReturns(expired, active);

        List<ChatbotMessageResponse.ItemOptionDto> items = service.searchItems(null, AiItemType.PRODUCT);

        assertEquals(0, BigDecimal.valueOf(100000).compareTo(items.get(0).getSalePrice()));
        assertEquals(0, BigDecimal.valueOf(50000).compareTo(items.get(1).getSalePrice()));
    }

    @Test
    @DisplayName("Giải cứu: chỉ lấy sản phẩm đang giảm giá thật, đúng tên trường client đọc")
    void flashRescue() {
        Product sale = product(2, "Khoai", "kg");
        sale.setDiscountPercent(30);
        sale.setDiscountStartDate(LocalDateTime.now().minusDays(1));
        sale.setDiscountEndDate(LocalDateTime.now().plusDays(1));
        catalogReturns(product(1, "Cà chua", "kg"), sale);

        ChatbotMessageResponse res = service.getFlashRescueItems();

        assertEquals(1, res.getFlashRescue().getItems().size());
        assertEquals(30, res.getFlashRescue().getDiscountRate());
        assertNotNull(res.getFlashRescue().getTitle());
        assertNotNull(res.getFlashRescue().getDescription());
    }

    @Test
    @DisplayName("Giải cứu: không có sản phẩm giảm giá thì không tự gán mức giảm")
    void flashRescueTrong() {
        catalogReturns(product(1, "Cà chua", "kg"));

        ChatbotMessageResponse res = service.getFlashRescueItems();

        assertNull(res.getFlashRescue());
        assertEquals(AiResponseType.NAVIGATION, res.getType());
    }

    @Test
    @DisplayName("Mẹo phí ship: khách chưa đăng nhập vẫn nhận câu trả lời, không đọc giỏ hàng")
    void shippingTipsKhach() {
        ChatbotMessageResponse res = service.getShippingTips(null);

        verify(cartService, never()).getMyCart();
        assertEquals(AiResponseType.SHIPPING_TIPS, res.getType());
    }

    private static User withRole(int id, String role) {
        User u = user(id);
        Role r = new Role();
        r.setName(role);
        u.setRole(r);
        return u;
    }

    @Test
    @DisplayName("Ví: trả đúng tên trường client đọc và che số tài khoản")
    void walletInfo() {
        User buyer = withRole(BUYER_ID, "BUYER");
        buyer.setBankName("VCB");
        buyer.setBankAccount("0123456789");
        when(userRepository.findById(BUYER_ID)).thenReturn(Optional.of(buyer));

        ChatbotMessageResponse.WalletInfoDto dto = service.getWalletInfo(BUYER_ID).getWalletInfo();

        assertNotNull(dto.getWalletStatus());
        assertNotNull(dto.getMessage());
        assertEquals("VCB", dto.getLinkedBankName());
        assertEquals("**** 6789", dto.getLinkedBankAccount());
    }

    @Test
    @DisplayName("Ví: lấy số dư, tiền tạm giữ và giao dịch gần nhất từ ví thật của Khách mua")
    void walletInfoSoDuThat() {
        when(userRepository.findById(BUYER_ID)).thenReturn(Optional.of(withRole(BUYER_ID, "BUYER")));
        Wallet wallet = Wallet.builder().walletId(7).type("BUYER").status(WalletStatus.ACTIVE)
                .totalBalance(BigDecimal.valueOf(50000)).frozenBalance(BigDecimal.valueOf(20000)).build();
        when(walletRepository.findFirstByUser_IdAndType(BUYER_ID, "BUYER")).thenReturn(Optional.of(wallet));
        WalletTransaction refund = new WalletTransaction();
        refund.setType(WalletTransactionType.BUYER_REFUND);
        refund.setAmount(BigDecimal.valueOf(50000));
        refund.setDescription("Hoàn tiền yêu cầu #3");
        when(walletTransactionRepository.findByWallet_WalletIdOrderByCreatedAtDescIdDesc(eq(7), any()))
                .thenReturn(new PageImpl<>(List.of(refund)));

        ChatbotMessageResponse.WalletInfoDto dto = service.getWalletInfo(BUYER_ID).getWalletInfo();

        assertEquals(BigDecimal.valueOf(50000), dto.getBalance());
        assertEquals(BigDecimal.valueOf(20000), dto.getFrozenBalance());
        assertEquals("BUYER", dto.getWalletType());
        assertEquals(1, dto.getRecentTransactions().size());
        assertFalse(dto.getRecentTransactions().get(0).isHold());
        assertEquals("/my-wallet", dto.getNavigationUrl());
    }

    @Test
    @DisplayName("Ví: chưa có ví thì báo số dư 0 và không tạo ví mới")
    void walletInfoChuaCoVi() {
        when(userRepository.findById(BUYER_ID)).thenReturn(Optional.of(withRole(BUYER_ID, "SHIPPER")));
        when(walletRepository.findFirstByUser_IdAndType(BUYER_ID, "SHIPPER")).thenReturn(Optional.empty());

        ChatbotMessageResponse.WalletInfoDto dto = service.getWalletInfo(BUYER_ID).getWalletInfo();

        assertEquals(BigDecimal.ZERO, dto.getBalance());
        assertEquals("SHIPPER", dto.getWalletType());
        assertNull(dto.getLoyaltyPoints());
        verify(walletRepository, never()).save(any());
    }

    private static Order delivered(int id, LocalDateTime deliveredAt) {
        Order o = order(id, BUYER_ID, OrderStatus.DELIVERED);
        o.setDeliveredAt(deliveredAt);
        return o;
    }

    @Test
    @DisplayName("Trả hàng: đơn giao trong 24 giờ thì gợi ý mở đơn đó để gửi yêu cầu")
    void returnTrongHan() {
        when(returnRequestRepository.findByBuyer_Id(eq(BUYER_ID), any())).thenReturn(Page.empty());
        when(orderRepository.findByBuyer_Id(eq(BUYER_ID), any()))
                .thenReturn(new PageImpl<>(List.of(delivered(12, LocalDateTime.now().minusHours(3)))));

        ChatbotMessageResponse.ReturnGuidanceDto dto = service.handleReturnGuidance(BUYER_ID).getReturnGuidance();

        assertEquals(12, dto.getOrderId());
        assertEquals("/orders?orderId=12", dto.getActionUrl());
        assertNotNull(dto.getReturnDeadline());
    }

    @Test
    @DisplayName("Trả hàng: quá 24 giờ thì không gợi ý đơn, kèm trạng thái yêu cầu đang xử lý")
    void returnQuaHan() {
        ReturnRequest entity = new ReturnRequest();
        when(returnRequestRepository.findByBuyer_Id(eq(BUYER_ID), any())).thenReturn(new PageImpl<>(List.of(entity)));
        when(returnRequestMapper.toResponse(entity)).thenReturn(ReturnRequestResponse.builder()
                .returnId(3).orderId(9).productName("Cà chua").status(ReturnStatus.DISPUTED).build());
        when(orderRepository.findByBuyer_Id(eq(BUYER_ID), any()))
                .thenReturn(new PageImpl<>(List.of(delivered(9, LocalDateTime.now().minusHours(30)))));

        ChatbotMessageResponse res = service.handleReturnGuidance(BUYER_ID);
        ChatbotMessageResponse.ReturnGuidanceDto dto = res.getReturnGuidance();

        assertNull(dto.getOrderId());
        assertEquals("/orders?tab=REFUND", dto.getActionUrl());
        assertEquals("CapNong đang xem xét", dto.getLatestReturn().getStatusLabel());
        assertTrue(dto.getLatestReturn().isActive());
        assertTrue(res.getMessage().contains("#3"));
    }

    @Test
    @DisplayName("Trả hàng: khách chưa đăng nhập thì chỉ hiện chính sách và nút đăng nhập")
    void returnKhach() {
        ChatbotMessageResponse.ReturnGuidanceDto dto = service.handleReturnGuidance(null).getReturnGuidance();

        assertEquals("/login", dto.getActionUrl());
        assertTrue(dto.getPolicyContent().contains("24 giờ"));
        verifyNoInteractions(returnRequestRepository);
    }

    @Test
    @DisplayName("Hỗ trợ: chưa cấu hình kênh nào thì không đưa số điện thoại hay link")
    void handoverKhongCauHinh() {
        ChatbotMessageResponse.HumanHandoverDto dto = service.handleHumanHandover().getHumanHandover();

        assertNull(dto.getHotline());
        assertNull(dto.getZaloUrl());
        assertTrue(dto.isTriggerP2pChat());
    }

    private void allergicTo(String name) {
        Allergen allergen = new Allergen();
        allergen.setName(name);
        UserAllergy allergy = new UserAllergy();
        allergy.setAllergen(allergen);
        when(userAllergyRepository.findByBuyer_Id(BUYER_ID)).thenReturn(List.of(allergy));
    }

    @Test
    @DisplayName("Công thức: không gợi ý món có tên trùng chất gây dị ứng")
    void recipeDiUng() {
        allergicTo("Nấm");
        when(chatbotAiClient.suggestRecipe(any(), any())).thenReturn(null);
        catalogReturns(product(1, "Nấm rơm", "kg"), product(2, "Cà chua", "kg"));

        ChatbotMessageResponse res = service.suggestRecipe("bắp cải", BUYER_ID);

        List<String> names = res.getRecipe().getMissingIngredients().stream().map(ChatbotMessageResponse.ItemOptionDto::getName).toList();
        assertFalse(names.contains("Nấm rơm"));
        assertTrue(names.contains("Cà chua"));
    }

    @Test
    @DisplayName("Thực đơn: lọc gợi ý theo dị ứng và không cam kết an toàn tuyệt đối")
    void mealPlanDiUng() {
        allergicTo("Bông cải");
        catalogReturns(product(1, "Bông cải xanh", "kg"), product(2, "Bí đao", "kg"));

        ChatbotMessageResponse res = service.bridgeMealPlan("tiểu đường", BUYER_ID);

        ChatbotMessageResponse.MealPlanBridgeDto dto = res.getMealPlanBridge();
        assertFalse(dto.getGoodProduce().contains("Bông cải xanh"));
        assertTrue(dto.getRecommendedProducts().stream().noneMatch(i -> i.getName().contains("Bông cải")));
        assertFalse(dto.getHealthAdvice().contains("an toàn tuyệt đối"));
        assertTrue(dto.getHealthAdvice().contains("kiểm tra kỹ"));
    }

    @Test
    @DisplayName("Handover theo persona: tắt P2P chat đối với Sub-Admin/System Admin/Shipper/Guest")
    void handoverByPersonaDisablesP2pForSubAdmins() {
        ChatbotMessageResponse hubRes = service.handleHumanHandover(
                ChatbotPersonaContext.builder().persona(com.sang.be_capnong.enums.ChatbotPersona.HUB_ADMIN).build());
        assertFalse(hubRes.getHumanHandover().isTriggerP2pChat());

        ChatbotMessageResponse campRes = service.handleHumanHandover(
                ChatbotPersonaContext.builder().persona(com.sang.be_capnong.enums.ChatbotPersona.CAMPAIGN_ADMIN).build());
        assertFalse(campRes.getHumanHandover().isTriggerP2pChat());

        ChatbotMessageResponse shopRes = service.handleHumanHandover(
                ChatbotPersonaContext.builder().persona(com.sang.be_capnong.enums.ChatbotPersona.SHOP).build());
        assertTrue(shopRes.getHumanHandover().isTriggerP2pChat());
    }

    @Test
    @DisplayName("RoleGuidance & WalletInfo: Admin không rơi vào GUEST và user null không bị coi là Admin")
    void adminGuidanceAndNullUserWalletIsolation() {
        User sysAdmin = withRole(99, "ADMIN");
        when(userRepository.findById(99)).thenReturn(Optional.of(sysAdmin));
        ChatbotMessageResponse adminGuide = service.getRoleGuidance("hướng dẫn", 99);
        assertEquals("SYSTEM_ADMIN", adminGuide.getRoleGuidance().getRole());
        assertFalse(adminGuide.getRoleGuidance().getTitle().contains("Hợp Tác"));

        when(userRepository.findById(404)).thenReturn(Optional.empty());
        ChatbotMessageResponse missingWallet = service.getWalletInfo(404);
        assertEquals(AiResponseType.NAVIGATION, missingWallet.getType());
        assertEquals("LOGIN", missingWallet.getNavigation().getRouteKey());
    }

    @Test
    @DisplayName("Hủy đơn: cho phép hủy khi ở READY hoặc CONFIRMED thanh toán online và trả đúng số tiền hoàn")
    void cancelOrderAllowsReadyAndPaidConfirmed() {
        Order readyPayos = order(101, BUYER_ID, OrderStatus.READY);
        readyPayos.setPaymentMethod("PAYOS");
        readyPayos.setTotalAmount(BigDecimal.valueOf(120000));
        when(orderRepository.findById(101)).thenReturn(Optional.of(readyPayos));

        ChatbotMessageResponse.OrderCancelDto readyDto = service.cancelOrder(101, BUYER_ID).getOrderCancel();
        assertTrue(readyDto.isCanCancel());
        assertEquals("READY", readyDto.getOrderStatus());
        assertEquals(BigDecimal.valueOf(120000), readyDto.getRefundAmount());

        Order confirmedWallet = order(102, BUYER_ID, OrderStatus.CONFIRMED);
        confirmedWallet.setPaymentMethod("WALLET");
        confirmedWallet.setTotalAmount(BigDecimal.valueOf(80000));
        when(orderRepository.findById(102)).thenReturn(Optional.of(confirmedWallet));

        ChatbotMessageResponse.OrderCancelDto confirmedDto = service.cancelOrder(102, BUYER_ID).getOrderCancel();
        assertTrue(confirmedDto.isCanCancel());
        assertEquals(BigDecimal.valueOf(80000), confirmedDto.getRefundAmount());
    }

    @Test
    @DisplayName("Thực đơn: tự đọc bệnh lý đã lưu trong hồ sơ trước khi chọn mẫu thực đơn")
    void bridgeMealPlanUsesSavedHealthCondition() {
        when(userHealthConditionRepository.findConditionNamesByBuyerId(BUYER_ID)).thenReturn(List.of("Tiểu đường"));
        catalogReturns(product(2, "Bí đao", "kg"));

        ChatbotMessageResponse res = service.bridgeMealPlan("gợi ý thực đơn cho tôi", BUYER_ID);

        assertTrue(res.getMealPlanBridge().getConditionName().contains("Tiểu Đường"));
    }

    @Test
    @DisplayName("Guest hỏi hợp tác: bao gồm cả hướng dẫn đăng ký Shop và Shipper")
    void guestDualPartnerGuidanceCoversShopAndShipper() {
        ChatbotMessageResponse res = service.getRoleGuidance("tôi muốn đăng ký làm shop hoặc tài xế", null);

        assertNotNull(res.getRoleGuidance());
        assertTrue(res.getRoleGuidance().getGuidance().contains("Nhà vườn"));
        assertTrue(res.getRoleGuidance().getGuidance().contains("Tài xế"));
    }
}
