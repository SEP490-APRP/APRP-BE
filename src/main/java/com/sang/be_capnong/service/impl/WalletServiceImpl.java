package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.wallet.BankAccountCreateRequest;
import com.sang.be_capnong.dto.response.wallet.BankAccountResponse;
import com.sang.be_capnong.dto.response.wallet.OrderSettlementResponse;
import com.sang.be_capnong.dto.response.wallet.RefundDueResponse;
import com.sang.be_capnong.dto.response.wallet.WalletResponse;
import com.sang.be_capnong.dto.response.wallet.WalletTransactionResponse;
import com.sang.be_capnong.dto.request.wallet.WalletTopupCreateRequest;
import com.sang.be_capnong.dto.response.wallet.WalletTopupResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkResponse;
import vn.payos.model.v2.paymentRequests.PaymentLink;
import vn.payos.model.v2.paymentRequests.PaymentLinkStatus;

/**
 * Quyết toán ví theo đặc tả CapNong:
 * - Phí dịch vụ nông dân: {farmerFeeRate} x (tiền hàng - voucher shop), trừ vào tiền Shop nhận.
 * - Phí dịch vụ shipper: {shipperFeeRate} x cước giao hàng, trừ vào tiền Shipper nhận.
 * - Voucher shop: Shop chịu. Voucher sàn (giảm tiền hàng / freeship): sàn bù, Shop và Shipper nhận đủ.
 * Chia tiền khi đơn COMPLETED. Bất biến: buyerPaid = shopReceive + shipperReceive + platformReceive + refundAmount.
 *
 * Tiền tạm giữ (frozenBalance): Shop + Sàn thấy phần của mình ngay khi tiền vào sàn
 * (PayOS PAID, COD lúc Shipper thu tiền mặt); Shipper thấy cước ngay khi nhận đơn.
 * Khi COMPLETED tiền tạm giữ được giữ lại 24h (trùng thời hạn hoàn hàng của Buyer) rồi mới gỡ và cộng vào số dư rút được;
 * huỷ / thất bại thì gỡ bỏ. Khi có khiếu nại/hoàn trả, tiền hoàn được chuyển vào ví Buyer và trừ tiền tạm giữ tương ứng của Shop.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WalletServiceImpl implements WalletService {

    public static final String TYPE_SHOP = "SHOP";
    public static final String TYPE_SHIPPER = "SHIPPER";
    public static final String TYPE_PLATFORM = "PLATFORM";
    public static final String TYPE_BUYER = "BUYER";
    /** Ví giới thiệu của Buyer (đặc tả: Social Commerce & Referral Wallet) */
    public static final String TYPE_REFERRAL = "REFERRAL";

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final VoucherUsageRepository voucherUsageRepository;
    private final UserRepository userRepository;
    private final WithdrawRequestRepository withdrawRequestRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final WalletTopupRepository walletTopupRepository;
    private final PaymentRepository paymentRepository;
    private final CheckoutBatchRepository checkoutBatchRepository;
    private final ImageRepository imageRepository;
    private final UserBankAccountRepository userBankAccountRepository;
    private final NotificationService notificationService;
    private final PayOS payOS;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.context.annotation.Lazy
    private WalletService selfWalletService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TransactionTemplate transactionTemplate;

    @Value("${capnong.wallet.min-topup:10000}")
    private BigDecimal minTopup;

    @Value("${capnong.wallet.max-topup:20000000}")
    private BigDecimal maxTopup;

    @Value("${payos.return-url:http://localhost:3000/payment/result}")
    private String defaultReturnUrl;

    @Value("${payos.cancel-url:http://localhost:3000/payment/result}")
    private String defaultCancelUrl;

    /** Số tiền rút tối thiểu mỗi lệnh */
    @Value("${capnong.wallet.min-withdraw:50000}")
    private BigDecimal minWithdraw;

    @Value("${capnong.wallet.farmer-fee-rate:0.10}")
    private BigDecimal farmerFeeRate;

    @Value("${capnong.wallet.shipper-fee-rate:0.03}")
    private BigDecimal shipperFeeRate;

    // ───────────────────────────── Người mua trả bằng ví ─────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getBuyerWalletBalance(User buyer) {
        if (buyer == null) return BigDecimal.ZERO;
        return walletRepository.findFirstByUser_IdAndType(buyer.getId(), TYPE_BUYER)
                .or(() -> walletRepository.findFirstByUser_IdAndType(buyer.getId(), TYPE_REFERRAL))
                .map(w -> nz(w.getTotalBalance()).subtract(nz(w.getFrozenBalance())).max(BigDecimal.ZERO))
                .orElse(BigDecimal.ZERO);
    }

    @Override
    @Transactional
    public void payOrderFromWallet(Order order, BigDecimal amount) {
        BigDecimal amt = money(nz(amount));
        if (amt.signum() <= 0 || order.getBuyer() == null) return;
        Wallet wallet = getOrCreateWallet(order.getBuyer(), TYPE_BUYER);
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        BigDecimal available = nz(locked.getTotalBalance()).subtract(nz(locked.getFrozenBalance()));
        if (available.compareTo(amt) < 0) {
            throw new AppException(ErrorCode.WALLET_INSUFFICIENT_BALANCE);
        }
        credit(locked, order, WalletTransactionType.ORDER_WALLET_PAYMENT, amt.negate(),
                "Đơn #" + order.getOrderId() + ": thanh toán bằng ví " + vnd(amt));
        order.setWalletPaidAmount(amt);
        orderRepository.save(order);
    }

    @Override
    @Transactional
    public void refundOrderWalletPayment(int orderId, String reason) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        BigDecimal paid = nz(order.getWalletPaidAmount());
        if (paid.signum() <= 0 || order.getWalletRefundedAt() != null || order.getBuyer() == null) return;
        credit(getOrCreateWallet(order.getBuyer(), TYPE_BUYER), order, WalletTransactionType.ORDER_WALLET_REFUND, paid,
                "Đơn #" + orderId + ": " + reason + ", hoàn " + vnd(paid) + " đã trả bằng ví");
        order.setWalletRefundedAt(LocalDateTime.now());
        orderRepository.save(order);
    }

    /** Số còn phải thu qua COD / PayOS sau khi trừ phần đã trả bằng ví */
    private static BigDecimal amountDue(Order order) {
        return nz(order.getTotalAmount()).subtract(nz(order.getWalletPaidAmount())).max(BigDecimal.ZERO);
    }

    // ───────────────────────────── Quyết toán ─────────────────────────────

    @Override
    @Transactional
    public OrderSettlementResponse settleOrder(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));

        if (order.getSettledAt() != null) {
            log.info("[Wallet] Order #{} already settled at {}, skip", orderId, order.getSettledAt());
            return buildSettlement(order);
        }
        if (order.getStatus() != OrderStatus.COMPLETED && order.getStatus() != OrderStatus.REFUNDED) {
            throw new AppException(ErrorCode.ORDER_NOT_SETTLEABLE);
        }

        // 1. Quy tắc giữ tiền shop 24h: Người mua có 24h sau khi nhận hàng để hoàn hàng
        // Tiền của shop phải tiếp tục giữ ở frozenBalance cho đến khi hết 24h kể từ deliveredAt/completedAt
        // (kể cả khi người mua đã bấm "Đã nhận hàng", vì vẫn được tạo ReturnRequest trong 24h).
        // Chỉ giải phóng quyết toán sớm khi Admin chủ động gọi quyết toán.
        boolean isExplicitAdmin = false;
        try {
            User me = currentUser();
            isExplicitAdmin = hasRole(me, "ADMIN");
        } catch (Exception ignored) {}

        LocalDateTime holdAnchor = order.getDeliveredAt() != null ? order.getDeliveredAt() : order.getCompletedAt();
        if (!isExplicitAdmin && order.getStatus() == OrderStatus.COMPLETED
                && holdAnchor != null && LocalDateTime.now().isBefore(holdAnchor.plusHours(24))) {
            log.info("[Wallet] Order #{} delivered/completed at {}. 24h return hold active until {}. Settle deferred.",
                    orderId, holdAnchor, holdAnchor.plusHours(24));
            return buildSettlement(order);
        }

        // 2. Không quyết toán nếu đơn hàng có yêu cầu hoàn trả đang mở
        boolean hasActiveReturn = returnRequestRepository.findByOrderDetail_Order_OrderId(orderId).stream()
                .anyMatch(r -> r.getStatus() != ReturnStatus.COMPLETED
                        && r.getStatus() != ReturnStatus.REJECTED
                        && r.getStatus() != ReturnStatus.CANCELLED
                        && r.getStatus() != ReturnStatus.RETURN_FAILED);
        if (hasActiveReturn) {
            log.info("[Wallet] Order #{} has active return requests, settle deferred until returns complete", orderId);
            return buildSettlement(order);
        }

        Split s = computeSplit(order);
        String ref = "Đơn #" + orderId;

        releaseHolds(order, WalletTransactionType.HOLD_RELEASED, ref + ": đơn hoàn tất, chuyển tiền tạm giữ sang số dư");

        Wallet shopWallet = getOrCreateWallet(order.getShop(), TYPE_SHOP);
        credit(shopWallet, order, WalletTransactionType.SHOP_INCOME, s.shopReceive,
                ref + ": tiền hàng " + vnd(s.goods) + (nz(order.getRefundAmount()).signum() > 0 ? " (đã trừ hoàn trả " + vnd(order.getRefundAmount()) + ")" : "")
                        + " - voucher shop " + vnd(s.shopVoucher)
                        + " - phí dịch vụ " + pct(farmerFeeRate) + " " + vnd(s.farmerFee));

        if (order.getShipper() != null && s.shipperReceive.signum() != 0 && order.getShipperPaidAt() == null) {
            Wallet shipperWallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
            credit(shipperWallet, order, WalletTransactionType.SHIPPER_INCOME, s.shipperReceive,
                    ref + ": cước giao " + vnd(s.shippingFee) + " - phí dịch vụ " + pct(shipperFeeRate) + " " + vnd(s.shipperFee));
            order.setShipperPaidAt(LocalDateTime.now());
        }

        Wallet platform = getPlatformWalletEntity();
        credit(platform, order, WalletTransactionType.PLATFORM_FARMER_FEE, s.farmerFee,
                ref + ": phí dịch vụ nông dân " + pct(farmerFeeRate));
        credit(platform, order, WalletTransactionType.PLATFORM_SHIPPER_FEE, s.shipperFee,
                ref + ": phí dịch vụ giao hàng " + pct(shipperFeeRate));
        credit(platform, order, WalletTransactionType.PLATFORM_FREESHIP_SUBSIDY, s.platformFreeship.negate(),
                ref + ": sàn bù voucher freeship");
        credit(platform, order, WalletTransactionType.PLATFORM_VOUCHER_SUBSIDY, s.platformVoucherSubsidy.negate(),
                ref + ": sàn bù voucher giảm tiền hàng");

        order.setSettledAt(LocalDateTime.now());
        if ("COD".equalsIgnoreCase(order.getPaymentMethod()) && order.getCodPaymentStatus() == null) {
            order.setCodPaymentStatus(CodPaymentStatus.CONFIRMED);
        }
        if (order.getShipper() != null && order.getShipperPaidAt() == null) {
            order.setShipperPaidAt(order.getSettledAt());
        }
        orderRepository.save(order);

        // Bắn sự kiện quyết toán đơn hàng để lắng nghe AFTER_COMMIT chia hoa hồng tiếp thị liên kết
        eventPublisher.publishEvent(new com.sang.be_capnong.event.OrderSettledEvent(order.getOrderId()));

        log.info("[Wallet] Settled order #{}: buyerPaid={}, shop={}, shipper={}, platform={}, refundAmount={}",
                orderId, s.buyerPaid, s.shopReceive, s.shipperReceive, s.platformReceive, order.getRefundAmount());
        return buildSettlement(order);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSettlementResponse getOrderSettlement(int orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        User me = currentUser();
        boolean admin = hasRole(me, "ADMIN") || hasRole(me, "STAFF");
        boolean isShop = order.getShop() != null && order.getShop().getId() == me.getId();
        boolean isShipper = order.getShipper() != null && order.getShipper().getId() == me.getId();
        boolean isBuyer = order.getBuyer() != null && order.getBuyer().getId() == me.getId();
        if (!admin && !isShop && !isShipper && !isBuyer) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
        return buildSettlement(order);
    }

    // ───────────────────────────── Tiền tạm giữ ─────────────────────────────

    @Override
    @Transactional
    public void holdShopAndPlatformIncome(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getSettledAt() != null || order.getShop() == null) {
            return;
        }
        Split s = computeSplit(order, true);
        String ref = "Đơn #" + orderId;
        hold(getOrCreateWallet(order.getShop(), TYPE_SHOP), order, WalletTransactionType.SHOP_INCOME_HOLD, s.shopReceive,
                ref + ": tạm giữ tiền hàng, nhận khi đơn hoàn tất");
        hold(getPlatformWalletEntity(), order, WalletTransactionType.PLATFORM_INCOME_HOLD, s.platformReceive,
                ref + ": tạm giữ phần sàn, nhận khi đơn hoàn tất");
    }

    @Override
    @Transactional
    public void holdShipperIncome(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getSettledAt() != null || order.getShipper() == null) {
            return;
        }
        Split s = computeSplit(order, true);
        hold(getOrCreateWallet(order.getShipper(), TYPE_SHIPPER), order, WalletTransactionType.SHIPPER_INCOME_HOLD, s.shipperReceive,
                "Đơn #" + orderId + ": tạm giữ cước giao, nhận khi đơn hoàn tất");
    }

    @Override
    @Transactional
    public void cancelHolds(int orderId, String reason) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getSettledAt() != null) {
            return;
        }
        releaseHolds(order, WalletTransactionType.HOLD_CANCELLED, "Đơn #" + orderId + ": " + reason + ", gỡ tiền tạm giữ");
    }

    @Override
    @Transactional
    public void settleFailedReturnOrder(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getSettledAt() != null || order.getShipperPaidAt() != null) {
            return;
        }

        // Tính trực tiếp từ shippingFee + freeship voucher của đơn (không gọi computeSplit vì status lúc này đã là FAILED)
        BigDecimal shippingFee = money(nz(order.getShippingFee()));
        BigDecimal platformFreeship = computePlatformFreeship(order).min(shippingFee);
        BigDecimal netShippingFee = shippingFee.subtract(platformFreeship).max(BigDecimal.ZERO);

        boolean hasShipper = order.getShipper() != null;
        BigDecimal shipperFee = hasShipper ? money(shippingFee.multiply(shipperFeeRate)) : BigDecimal.ZERO;
        BigDecimal shipperReceive = hasShipper ? shippingFee.subtract(shipperFee) : BigDecimal.ZERO;
        String ref = "Đơn #" + orderId;

        // 1. Trả cước giao & hoàn hàng cho Shipper (gỡ SHIPPER_INCOME_HOLD -> cộng SHIPPER_INCOME)
        if (hasShipper && shipperReceive.signum() > 0) {
            Wallet shipperWallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
            hold(shipperWallet, order, WalletTransactionType.HOLD_RELEASED, shipperReceive.negate(),
                    ref + ": hoàn hàng về shop thành công, chuyển cước giao sang số dư");
            creditWithIdempotency(shipperWallet, order, WalletTransactionType.SHIPPER_INCOME, shipperReceive,
                    ref + ": công giao & hoàn hàng " + vnd(shippingFee) + " - phí dịch vụ " + pct(shipperFeeRate) + " " + vnd(shipperFee),
                    "FAILED_RETURN_SHIPPER:" + orderId);
            order.setShipperPaidAt(LocalDateTime.now());
        }

        // 2. Gỡ các khoản tạm giữ còn lại của Shop và Sàn
        releaseHolds(order, WalletTransactionType.HOLD_CANCELLED,
                ref + ": giao thất bại đã hoàn hàng về shop, gỡ tiền tạm giữ");

        // 3. Luôn mở khóa ký quỹ COD (kể cả đơn COD có trả 1 phần bằng ví Buyer)
        releaseCodReserveInternal(order, "hoàn hàng về shop");

        // 4. Phân bổ nguồn tiền theo số tiền Buyer thực sự đã trả trước (PayOS + Ví)
        boolean isOnline = "PAYOS".equalsIgnoreCase(order.getPaymentMethod())
                || "TRANSFER".equalsIgnoreCase(order.getPaymentMethod());
        BigDecimal walletPaid = nz(order.getWalletPaidAmount());
        BigDecimal onlinePaid = isOnline ? amountDue(order) : BigDecimal.ZERO;
        BigDecimal prepaidPaid = onlinePaid.add(walletPaid).min(money(nz(order.getTotalAmount())));

        BigDecimal shippingRetained = prepaidPaid.min(netShippingFee);
        BigDecimal totalRefund = prepaidPaid.subtract(shippingRetained).max(BigDecimal.ZERO);

        if (hasShipper) {
            BigDecimal platformNet = shippingRetained.subtract(shipperReceive);
            if (platformNet.signum() > 0) {
                creditWithIdempotency(getPlatformWalletEntity(), order, WalletTransactionType.PLATFORM_SHIPPER_FEE, platformNet,
                        ref + ": phí dịch vụ / chênh lệch cước hoàn hàng",
                        "FAILED_RETURN_PLAT_FEE:" + orderId);
            } else if (platformNet.signum() < 0) {
                creditWithIdempotency(getPlatformWalletEntity(), order, WalletTransactionType.PLATFORM_FREESHIP_SUBSIDY, platformNet,
                        ref + ": sàn bù cước cho shipper (đơn hoàn hàng)",
                        "FAILED_RETURN_PLAT_SUB:" + orderId);
            }
        }

        if (totalRefund.signum() > 0 && order.getBuyer() != null) {
            BigDecimal walletRefundPart = walletPaid.min(totalRefund);
            if (walletRefundPart.signum() > 0 && order.getWalletRefundedAt() == null) {
                creditWithIdempotency(getOrCreateWallet(order.getBuyer(), TYPE_BUYER), order, WalletTransactionType.ORDER_WALLET_REFUND,
                        walletRefundPart, ref + ": hoàn hàng về shop, hoàn " + vnd(walletRefundPart) + " về ví",
                        "FAILED_RETURN_WALLET_REFUND:" + orderId);
                order.setWalletRefundedAt(LocalDateTime.now());
            }
            BigDecimal payosRefundPart = totalRefund.subtract(walletRefundPart).max(BigDecimal.ZERO);
            if (isOnline && payosRefundPart.signum() > 0) {
                order.setRefundAmount(nz(order.getRefundAmount()).add(payosRefundPart));
                order.setWalletRefundedAmount(nz(order.getWalletRefundedAmount()).add(payosRefundPart));
                order.setRefundReason("Giao thất bại đã hoàn hàng về shop (đã hoàn tiền hàng về ví)");
                creditWithIdempotency(getOrCreateWallet(order.getBuyer(), TYPE_BUYER), order, WalletTransactionType.BUYER_REFUND,
                        payosRefundPart, ref + ": hoàn tiền hàng về ví do giao thất bại (" + vnd(payosRefundPart) + ")",
                        "FAILED_RETURN_BUYER_REFUND:" + orderId);
            }
        }

        order.setSettledAt(LocalDateTime.now());
        orderRepository.save(order);
        log.info("[Wallet] Settled failed return order #{}: prepaid={}, shipper={}, refundAmount={}",
                orderId, prepaidPaid, shipperReceive, order.getRefundAmount());
    }

    private BigDecimal computePlatformFreeship(Order order) {
        if (voucherUsageRepository == null || order == null) return BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        List<VoucherUsage> usages = voucherUsageRepository.findByOrder(order);
        if (usages != null) {
            for (VoucherUsage u : usages) {
                Voucher v = u.getVoucher();
                boolean adminVoucher = v != null && (
                        (v.getShop() != null && v.getShop().getRole() != null && "ADMIN".equalsIgnoreCase(v.getShop().getRole().getName()))
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.PLATFORM
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.SYSTEM
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.WELCOME
                );
                if (adminVoucher && isShippingVoucher(v)) {
                    total = total.add(nz(u.getDiscountAmount()));
                }
            }
        }
        return money(total);
    }

    // ───────────────────────────── Hoàn tiền / Hoàn hàng ─────────────────────────────

    @Override
    @Transactional
    public void processReturnRefund(ReturnRequest returnRequest) {
        if (returnRequest == null || returnRequest.getOrderDetail() == null) {
            return;
        }
        Order refOrder = returnRequest.getOrderDetail().getOrder();
        if (refOrder == null) {
            return;
        }
        Order order = orderRepository.findByIdForUpdate(refOrder.getOrderId())
                .orElse(refOrder);

        BigDecimal refundAmt = money(nz(returnRequest.getRefundAmount()));
        if (refundAmt.signum() <= 0) {
            return;
        }

        User buyer = order.getBuyer();
        if (buyer == null) {
            log.error("[Wallet] Cannot refund return #{}: order #{} has no buyer", returnRequest.getReturnId(), order.getOrderId());
            return;
        }

        // 1. Hoàn tiền vào ví người mua (cộng totalBalance)
        Wallet buyerWallet = getOrCreateWallet(buyer, TYPE_BUYER);
        int refundPct = 100;
        if (returnRequest.getOrderDetail() != null && returnRequest.getOrderDetail().getUnitPrice() != null) {
            OrderDetail detail = returnRequest.getOrderDetail();
            BigDecimal unitPrice = detail.getUnitPrice();
            int qty = (detail.getQuantity() != null && detail.getQuantity() > 0) ? detail.getQuantity() : 1;
            BigDecimal itemTotal = unitPrice.multiply(BigDecimal.valueOf(qty));
            if (itemTotal.compareTo(BigDecimal.ZERO) > 0) {
                refundPct = Math.min(100, Math.max(1, refundAmt.divide(itemTotal, 2, RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(100)).intValue()));
            }
        }
        String buyerDesc = "Hoàn tiền yêu cầu #" + returnRequest.getReturnId() + " (Đơn #" + order.getOrderId() + " - hoàn " + refundPct + "%): +" + vnd(refundAmt);
        creditWithIdempotency(buyerWallet, order, WalletTransactionType.BUYER_REFUND, refundAmt, buyerDesc,
                "RET_BUYER_REFUND:" + returnRequest.getReturnId());

        // 2. Tính phần khấu trừ của Shop và Sàn từ số tiền hoàn này
        BigDecimal shopDeduct = money(refundAmt.multiply(BigDecimal.ONE.subtract(farmerFeeRate)));
        BigDecimal platformDeduct = refundAmt.subtract(shopDeduct);

        // Nếu đơn chưa quyết toán (đang giữ trong frozenBalance): trừ frozenBalance của Shop và Sàn
        if (order.getSettledAt() == null) {
            if (order.getShop() != null && shopDeduct.signum() > 0) {
                Wallet shopWallet = getOrCreateWallet(order.getShop(), TYPE_SHOP);
                deductHoldForRefund(shopWallet, order, WalletTransactionType.SHOP_REFUND_DEDUCT, shopDeduct,
                        "Đơn #" + order.getOrderId() + ": Trừ tiền tạm giữ do hoàn trả #" + returnRequest.getReturnId() + " (khách hoàn " + refundPct + "% - shop hoàn tiền hàng: " + vnd(shopDeduct) + ")");
            }
            if (platformDeduct.signum() > 0) {
                Wallet platform = getPlatformWalletEntity();
                deductHoldForRefund(platform, order, WalletTransactionType.PLATFORM_REFUND_DEDUCT, platformDeduct,
                        "Đơn #" + order.getOrderId() + ": Trừ tiền tạm giữ sàn do hoàn trả #" + returnRequest.getReturnId() + " (khách hoàn " + refundPct + "% - sàn giảm " + pct(farmerFeeRate) + " phí: " + vnd(platformDeduct) + ")");
            }
        } else {
            // Trường hợp hy hữu đơn đã quyết toán: trừ trực tiếp vào số dư totalBalance của Shop và Sàn
            if (order.getShop() != null && shopDeduct.signum() > 0) {
                Wallet shopWallet = getOrCreateWallet(order.getShop(), TYPE_SHOP);
                creditWithIdempotency(shopWallet, order, WalletTransactionType.SHOP_REFUND_DEDUCT, shopDeduct.negate(),
                        "Đơn #" + order.getOrderId() + ": Thu hồi tiền hàng do hoàn trả #" + returnRequest.getReturnId() + " (khách hoàn " + refundPct + "% - shop hoàn tiền hàng: " + vnd(shopDeduct) + ")",
                        "RET_SHOP_DEDUCT:" + returnRequest.getReturnId());
            }
            if (platformDeduct.signum() > 0) {
                Wallet platform = getPlatformWalletEntity();
                creditWithIdempotency(platform, order, WalletTransactionType.PLATFORM_REFUND_DEDUCT, platformDeduct.negate(),
                        "Đơn #" + order.getOrderId() + ": Giảm doanh thu sàn do hoàn trả #" + returnRequest.getReturnId() + " (khách hoàn " + refundPct + "% - sàn giảm " + pct(farmerFeeRate) + " phí: " + vnd(platformDeduct) + ")",
                        "RET_PLAT_DEDUCT:" + returnRequest.getReturnId());
            }
        }

        // 3. Xử lý trả cước cho Shipper giao hàng hoàn (nếu có shipper và có cước hoàn)
        if (returnRequest.getShipper() != null && returnRequest.getReturnShippingFee() != null
                && returnRequest.getReturnShippingFee().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal returnShipFee = money(returnRequest.getReturnShippingFee());
            BigDecimal shipperFeeDeduct = money(returnShipFee.multiply(shipperFeeRate));
            BigDecimal shipperIncome = returnShipFee.subtract(shipperFeeDeduct);

            Wallet shipperWallet = getOrCreateWallet(returnRequest.getShipper(), TYPE_SHIPPER);
            Wallet platform = getPlatformWalletEntity();

            if ("WALLET".equalsIgnoreCase(returnRequest.getShippingPaymentMethod())) {
                // Shop đã thanh toán cước hoàn từ ví sàn trước đó -> Sàn trả tiền cước vào ví cho Shipper
                creditWithIdempotency(shipperWallet, order, WalletTransactionType.SHIPPER_INCOME, shipperIncome,
                        "Cước giao hàng hoàn trả yêu cầu #" + returnRequest.getReturnId() + " (Đơn #" + order.getOrderId() + "): +" + vnd(shipperIncome),
                        "RET_SHIP_INC:" + returnRequest.getReturnId());
                creditWithIdempotency(platform, order, WalletTransactionType.PLATFORM_SHIPPER_FEE, shipperFeeDeduct,
                        "Phí dịch vụ giao hàng hoàn #" + returnRequest.getReturnId() + " (" + pct(shipperFeeRate) + "): +" + vnd(shipperFeeDeduct),
                        "RET_PLAT_SHIP_FEE:" + returnRequest.getReturnId());
            } else {
                // Shop thanh toán COD -> Shop đã trả tiền mặt trực tiếp cho Shipper khi shipper giao hàng hoàn tới shop.
                // Shipper đã nhận tiền mặt từ Shop, sàn chỉ thu phí dịch vụ giao hàng (dùng RETURN_SHIPPER_SERVICE_FEE để không làm lệch commissionWallet của Shipper)
                creditWithIdempotency(shipperWallet, order, WalletTransactionType.RETURN_SHIPPER_SERVICE_FEE, shipperFeeDeduct.negate(),
                        "Phí dịch vụ cước hoàn COD nhận tiền mặt yêu cầu #" + returnRequest.getReturnId() + " (" + pct(shipperFeeRate) + "): -" + vnd(shipperFeeDeduct),
                        "RET_SHIP_COD_FEE:" + returnRequest.getReturnId());
                creditWithIdempotency(platform, order, WalletTransactionType.PLATFORM_SHIPPER_FEE, shipperFeeDeduct,
                        "Phí dịch vụ giao hàng hoàn COD #" + returnRequest.getReturnId() + " (" + pct(shipperFeeRate) + "): +" + vnd(shipperFeeDeduct),
                        "RET_PLAT_SHIP_FEE:" + returnRequest.getReturnId());
            }
        }

        log.info("[Wallet] Processed return refund #{}: refunded {} to buyer #{}, deducted {} from shop #{}",
                returnRequest.getReturnId(), refundAmt, buyer.getId(), shopDeduct);
    }

    @Override
    @Transactional
    public void deductShopReturnShippingFee(ReturnRequest returnRequest) {
        if (returnRequest == null) return;
        Order order = returnRequest.getOrderDetail() != null ? returnRequest.getOrderDetail().getOrder() : null;
        User shop = returnRequest.getShop();
        if (shop == null) return;

        BigDecimal shipFee = money(nz(returnRequest.getReturnShippingFee()));
        if (shipFee.signum() <= 0) return;

        Wallet shopWallet = getOrCreateWallet(shop, TYPE_SHOP);
        Wallet locked = walletRepository.findByIdForUpdate(shopWallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));

        // KIỂM TRA SỐ DƯ KHẢ DỤNG
        if (nz(locked.getTotalBalance()).compareTo(shipFee) < 0) {
            log.warn("[Wallet] Shop #{} has insufficient balance to pay return shipping fee: balance={}, required={}",
                    shop.getId(), locked.getTotalBalance(), shipFee);
            throw new AppException(ErrorCode.RETURN_WALLET_INSUFFICIENT_BALANCE);
        }

        // Khấu trừ số dư ví khả dụng của Shop
        BigDecimal newBalance = nz(locked.getTotalBalance()).subtract(shipFee);
        locked.setTotalBalance(newBalance);
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .type(WalletTransactionType.SHOP_RETURN_SHIPPING_DEDUCT)
                .amount(shipFee.negate())
                .balanceAfter(newBalance)
                .frozenAfter(nz(locked.getFrozenBalance()))
                .description("Yêu cầu hoàn #" + returnRequest.getReturnId() + " (Đơn #" + (order != null ? order.getOrderId() : "") + "): Shop thanh toán cước ship hoàn -" + vnd(shipFee))
                .createdAt(LocalDateTime.now())
                .build());

        log.info("[Wallet] Successfully deducted return shipping fee {} from shop #{} wallet. New balance={}",
                shipFee, shop.getId(), newBalance);
    }

    @Override
    @Transactional
    public void refundShopReturnShippingFee(ReturnRequest returnRequest) {
        if (returnRequest == null || !Boolean.TRUE.equals(returnRequest.getIsShippingFeePaid())) {
            return;
        }
        if (!"WALLET".equalsIgnoreCase(returnRequest.getShippingPaymentMethod())) {
            return;
        }
        Order order = returnRequest.getOrderDetail() != null ? returnRequest.getOrderDetail().getOrder() : null;
        User shop = returnRequest.getShop();
        if (shop == null) return;

        BigDecimal shipFee = money(nz(returnRequest.getReturnShippingFee()));
        if (shipFee.signum() <= 0) return;

        Wallet shopWallet = getOrCreateWallet(shop, TYPE_SHOP);
        credit(shopWallet, order, WalletTransactionType.SHOP_RETURN_SHIPPING_REFUND, shipFee,
                "Hoàn lại cước ship hoàn cho Shop do yêu cầu #" + returnRequest.getReturnId() + " bị huỷ/từ chối: +" + vnd(shipFee));
        returnRequest.setIsShippingFeePaid(false);
        log.info("[Wallet] Refunded return shipping fee {} back to shop #{}", shipFee, shop.getId());
    }

    private static final Set<WalletTransactionType> HOLD_TYPES = EnumSet.of(
            WalletTransactionType.SHOP_INCOME_HOLD, WalletTransactionType.SHIPPER_INCOME_HOLD,
            WalletTransactionType.PLATFORM_INCOME_HOLD, WalletTransactionType.HOLD_RELEASED,
            WalletTransactionType.HOLD_CANCELLED,
            WalletTransactionType.SHOP_REFUND_DEDUCT, WalletTransactionType.PLATFORM_REFUND_DEDUCT);

    /** Bút toán cọc chiến dịch ở ví Sàn chỉ đổi tiền tạm giữ (escrow): hiển thị như tạm giữ, không phải thu/chi */
    private static final Set<WalletTransactionType> CAMPAIGN_ESCROW_TYPES = EnumSet.of(
            WalletTransactionType.CAMPAIGN_DEPOSIT_HOLD, WalletTransactionType.CAMPAIGN_DEPOSIT_RELEASED,
            WalletTransactionType.CAMPAIGN_DEPOSIT_REFUNDED);

    /** Gỡ phần tiền tạm giữ còn lại của đơn ở từng ví (mỗi ví 1 bút toán) */
    private void releaseHolds(Order order, WalletTransactionType type, String description) {
        Map<Integer, BigDecimal> netByWallet = new LinkedHashMap<>();
        Map<Integer, Wallet> wallets = new HashMap<>();
        for (WalletTransaction t : walletTransactionRepository.findByOrder_OrderIdOrderByIdAsc(order.getOrderId())) {
            if (!HOLD_TYPES.contains(t.getType())) continue;
            int wid = t.getWallet().getWalletId();
            wallets.putIfAbsent(wid, t.getWallet());
            netByWallet.merge(wid, nz(t.getAmount()), BigDecimal::add);
        }
        netByWallet.forEach((wid, net) -> {
            if (net.signum() > 0) {
                hold(wallets.get(wid), order, type, net.negate(), description);
            }
        });
    }

    /** Cộng/trừ tiền tạm giữ và ghi sổ cái. Mỗi (ví, đơn, loại) chỉ 1 lần. */
    private void hold(Wallet wallet, Order order, WalletTransactionType type, BigDecimal amount, String description) {
        if (amount == null || amount.signum() == 0) {
            return;
        }
        if (walletTransactionRepository.existsByWallet_WalletIdAndOrder_OrderIdAndType(wallet.getWalletId(), order.getOrderId(), type)) {
            return;
        }
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        BigDecimal balanceBefore = nz(locked.getTotalBalance());
        BigDecimal newFrozen = nz(locked.getFrozenBalance()).add(amount).max(BigDecimal.ZERO);
        locked.setFrozenBalance(newFrozen);
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .type(type)
                .amount(amount)
                .balanceBefore(balanceBefore)
                .balanceAfter(balanceBefore)
                .frozenAfter(newFrozen)
                .codReservedAfter(nz(locked.getCodReserved()))
                .description(description)
                .createdAt(LocalDateTime.now())
                .build());
    }

    /** Khấu trừ trực tiếp từ frozenBalance cho các bút toán hoàn hàng */
    private void deductHoldForRefund(Wallet wallet, Order order, WalletTransactionType type, BigDecimal amount, String description) {
        if (amount == null || amount.signum() <= 0) {
            return;
        }
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        BigDecimal balanceBefore = nz(locked.getTotalBalance());
        BigDecimal newFrozen = nz(locked.getFrozenBalance()).subtract(amount).max(BigDecimal.ZERO);
        locked.setFrozenBalance(newFrozen);
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .type(type)
                .amount(amount.negate())
                .balanceBefore(balanceBefore)
                .balanceAfter(balanceBefore)
                .frozenAfter(newFrozen)
                .codReservedAfter(nz(locked.getCodReserved()))
                .description(description)
                .createdAt(LocalDateTime.now())
                .build());
    }

    // ───────────────────────────── COD ─────────────────────────────

    @Override
    @Transactional
    public void recordCodCashCollected(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (!"COD".equalsIgnoreCase(order.getPaymentMethod()) || order.getShipper() == null) {
            return;
        }
        if (order.getCodCashConfirmedAt() != null) {
            return; // đã ghi nhận
        }
        BigDecimal cash = amountDue(order);
        Wallet shipperWallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
        order.setCodAmount(cash);
        order.setCodCashConfirmedAt(LocalDateTime.now());

        if (cash.signum() <= 0) {
            releaseCodReserveInternal(order, "giao thành công");
            order.setCodSettled(true);
            order.setCodSettledAt(LocalDateTime.now());
            order.setCodPaymentStatus(CodPaymentStatus.SETTLED);
            orderRepository.save(order);
            return;
        }

        if (nz(order.getCodReservedAmount()).signum() > 0) {
            // Ký quỹ: tiền mặt thu của khách chính là tiền Shipper đã ứng -> trừ ví, không còn nợ sàn
            releaseCodReserveInternal(order, "giao thành công");
            credit(shipperWallet, order, WalletTransactionType.COD_CASH_COLLECTED, cash.negate(),
                    "Đơn #" + orderId + ": thu tiền mặt COD " + vnd(cash) + " của khách, trừ vào tiền ký quỹ");
            order.setCodSettled(true);
            order.setCodSettledAt(LocalDateTime.now());
            order.setCodPaymentStatus(CodPaymentStatus.SETTLED);
            orderRepository.save(order);
            return;
        }

        // Đơn nhận theo luồng cũ (chưa ký quỹ): ghi nợ, chờ Admin xác nhận nộp tiền
        order.setCodSettled(false);
        order.setCodPaymentStatus(CodPaymentStatus.CONFIRMED);
        orderRepository.save(order);
        credit(shipperWallet, order, WalletTransactionType.COD_CASH_COLLECTED, cash.negate(),
                "Đơn #" + orderId + ": giữ tiền mặt COD " + vnd(cash) + " của khách, cần nộp về sàn");
    }

    @Override
    @Transactional
    public void releaseShipperFeeOnDelivered(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));

        if (order.getShipper() == null || order.getShipperPaidAt() != null) {
            return;
        }

        Split s = computeSplit(order);
        if (s.shipperReceive.signum() <= 0) {
            return;
        }

        Wallet shipperWallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
        String ref = "Đơn #" + orderId;

        // 1. Gỡ đúng số tiền tạm giữ SHIPPER_INCOME_HOLD đã ghi nhận khi nhận đơn (tránh lệch nếu đổi cấu hình phí sàn)
        BigDecimal heldAmount = walletTransactionRepository.findByOrder_OrderIdOrderByIdAsc(orderId).stream()
                .filter(t -> t.getWallet() != null && t.getWallet().getWalletId() == shipperWallet.getWalletId())
                .filter(t -> t.getType() == WalletTransactionType.SHIPPER_INCOME_HOLD)
                .map(t -> nz(t.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal releaseAmt = heldAmount.signum() > 0 ? heldAmount : s.shipperReceive;
        hold(shipperWallet, order, WalletTransactionType.HOLD_RELEASED, releaseAmt.negate(),
                ref + ": giao thành công, chuyển cước giao tạm giữ sang số dư");

        // 2. Cộng cước giao vào số dư khả dụng của Shipper
        credit(shipperWallet, order, WalletTransactionType.SHIPPER_INCOME, s.shipperReceive,
                ref + ": cước giao " + vnd(s.shippingFee) + " - phí dịch vụ " + pct(shipperFeeRate) + " " + vnd(s.shipperFee));

        order.setShipperPaidAt(LocalDateTime.now());
        orderRepository.save(order);

        log.info("[Wallet] Released shipper fee {} to shipper #{} upon delivery for order #{}",
                s.shipperReceive, order.getShipper().getId(), orderId);
    }

    // ───────────────────────────── Ký quỹ COD ─────────────────────────────

    @Override
    @Transactional
    public void reserveForShipperAccept(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getShipper() == null) {
            return;
        }
        Wallet wallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        if (locked.getStatus() != null && locked.getStatus() != WalletStatus.ACTIVE) {
            throw new AppException(ErrorCode.WALLET_NOT_ACTIVE);
        }

        // Ví âm = còn nợ tiền COD của luồng cũ -> không cho nhận thêm đơn nào
        if (nz(locked.getTotalBalance()).signum() < 0) {
            throw new AppException(ErrorCode.WALLET_HAS_DEBT, null,
                    Map.of("balance", nz(locked.getTotalBalance())));
        }
        if (!"COD".equalsIgnoreCase(order.getPaymentMethod())) {
            return;
        }
        BigDecimal required = money(amountDue(order));
        if (required.signum() <= 0) {
            return;
        }
        BigDecimal available = nz(locked.getTotalBalance()).subtract(nz(locked.getCodReserved())).max(BigDecimal.ZERO);
        if (available.compareTo(required) < 0) {
            throw new AppException(ErrorCode.SHIPPER_COD_BALANCE_INSUFFICIENT, null, Map.of(
                    "required", required,
                    "available", available,
                    "missing", required.subtract(available)));
        }
        order.setCodReservedAmount(required);
        order.setCodPaymentStatus(CodPaymentStatus.PENDING);
        orderRepository.save(order);
        reserve(locked, order, WalletTransactionType.COD_RESERVED, required,
                "Đơn #" + orderId + ": ký quỹ " + vnd(required) + " tiền COD, trả lại khi giao xong hoặc đơn không giao được");
    }

    @Override
    @Transactional
    public void releaseCodReserve(int orderId, String reason) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        releaseCodReserveInternal(order, reason);
    }

    private void releaseCodReserveInternal(Order order, String reason) {
        BigDecimal amount = nz(order.getCodReservedAmount());
        if (amount.signum() <= 0 || order.getShipper() == null) {
            return;
        }
        Wallet wallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
        if (!walletTransactionRepository.existsByWallet_WalletIdAndOrder_OrderIdAndType(
                wallet.getWalletId(), order.getOrderId(), WalletTransactionType.COD_RESERVED)) {
            return;
        }
        reserve(wallet, order, WalletTransactionType.COD_RESERVE_RELEASED, amount.negate(),
                "Đơn #" + order.getOrderId() + ": " + reason + ", gỡ ký quỹ " + vnd(amount));
    }

    /**
     * Cộng (delta > 0) / trừ (delta < 0) tiền giữ chỗ COD. Số dư không đổi.
     * Sổ cái ghi amount = -delta (âm = số dư khả dụng giảm). Mỗi (ví, đơn, loại) chỉ 1 lần.
     */
    private void reserve(Wallet wallet, Order order, WalletTransactionType type, BigDecimal delta, String description) {
        if (delta == null || delta.signum() == 0) {
            return;
        }
        if (walletTransactionRepository.existsByWallet_WalletIdAndOrder_OrderIdAndType(wallet.getWalletId(), order.getOrderId(), type)) {
            return;
        }
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        BigDecimal balanceBefore = nz(locked.getTotalBalance());
        BigDecimal reservedAfter = nz(locked.getCodReserved()).add(delta).max(BigDecimal.ZERO);
        locked.setCodReserved(reservedAfter);
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .type(type)
                .amount(delta.negate())
                .balanceBefore(balanceBefore)
                .balanceAfter(balanceBefore)
                .frozenAfter(nz(locked.getFrozenBalance()))
                .codReservedAfter(reservedAfter)
                .description(description)
                .createdAt(LocalDateTime.now())
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getShipperAvailableBalance(int shipperId) {
        return walletRepository.findFirstByUser_IdAndType(shipperId, TYPE_SHIPPER)
                .map(w -> nz(w.getTotalBalance()).subtract(nz(w.getCodReserved())))
                .orElse(BigDecimal.ZERO);
    }

    // ───────────────────────────── Nạp ví (PayOS) ─────────────────────────────

    @Override
    @Transactional
    public WalletTopupResponse createTopup(WalletTopupCreateRequest req) {
        BigDecimal amount = req == null ? null : req.getAmount();
        if (amount == null || amount.stripTrailingZeros().scale() > 0
                || amount.compareTo(minTopup) < 0 || amount.compareTo(maxTopup) > 0) {
            throw new AppException(ErrorCode.TOPUP_AMOUNT_INVALID,
                    "Số tiền nạp phải là số nguyên từ " + vnd(minTopup) + " đến " + vnd(maxTopup));
        }
        amount = money(amount);
        User me = currentUser();
        if (!hasRole(me, "SHIPPER") && !hasRole(me, "SHOP") && !hasRole(me, "BUYER")) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }
        Wallet wallet = walletRepository.findById(getMyWallet().getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));

        long code = nextTopupCode();
        String returnUrl = req.getReturnUrl() != null && !req.getReturnUrl().isBlank() ? req.getReturnUrl() : defaultReturnUrl;
        String cancelUrl = req.getCancelUrl() != null && !req.getCancelUrl().isBlank() ? req.getCancelUrl() : defaultCancelUrl;
        String checkoutUrl;
        try {
            CreatePaymentLinkResponse res = payOS.paymentRequests().create(CreatePaymentLinkRequest.builder()
                    .orderCode(code)
                    .amount(amount.longValueExact())
                    .description("Nap vi CapNong")
                    .returnUrl(returnUrl)
                    .cancelUrl(cancelUrl)
                    .expiredAt(java.time.Instant.now().plusSeconds(30 * 60L).getEpochSecond())
                    .build());
            checkoutUrl = res.getCheckoutUrl();
        } catch (Exception e) {
            log.error("[Topup] Cannot create PayOS link for wallet {}: {}", wallet.getWalletId(), e.getMessage(), e);
            throw new AppException(ErrorCode.PAYMENT_FAILED);
        }
        WalletTopup t = walletTopupRepository.save(WalletTopup.builder()
                .wallet(wallet)
                .amount(amount)
                .payosOrderCode(String.valueOf(code))
                .checkoutUrl(checkoutUrl)
                .status(WalletTopupStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .build());
        log.info("[Topup] #{} created: wallet {} amount {} code {}", t.getId(), wallet.getWalletId(), amount, code);
        return toTopupResponse(t);
    }

    @Override
    @Transactional
    public List<WalletTopupResponse> getMyTopups() {
        return walletTopupRepository.findTop20ByWallet_WalletIdOrderByCreatedAtDesc(getMyWallet().getWalletId())
                .stream().map(this::toTopupResponse).toList();
    }

    @Override
    public WalletTopupResponse confirmTopup(String orderCode) {
        WalletTopup t = walletTopupRepository.findByPayosOrderCode(orderCode)
                .orElseThrow(() -> new AppException(ErrorCode.TOPUP_NOT_FOUND));
        User me = currentUser();
        if (t.getWallet().getUser().getId() != me.getId() && !hasRole(me, "ADMIN")) {
            throw new AppException(ErrorCode.FORBIDDEN);
        }
        if (t.getStatus() == WalletTopupStatus.PENDING) {
            try {
                // Gọi HTTP PayOS ngoài transaction để tránh giữ Hibernate L1 cache snapshot cũ
                PaymentLink link = payOS.paymentRequests().get(Long.parseLong(orderCode));
                if (link != null && PaymentLinkStatus.PAID.equals(link.getStatus())) {
                    WalletService target = selfWalletService != null ? selfWalletService : this;
                    target.settleTopupIfExists(orderCode);
                } else if (link != null && (PaymentLinkStatus.CANCELLED.equals(link.getStatus())
                        || PaymentLinkStatus.EXPIRED.equals(link.getStatus()))) {
                    Runnable cancelTask = () -> walletTopupRepository.findByPayosOrderCodeForUpdate(orderCode).ifPresent(locked -> {
                        if (locked.getStatus() == WalletTopupStatus.PENDING) {
                            locked.setStatus(WalletTopupStatus.CANCELLED);
                            walletTopupRepository.save(locked);
                        }
                    });
                    if (transactionTemplate != null) {
                        transactionTemplate.executeWithoutResult(s -> cancelTask.run());
                    } else {
                        cancelTask.run();
                    }
                }
            } catch (Exception e) {
                log.warn("[Topup] Cannot check PayOS link {}: {}", orderCode, e.getMessage());
            }
        }
        WalletTopup latest = walletTopupRepository.findByPayosOrderCode(orderCode).orElse(t);
        return toTopupResponse(latest);
    }

    @Override
    @Transactional
    public boolean settleTopupIfExists(String orderCode) {
        if (orderCode == null || !walletTopupRepository.existsByPayosOrderCode(orderCode)) {
            return false;
        }
        WalletTopup t = walletTopupRepository.findByPayosOrderCodeForUpdate(orderCode).orElseThrow();
        if (t.getStatus() == WalletTopupStatus.PAID) {
            return true;
        }
        // Kể cả lệnh đã bị đánh dấu huỷ: tiền đã vào sàn thì vẫn cộng ví (idempotent theo TOPUP:<id>)
        creditWithIdempotency(t.getWallet(), null, WalletTransactionType.TOP_UP, t.getAmount(),
                "Nạp ví #" + t.getId() + ": " + vnd(t.getAmount()) + " qua PayOS",
                "TOPUP:" + t.getId());
        t.setStatus(WalletTopupStatus.PAID);
        t.setPaidAt(LocalDateTime.now());
        walletTopupRepository.save(t);
        log.info("[Topup] #{} PAID: +{} to wallet {}", t.getId(), t.getAmount(), t.getWallet().getWalletId());
        return true;
    }

    private long nextTopupCode() {
        for (int i = 0; i < 5; i++) {
            long code = System.currentTimeMillis() * 1000L + java.util.concurrent.ThreadLocalRandom.current().nextInt(1000);
            String c = String.valueOf(code);
            if (!walletTopupRepository.existsByPayosOrderCode(c)
                    && paymentRepository.findByPayosOrderCode(c).isEmpty()
                    && checkoutBatchRepository.findByPayosOrderCode(c).isEmpty()) {
                return code;
            }
        }
        throw new AppException(ErrorCode.PAYMENT_FAILED);
    }

    private WalletTopupResponse toTopupResponse(WalletTopup t) {
        return WalletTopupResponse.builder()
                .id(t.getId())
                .amount(t.getAmount())
                .status(t.getStatus() != null ? t.getStatus().name() : null)
                .orderCode(t.getPayosOrderCode())
                .checkoutUrl(t.getStatus() == WalletTopupStatus.PENDING ? t.getCheckoutUrl() : null)
                .createdAt(t.getCreatedAt())
                .paidAt(t.getPaidAt())
                .build();
    }

    @Override
    @Transactional
    public OrderSettlementResponse settleCodCash(int orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));
        if (order.getCodCashConfirmedAt() == null || order.getShipper() == null) {
            throw new AppException(ErrorCode.COD_NOT_COLLECTED);
        }
        if (Boolean.TRUE.equals(order.getCodSettled())) {
            throw new AppException(ErrorCode.COD_ALREADY_SETTLED);
        }
        BigDecimal cash = nz(order.getCodAmount());
        Wallet shipperWallet = getOrCreateWallet(order.getShipper(), TYPE_SHIPPER);
        credit(shipperWallet, order, WalletTransactionType.COD_CASH_REMITTED, cash,
                "Đơn #" + orderId + ": đã nộp tiền mặt COD " + vnd(cash) + " về sàn");

        order.setCodSettled(true);
        order.setCodSettledAt(LocalDateTime.now());
        order.setCodPaymentStatus(CodPaymentStatus.SETTLED);
        orderRepository.save(order);
        return buildSettlement(order);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderSettlementResponse> getPendingCodOrders() {
        return orderRepository.findByCodCashConfirmedAtIsNotNullAndCodSettledFalseOrderByCodCashConfirmedAtAsc()
                .stream().map(this::buildSettlement).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RefundDueResponse> getRefundsDue() {
        return orderRepository.findByRefundAmountGreaterThanOrderByCreatedAtDesc(BigDecimal.ZERO).stream()
                .filter(o -> nz(o.getRefundAmount()).subtract(nz(o.getWalletRefundedAmount())).signum() > 0)
                .map(o -> RefundDueResponse.builder()
                        .orderId(o.getOrderId())
                        .buyerId(o.getBuyer() != null ? o.getBuyer().getId() : null)
                        .buyerName(o.getBuyer() != null ? o.getBuyer().getFullName() : null)
                        .buyerEmail(o.getBuyer() != null ? o.getBuyer().getEmail() : null)
                        .orderStatus(o.getStatus() != null ? o.getStatus().name() : null)
                        .paymentMethod(o.getPaymentMethod())
                        .totalAmount(o.getTotalAmount())
                        .refundAmount(nz(o.getRefundAmount()).subtract(nz(o.getWalletRefundedAmount())))
                        .refundReason(o.getRefundReason())
                        .createdAt(o.getCreatedAt())
                        .build())
                .toList();
    }

    // ───────────────────────────── Rút tiền ─────────────────────────────

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.wallet.WithdrawResponse requestWithdraw(
            com.sang.be_capnong.dto.request.wallet.WithdrawCreateRequest req) {
        if (req == null) throw new AppException(ErrorCode.WITHDRAW_INVALID_BANK);
        String bank = trimToNull(req.getBankName());
        String number = req.getBankAccountNumber() == null ? null : req.getBankAccountNumber().replaceAll("\\s", "");
        String holder = trimToNull(req.getBankAccountHolder());
        if (bank == null || holder == null || number == null || !number.matches("\\d{6,20}")) {
            throw new AppException(ErrorCode.WITHDRAW_INVALID_BANK);
        }
        BigDecimal rawAmount = req.getAmount();
        if (rawAmount == null || rawAmount.signum() <= 0 || rawAmount.stripTrailingZeros().scale() > 0) {
            throw new AppException(ErrorCode.WITHDRAW_AMOUNT_INVALID);
        }
        BigDecimal amount = money(rawAmount);
        if (amount.compareTo(minWithdraw) < 0) {
            throw new AppException(ErrorCode.WITHDRAW_MIN_AMOUNT);
        }

        User me = currentUser();
        if (hasRole(me, "ADMIN")) throw new AppException(ErrorCode.UNAUTHORIZED);
        if (me.getStatus() == UserStatus.LOCKED) throw new AppException(ErrorCode.USER_LOCKED);
        if (me.getStatus() != UserStatus.ACTIVE) throw new AppException(ErrorCode.USER_NOT_ACTIVE);
        WalletResponse mine = getMyWallet();
        Wallet locked = walletRepository.findByIdForUpdate(mine.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        if (locked.getStatus() != null && locked.getStatus() != WalletStatus.ACTIVE) {
            throw new AppException(ErrorCode.WALLET_NOT_ACTIVE);
        }
        long pendingCount = withdrawRequestRepository.findByWallet_WalletIdOrderByCreatedAtDesc(locked.getWalletId()).stream()
                .filter(item -> item.getStatus() == WithdrawStatus.PENDING)
                .count();
        if (pendingCount >= 5) {
            throw new AppException(ErrorCode.WITHDRAW_PENDING_LIMIT);
        }
        // Tiền đang ký quỹ COD không được rút
        if (nz(locked.getTotalBalance()).subtract(nz(locked.getCodReserved())).compareTo(amount) < 0) {
            throw new AppException(ErrorCode.WITHDRAW_INSUFFICIENT_BALANCE);
        }

        WithdrawRequest r = withdrawRequestRepository.save(WithdrawRequest.builder()
                .wallet(locked)
                .amount(amount)
                .fee(BigDecimal.ZERO)
                .receiveAmount(amount)
                .status(WithdrawStatus.PENDING)
                .bankName(bank)
                .bankAccountNumber(number)
                .bankAccountHolder(holder.toUpperCase(Locale.ROOT))
                .reason(trimToNull(req.getNote()))
                .createdAt(LocalDateTime.now())
                .build());
        credit(locked, null, WalletTransactionType.WITHDRAW_REQUESTED, amount.negate(),
                "Lệnh rút #" + r.getRequestId() + ": rút " + vnd(amount) + " về " + bank + " " + maskAccount(number));

        String ownerLabel = trimToNull(me.getShopName()) != null ? me.getShopName().trim() : trimToNull(me.getFullName());
        if (ownerLabel == null) ownerLabel = "Người dùng #" + me.getId();
        String roleLabel = hasRole(me, "SHIPPER") ? "Shipper" : hasRole(me, "SHOP") ? "Nhà vườn" : "Người dùng";
        notifyAdminsAfterCommit(
                "Yêu cầu rút tiền mới #" + r.getRequestId(),
                roleLabel + " " + ownerLabel + " gửi lệnh rút " + vnd(amount)
                        + " về " + bank + " " + maskAccount(number) + ". Vui lòng kiểm tra và chuyển khoản.",
                "WITHDRAW_REQUESTED",
                r.getRequestId());

        log.info("[Withdraw] #{} created by user {} wallet {} amount {}", r.getRequestId(), me.getId(), locked.getWalletId(), amount);
        return toWithdrawResponse(r);
    }

    @Override
    @Transactional
    public List<com.sang.be_capnong.dto.response.wallet.WithdrawResponse> getMyWithdrawals() {
        WalletResponse mine = getMyWallet();
        List<WithdrawRequest> list = withdrawRequestRepository.findByWallet_WalletIdOrderByCreatedAtDesc(mine.getWalletId());
        Map<Integer, List<String>> proofMap = loadWithdrawProofUrls(list);
        return list.stream().map(r -> toWithdrawResponse(r, proofMap.getOrDefault(r.getRequestId(), List.of()))).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<com.sang.be_capnong.dto.response.wallet.WithdrawResponse> getWithdrawals(String status) {
        List<WithdrawRequest> list;
        if (status == null || status.isBlank()) {
            list = withdrawRequestRepository.findAllByOrderByCreatedAtDesc();
        } else {
            try {
                WithdrawStatus st = WithdrawStatus.valueOf(status.trim().toUpperCase());
                list = withdrawRequestRepository.findByStatusOrderByCreatedAtDesc(st);
            } catch (IllegalArgumentException e) {
                list = List.of();
            }
        }
        Map<Integer, List<String>> proofMap = loadWithdrawProofUrls(list);
        return list.stream().map(r -> toWithdrawResponse(r, proofMap.getOrDefault(r.getRequestId(), List.of()))).toList();
    }

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.wallet.WithdrawResponse approveWithdraw(
            int requestId, String note, List<String> proofImageUrls) {
        List<String> cleanUrls = sanitizeProofUrls(proofImageUrls);
        if (cleanUrls.isEmpty()) {
            throw new AppException(ErrorCode.WITHDRAW_PROOF_REQUIRED);
        }

        WithdrawRequest r = lockWithdrawPending(requestId);
        finishWithdraw(r, WithdrawStatus.COMPLETED, note);

        LocalDateTime now = LocalDateTime.now();
        List<Image> savedImages = new ArrayList<>(cleanUrls.size());
        for (String url : cleanUrls) {
            savedImages.add(Image.builder()
                    .imageUrl(url)
                    .mediaType(MediaType.PHOTO)
                    .createdAt(now)
                    .withdrawRequest(r)
                    .build());
        }
        imageRepository.saveAll(savedImages);

        Wallet w = walletRepository.findByIdForUpdate(r.getWallet().getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        w.setTotalWithdrawn(nz(w.getTotalWithdrawn()).add(r.getAmount()));
        w.setUpdateAt(now);
        walletRepository.save(w);

        BigDecimal received = r.getReceiveAmount() != null ? r.getReceiveAmount() : r.getAmount();
        String noteSuffix = trimToNull(note) != null ? ". Phản hồi: " + trimToNull(note) : ".";
        sendNotificationAfterCommit(
                w.getUser(),
                "Đã chuyển khoản lệnh rút #" + r.getRequestId(),
                "Kế toán đã chuyển khoản " + vnd(received) + " vào "
                        + r.getBankName() + " " + maskAccount(r.getBankAccountNumber()) + noteSuffix,
                "WITHDRAW_APPROVED",
                r.getRequestId());

        log.info("[Withdraw] #{} APPROVED by admin with {} proof image(s), amount {}",
                requestId, cleanUrls.size(), r.getAmount());
        return toWithdrawResponse(r, cleanUrls);
    }

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.wallet.WithdrawResponse rejectWithdraw(int requestId, String note) {
        WithdrawRequest r = lockWithdrawPending(requestId);
        finishWithdraw(r, WithdrawStatus.REJECTED, note);

        // Trả lại số dư cho ví (bút toán dương)
        credit(r.getWallet(), null, WalletTransactionType.WITHDRAW_REFUNDED, r.getAmount(),
                "Hoàn lại số dư lệnh rút #" + r.getRequestId() + (note != null ? " (" + note.trim() + ")" : ""));

        String noteSuffix = trimToNull(note) != null ? ". Lý do: " + trimToNull(note) : ".";
        sendNotificationAfterCommit(
                r.getWallet().getUser(),
                "Lệnh rút #" + r.getRequestId() + " bị từ chối",
                "Yêu cầu rút " + vnd(r.getAmount()) + " về "
                        + r.getBankName() + " " + maskAccount(r.getBankAccountNumber())
                        + " đã bị từ chối và hoàn tiền về ví" + noteSuffix,
                "WITHDRAW_REJECTED",
                r.getRequestId());

        log.info("[Withdraw] #{} REJECTED by admin, amount {} refunded to wallet", requestId, r.getAmount());
        return toWithdrawResponse(r);
    }

    // ───────────────────────────── Tài khoản ngân hàng nhận tiền ─────────────────────────────

    @Override
    @Transactional
    public List<BankAccountResponse> getMyBankAccounts() {
        User me = currentUser();
        List<UserBankAccount> accounts = new ArrayList<>(
                userBankAccountRepository.findByUser_IdOrderByIsDefaultDescIdAsc(me.getId()));

        if (accounts.isEmpty()) {
            // Backfill từ hồ sơ user và lịch sử rút tiền để giữ lại tất cả tài khoản cũ
            Set<String> seenKeys = new HashSet<>();
            LocalDateTime now = LocalDateTime.now();

            String pBank = trimToNull(me.getBankName());
            String pNum = cleanBankDigits(me.getBankAccount());
            String pHolder = trimToNull(me.getBankAccountHolder());
            if (pBank != null && pNum != null && pNum.matches("\\d{6,20}")) {
                String fallbackHolder = pHolder != null ? pHolder.toUpperCase(Locale.ROOT)
                        : (trimToNull(me.getShopName()) != null ? me.getShopName().toUpperCase(Locale.ROOT) : "CHU TAI KHOAN");
                String key = bankKey(pBank, pNum);
                seenKeys.add(key);
                accounts.add(userBankAccountRepository.save(UserBankAccount.builder()
                        .user(me)
                        .bankName(pBank)
                        .bankAccountNumber(pNum)
                        .bankAccountHolder(fallbackHolder)
                        .isDefault(true)
                        .createdAt(now)
                        .build()));
            }

            for (WithdrawRequest w : withdrawRequestRepository.findByWallet_User_IdOrderByCreatedAtDesc(me.getId())) {
                String wBank = trimToNull(w.getBankName());
                String wNum = cleanBankDigits(w.getBankAccountNumber());
                String wHolder = trimToNull(w.getBankAccountHolder());
                if (wBank == null || wNum == null || !wNum.matches("\\d{6,20}") || wHolder == null) continue;
                String key = bankKey(wBank, wNum);
                if (!seenKeys.add(key)) continue;
                accounts.add(userBankAccountRepository.save(UserBankAccount.builder()
                        .user(me)
                        .bankName(wBank)
                        .bankAccountNumber(wNum)
                        .bankAccountHolder(wHolder.toUpperCase(Locale.ROOT))
                        .isDefault(accounts.isEmpty())
                        .createdAt(now)
                        .build()));
            }
        } else {
            // Đồng bộ nếu user vừa cập nhật 1 tài khoản mới trong hồ sơ gian hàng
            String pBank = trimToNull(me.getBankName());
            String pNum = cleanBankDigits(me.getBankAccount());
            String pHolder = trimToNull(me.getBankAccountHolder());
            if (pBank != null && pNum != null && pNum.matches("\\d{6,20}") && pHolder != null) {
                String pKey = bankKey(pBank, pNum);
                boolean exists = accounts.stream()
                        .anyMatch(a -> bankKey(a.getBankName(), a.getBankAccountNumber()).equals(pKey));
                if (!exists) {
                    accounts.add(userBankAccountRepository.save(UserBankAccount.builder()
                            .user(me)
                            .bankName(pBank)
                            .bankAccountNumber(pNum)
                            .bankAccountHolder(pHolder.toUpperCase(Locale.ROOT))
                            .isDefault(false)
                            .createdAt(LocalDateTime.now())
                            .build()));
                }
            }
        }

        accounts.sort(Comparator.comparing(UserBankAccount::isDefault).reversed()
                .thenComparingInt(UserBankAccount::getId));
        return accounts.stream().map(this::toBankAccountResponse).toList();
    }

    @Override
    @Transactional
    public BankAccountResponse addBankAccount(
            BankAccountCreateRequest req) {
        if (req == null) throw new AppException(ErrorCode.WITHDRAW_INVALID_BANK);
        String bank = trimToNull(req.getBankName());
        String number = cleanBankDigits(req.getBankAccountNumber());
        String holder = trimToNull(req.getBankAccountHolder());
        if (bank == null || holder == null || number == null || !number.matches("\\d{6,20}")) {
            throw new AppException(ErrorCode.WITHDRAW_INVALID_BANK);
        }
        String upperHolder = holder.toUpperCase(Locale.ROOT);
        User me = currentUser();
        List<UserBankAccount> existing = userBankAccountRepository.findByUser_IdOrderByIsDefaultDescIdAsc(me.getId());

        String targetKey = bankKey(bank, number);
        UserBankAccount matched = existing.stream()
                .filter(a -> bankKey(a.getBankName(), a.getBankAccountNumber()).equals(targetKey))
                .findFirst()
                .orElse(null);

        boolean makeDefault = existing.isEmpty() || Boolean.TRUE.equals(req.getSetAsDefault());
        if (makeDefault) {
            for (UserBankAccount acc : existing) {
                if (acc.isDefault()) {
                    acc.setDefault(false);
                    userBankAccountRepository.save(acc);
                }
            }
        }

        UserBankAccount saved;
        if (matched != null) {
            matched.setBankName(bank);
            matched.setBankAccountHolder(upperHolder);
            if (makeDefault) matched.setDefault(true);
            saved = userBankAccountRepository.save(matched);
        } else {
            saved = userBankAccountRepository.save(UserBankAccount.builder()
                    .user(me)
                    .bankName(bank)
                    .bankAccountNumber(number)
                    .bankAccountHolder(upperHolder)
                    .isDefault(makeDefault)
                    .createdAt(LocalDateTime.now())
                    .build());
        }

        if (saved.isDefault()) {
            syncUserDefaultBank(me, saved);
        }
        return toBankAccountResponse(saved);
    }

    @Override
    @Transactional
    public BankAccountResponse setDefaultBankAccount(int accountId) {
        User me = currentUser();
        UserBankAccount target = userBankAccountRepository.findByIdAndUser_Id(accountId, me.getId())
                .orElseThrow(() -> new AppException(ErrorCode.BANK_ACCOUNT_NOT_FOUND));

        List<UserBankAccount> all = userBankAccountRepository.findByUser_IdOrderByIsDefaultDescIdAsc(me.getId());
        for (UserBankAccount acc : all) {
            boolean shouldBeDefault = acc.getId() == target.getId();
            if (acc.isDefault() != shouldBeDefault) {
                acc.setDefault(shouldBeDefault);
                userBankAccountRepository.save(acc);
            }
        }
        target.setDefault(true);
        syncUserDefaultBank(me, target);
        return toBankAccountResponse(target);
    }

    @Override
    @Transactional
    public void deleteBankAccount(int accountId) {
        User me = currentUser();
        UserBankAccount target = userBankAccountRepository.findByIdAndUser_Id(accountId, me.getId())
                .orElseThrow(() -> new AppException(ErrorCode.BANK_ACCOUNT_NOT_FOUND));
        boolean wasDefault = target.isDefault();
        userBankAccountRepository.delete(target);

        if (wasDefault) {
            List<UserBankAccount> remaining = userBankAccountRepository.findByUser_IdOrderByIsDefaultDescIdAsc(me.getId());
            if (!remaining.isEmpty()) {
                UserBankAccount nextDefault = remaining.get(0);
                nextDefault.setDefault(true);
                userBankAccountRepository.save(nextDefault);
                syncUserDefaultBank(me, nextDefault);
            } else {
                syncUserDefaultBank(me, null);
            }
        }
    }

    private void syncUserDefaultBank(User user, UserBankAccount defaultAccount) {
        if (defaultAccount == null) {
            user.setBankName(null);
            user.setBankAccount(null);
            user.setBankAccountHolder(null);
        } else {
            user.setBankName(defaultAccount.getBankName());
            user.setBankAccount(defaultAccount.getBankAccountNumber());
            user.setBankAccountHolder(defaultAccount.getBankAccountHolder());
        }
        user.setUpdateAt(LocalDateTime.now());
        userRepository.save(user);
    }

    private BankAccountResponse toBankAccountResponse(UserBankAccount a) {
        return BankAccountResponse.builder()
                .id(a.getId())
                .bankName(a.getBankName())
                .bankAccountNumber(a.getBankAccountNumber())
                .bankAccountHolder(a.getBankAccountHolder())
                .isDefault(a.isDefault())
                .createdAt(a.getCreatedAt())
                .build();
    }

    private static String cleanBankDigits(String raw) {
        if (raw == null) return null;
        String cleaned = raw.replaceAll("\\s+", "");
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String bankKey(String bankName, String accountNumber) {
        return bankName.trim().toLowerCase(Locale.ROOT) + "|" + accountNumber.replaceAll("\\s+", "");
    }

    private WithdrawRequest lockWithdrawPending(int requestId) {
        WithdrawRequest r = withdrawRequestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new AppException(ErrorCode.WITHDRAW_NOT_FOUND));
        if (r.getStatus() != WithdrawStatus.PENDING) {
            throw new AppException(ErrorCode.WITHDRAW_ALREADY_PROCESSED);
        }
        return r;
    }

    private void finishWithdraw(WithdrawRequest r, WithdrawStatus status, String note) {
        r.setStatus(status);
        r.setAdminNote(trimToNull(note));
        r.setAdmin(currentUser());
        r.setProcessedAt(LocalDateTime.now());
        withdrawRequestRepository.save(r);
    }

    private com.sang.be_capnong.dto.response.wallet.WithdrawResponse toWithdrawResponse(WithdrawRequest r) {
        List<String> urls = r.getRequestId() > 0
                ? imageRepository.findByWithdrawRequest_RequestIdOrderByIdAsc(r.getRequestId())
                        .stream()
                        .map(Image::getImageUrl)
                        .filter(Objects::nonNull)
                        .toList()
                : List.of();
        return toWithdrawResponse(r, urls);
    }

    private com.sang.be_capnong.dto.response.wallet.WithdrawResponse toWithdrawResponse(
            WithdrawRequest r, List<String> proofUrls) {
        Wallet w = r.getWallet();
        User owner = w.getUser();
        List<String> safeUrls = proofUrls == null ? List.of() : proofUrls;
        return com.sang.be_capnong.dto.response.wallet.WithdrawResponse.builder()
                .id(r.getRequestId())
                .walletId(w.getWalletId())
                .walletType(w.getType())
                .userId(owner.getId())
                .ownerName(owner.getShopName() != null ? owner.getShopName() : owner.getFullName())
                .ownerEmail(owner.getEmail())
                .amount(r.getAmount())
                .fee(r.getFee())
                .receiveAmount(r.getReceiveAmount())
                .status(r.getStatus() != null ? r.getStatus().name() : null)
                .bankName(r.getBankName())
                .bankAccountNumber(r.getBankAccountNumber())
                .bankAccountHolder(r.getBankAccountHolder())
                .note(r.getReason())
                .adminNote(r.getAdminNote())
                .adminName(r.getAdmin() != null ? r.getAdmin().getFullName() : null)
                .proofImageUrl(safeUrls.isEmpty() ? null : safeUrls.get(0))
                .proofImageUrls(safeUrls)
                .createdAt(r.getCreatedAt())
                .processedAt(r.getProcessedAt())
                .build();
    }

    private Map<Integer, List<String>> loadWithdrawProofUrls(List<WithdrawRequest> requests) {
        if (requests == null || requests.isEmpty()) return Map.of();
        List<Integer> ids = requests.stream().map(WithdrawRequest::getRequestId).toList();
        Map<Integer, List<String>> map = new HashMap<>();
        for (Image img : imageRepository.findByWithdrawRequest_RequestIdInOrderByIdAsc(ids)) {
            if (img.getWithdrawRequest() == null || img.getImageUrl() == null || img.getImageUrl().isBlank()) continue;
            map.computeIfAbsent(img.getWithdrawRequest().getRequestId(), k -> new ArrayList<>())
                    .add(img.getImageUrl());
        }
        return map;
    }

    private static List<String> sanitizeProofUrls(List<String> urls) {
        if (urls == null || urls.isEmpty()) return List.of();
        List<String> clean = new ArrayList<>();
        for (String raw : urls) {
            if (raw == null) continue;
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.length() > 500) continue;
            if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                clean.add(trimmed);
            }
            if (clean.size() >= 5) break;
        }
        return clean;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String maskAccount(String number) {
        return number.length() <= 4 ? number : "***" + number.substring(number.length() - 4);
    }

    // ───────────────────────────── Tổng hợp ví sàn ─────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.wallet.PlatformOverviewResponse getPlatformOverview(String period) {
        String p = period == null ? "30D" : period.trim().toUpperCase();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime from = switch (p) {
            case "TODAY" -> now.toLocalDate().atStartOfDay();
            case "7D" -> now.minusDays(7);
            case "ALL" -> LocalDateTime.of(2000, 1, 1, 0, 0);
            default -> { p = "30D"; yield now.minusDays(30); }
        };

        Wallet platform = getPlatformWalletEntity();

        // Hoa hồng và tiền sàn bù trong kỳ (bút toán ví sàn)
        Map<WalletTransactionType, BigDecimal> sums = new EnumMap<>(WalletTransactionType.class);
        for (Object[] r : walletTransactionRepository.sumByTypeSince(platform.getWalletId(), from)) {
            sums.put((WalletTransactionType) r[0], nz((BigDecimal) r[1]));
        }
        BigDecimal farmerFee = sums.getOrDefault(WalletTransactionType.PLATFORM_FARMER_FEE, BigDecimal.ZERO);
        BigDecimal shipperFee = sums.getOrDefault(WalletTransactionType.PLATFORM_SHIPPER_FEE, BigDecimal.ZERO);

        // Ví Shop / Shipper
        List<Wallet> partnerWallets = walletRepository.findByTypeIn(List.of(TYPE_SHOP, TYPE_SHIPPER));
        Map<Integer, Integer> pendingByWallet = new HashMap<>();
        Set<Integer> heldOrders = new HashSet<>();
        Set<Integer> shopHeldOrders = new HashSet<>();
        Set<Integer> shipperHeldOrders = new HashSet<>();
        Map<Integer, String> walletType = new HashMap<>();
        partnerWallets.forEach(w -> walletType.put(w.getWalletId(), w.getType()));
        for (Object[] r : walletTransactionRepository.openHoldsByWalletAndOrder(HOLD_TYPES)) {
            int wid = (Integer) r[0];
            int oid = (Integer) r[1];
            String t = walletType.get(wid);
            if (t == null) continue; // ví sàn
            pendingByWallet.merge(wid, 1, Integer::sum);
            heldOrders.add(oid);
            (TYPE_SHOP.equals(t) ? shopHeldOrders : shipperHeldOrders).add(oid);
        }

        // COD chưa nộp
        List<Order> codPending = orderRepository.findByCodCashConfirmedAtIsNotNullAndCodSettledFalseOrderByCodCashConfirmedAtAsc();
        Map<Integer, BigDecimal> codByShipper = new HashMap<>();
        for (Order o : codPending) {
            if (o.getShipper() != null) codByShipper.merge(o.getShipper().getId(), nz(o.getCodAmount()), BigDecimal::add);
        }

        BigDecimal shopHeld = BigDecimal.ZERO, shipperHeld = BigDecimal.ZERO;
        BigDecimal shopAvailable = BigDecimal.ZERO, shipperAvailable = BigDecimal.ZERO;
        List<com.sang.be_capnong.dto.response.wallet.PlatformOverviewResponse.Partner> partners = new ArrayList<>();
        for (Wallet w : partnerWallets) {
            boolean shop = TYPE_SHOP.equals(w.getType());
            BigDecimal held = nz(w.getFrozenBalance());
            BigDecimal avail = shop
                    ? nz(w.getTotalBalance())
                    : nz(w.getTotalBalance()).subtract(nz(w.getCodReserved()));
            if (shop) {
                shopHeld = shopHeld.add(held);
                shopAvailable = shopAvailable.add(avail);
            } else {
                shipperHeld = shipperHeld.add(held);
                shipperAvailable = shipperAvailable.add(avail);
            }
            User u = w.getUser();
            int pending = pendingByWallet.getOrDefault(w.getWalletId(), 0);
            BigDecimal codDebt = shop ? null : codByShipper.getOrDefault(u.getId(), BigDecimal.ZERO);
            partners.add(com.sang.be_capnong.dto.response.wallet.PlatformOverviewResponse.Partner.builder()
                    .userId(u.getId())
                    .walletId(w.getWalletId())
                    .name(u.getShopName() != null ? u.getShopName() : u.getFullName())
                    .role(w.getType())
                    .balance(avail)
                    .held(held)
                    .pendingOrders(pending)
                    .codHolding(codDebt)
                    .build());
        }

        // Tổng hợp đơn hoàn trả cần Admin chuyển khoản thủ công & đơn đã quyết toán
        List<Order> refunds = orderRepository.findByRefundAmountGreaterThanOrderByCreatedAtDesc(BigDecimal.ZERO).stream()
                .filter(o -> nz(o.getRefundAmount()).subtract(nz(o.getWalletRefundedAmount())).signum() > 0)
                .toList();
        List<Order> settled = orderRepository.findBySettledAtGreaterThanEqual(from);

        return com.sang.be_capnong.dto.response.wallet.PlatformOverviewResponse.builder()
                .period(p)
                .from(from)
                .shopHeld(shopHeld)
                .shipperHeld(shipperHeld)
                .shopHeldOrders(shopHeldOrders.size())
                .shipperHeldOrders(shipperHeldOrders.size())
                .heldOrders(heldOrders.size())
                .farmerFee(farmerFee)
                .shipperFee(shipperFee)
                .commissionTotal(farmerFee.add(shipperFee))
                .platformBalance(nz(platform.getTotalBalance()))
                .platformHeld(nz(platform.getFrozenBalance()))
                .voucherSubsidy(sums.getOrDefault(WalletTransactionType.PLATFORM_VOUCHER_SUBSIDY, BigDecimal.ZERO).negate())
                .freeshipSubsidy(sums.getOrDefault(WalletTransactionType.PLATFORM_FREESHIP_SUBSIDY, BigDecimal.ZERO).negate())
                .codPendingAmount(codPending.stream().map(o -> nz(o.getCodAmount())).reduce(BigDecimal.ZERO, BigDecimal::add))
                .codPendingOrders(codPending.size())
                .codPendingShippers(codByShipper.size())
                .codOldestCollectedAt(codPending.isEmpty() ? null : codPending.get(0).getCodCashConfirmedAt())
                .refundAmount(refunds.stream()
                        .map(o -> nz(o.getRefundAmount()).subtract(nz(o.getWalletRefundedAmount())).max(BigDecimal.ZERO))
                        .reduce(BigDecimal.ZERO, BigDecimal::add))
                .refundOrders(refunds.size())
                .shopAvailable(shopAvailable)
                .shipperAvailable(shipperAvailable)
                .settledGmv(settled.stream().map(o -> nz(o.getTotalAmount())).reduce(BigDecimal.ZERO, BigDecimal::add))
                .settledOrders(settled.size())
                .partners(partners)
                .build();
    }

    // ───────────────────────────── Xem ví ─────────────────────────────

    @Override
    @Transactional
    public WalletResponse getMyWallet() {
        User me = currentUser();
        if (hasRole(me, "ADMIN")) {
            return toResponse(getPlatformWalletEntity());
        }
        String type = hasRole(me, "SHIPPER") ? TYPE_SHIPPER
                : hasRole(me, "SHOP") ? TYPE_SHOP
                : (hasRole(me, "BUYER") || hasRole(me, "USER")) ? TYPE_BUYER
                : null;
        if (type == null) {
            throw new AppException(ErrorCode.WALLET_NOT_FOUND);
        }
        return toResponse(getOrCreateWallet(me, type));
    }

    @Override
    @Transactional
    public Page<WalletTransactionResponse> getMyTransactions(int page, int size) {
        WalletResponse w = getMyWallet();
        return walletTransactionRepository
                .findByWallet_WalletIdOrderByCreatedAtDescIdDesc(w.getWalletId(), PageRequest.of(Math.max(page, 0), clampSize(size)))
                .map(this::toTxResponse);
    }

    @Override
    @Transactional
    public WalletResponse getPlatformWallet() {
        return toResponse(getPlatformWalletEntity());
    }

    @Override
    @Transactional
    public Page<WalletTransactionResponse> getPlatformTransactions(int page, int size) {
        Wallet w = getPlatformWalletEntity();
        return walletTransactionRepository
                .findByWallet_WalletIdOrderByCreatedAtDescIdDesc(w.getWalletId(), PageRequest.of(Math.max(page, 0), clampSize(size)))
                .map(this::toTxResponse);
    }

    // ───────────────────────────── Tính toán ─────────────────────────────

    /** Kết quả chia tiền của 1 đơn, làm tròn tới đồng */
    private record Split(BigDecimal goods, BigDecimal shippingFee, BigDecimal shopVoucher,
                         BigDecimal platformVoucher, BigDecimal platformFreeship, BigDecimal buyerPaid,
                         BigDecimal farmerFee, BigDecimal shipperFee, BigDecimal shopReceive,
                         BigDecimal shipperReceive, BigDecimal platformReceive, BigDecimal platformVoucherSubsidy) {
    }

    private Split computeSplit(Order order) {
        return computeSplit(order, false);
    }

    /** assumeShipper = true: tính như đơn sẽ có Shipper giao (dùng khi tạm giữ, lúc chưa có Shipper nhận) */
    private Split computeSplit(Order order, boolean assumeShipper) {
        boolean withShipper = assumeShipper || order.getShipper() != null;
        List<OrderDetail> details = orderDetailRepository.findByOrder_OrderId(order.getOrderId());
        BigDecimal goods = details.stream()
                .map(d -> nz(d.getUnitPrice()).multiply(BigDecimal.valueOf(d.getQuantity() != null ? d.getQuantity() : 0)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal shippingFee = nz(order.getShippingFee());

        BigDecimal refundAmount = nz(order.getRefundAmount());
        BigDecimal netGoods = goods.subtract(refundAmount).max(BigDecimal.ZERO);

        BigDecimal shopVoucher = BigDecimal.ZERO;
        BigDecimal platformVoucher = BigDecimal.ZERO;
        BigDecimal platformFreeship = BigDecimal.ZERO;
        List<VoucherUsage> usages = voucherUsageRepository.findByOrder(order);
        if (usages != null) {
            for (VoucherUsage u : usages) {
                BigDecimal amt = nz(u.getDiscountAmount());
                Voucher v = u.getVoucher();
                boolean adminVoucher = v != null && (
                        (v.getShop() != null && v.getShop().getRole() != null && "ADMIN".equalsIgnoreCase(v.getShop().getRole().getName()))
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.PLATFORM
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.SYSTEM
                        || v.getVoucherScope() == com.sang.be_capnong.enums.VoucherScope.WELCOME
                );
                if (!adminVoucher) {
                    shopVoucher = shopVoucher.add(amt);
                } else if (isShippingVoucher(v)) {
                    platformFreeship = platformFreeship.add(amt);
                } else {
                    platformVoucher = platformVoucher.add(amt);
                }
            }
        }

        goods = money(goods);
        netGoods = money(netGoods);
        shippingFee = money(shippingFee);
        shopVoucher = money(shopVoucher).min(netGoods.add(shippingFee));
        platformVoucher = money(platformVoucher);
        platformFreeship = money(platformFreeship).min(shippingFee);

        BigDecimal buyerPaid = money(nz(order.getTotalAmount()));
        BigDecimal feeBase = netGoods.subtract(shopVoucher).max(BigDecimal.ZERO);
        BigDecimal farmerFee = money(feeBase.multiply(farmerFeeRate));
        BigDecimal shopReceive = feeBase.subtract(farmerFee);
        BigDecimal shipperFee = withShipper ? money(shippingFee.multiply(shipperFeeRate)) : BigDecimal.ZERO;
        BigDecimal shipperReceive = withShipper ? shippingFee.subtract(shipperFee) : BigDecimal.ZERO;

        BigDecimal platformReceive;
        if (order.getStatus() == OrderStatus.FAILED || order.getStatus() == OrderStatus.CANCELLED) {
            farmerFee = BigDecimal.ZERO;
            shopReceive = BigDecimal.ZERO;
            boolean shipperPaid = order.getShipperPaidAt() != null && order.getShipper() != null;
            if (!shipperPaid) {
                shipperFee = BigDecimal.ZERO;
                shipperReceive = BigDecimal.ZERO;
                platformReceive = BigDecimal.ZERO;
            } else {
                boolean isOnline = "PAYOS".equalsIgnoreCase(order.getPaymentMethod())
                        || "TRANSFER".equalsIgnoreCase(order.getPaymentMethod());
                boolean isPrepaid = isOnline || nz(order.getWalletPaidAmount()).signum() > 0;
                if (isPrepaid) {
                    platformReceive = shipperFee;
                } else {
                    buyerPaid = BigDecimal.ZERO;
                    platformReceive = shipperReceive.negate();
                }
            }
        } else {
            // Phần còn lại thuộc về sàn. Bất biến: buyerPaid = shopReceive + shipperReceive + platformReceive + refundAmount
            platformReceive = buyerPaid.subtract(shopReceive).subtract(shipperReceive).subtract(refundAmount);
        }
        BigDecimal platformVoucherSubsidy = farmerFee.add(shipperFee).subtract(platformFreeship).subtract(platformReceive);

        return new Split(goods, shippingFee, shopVoucher, platformVoucher, platformFreeship, buyerPaid,
                farmerFee, shipperFee, shopReceive, shipperReceive, platformReceive, platformVoucherSubsidy);
    }

    private boolean isShippingVoucher(Voucher v) {
        if (v == null) return false;
        if (v.getVoucherTarget() == VoucherTarget.SHIPPING) return true;
        if (v.getVoucherType() == VoucherType.FREE_SHIPPING) return true;
        return v.getVoucherTarget() == null && v.getVoucherCode() != null
                && v.getVoucherCode().toUpperCase().contains("FREESHIP");
    }

    private OrderSettlementResponse buildSettlement(Order order) {
        Split s = computeSplit(order);
        List<WalletTransactionResponse> txs = walletTransactionRepository.findByOrder_OrderIdOrderByIdAsc(order.getOrderId())
                .stream().map(this::toTxResponse).toList();
        return OrderSettlementResponse.builder()
                .orderId(order.getOrderId())
                .orderStatus(order.getStatus() != null ? order.getStatus().name() : null)
                .paymentMethod(order.getPaymentMethod())
                .settled(order.getSettledAt() != null)
                .settledAt(order.getSettledAt())
                .goodsAmount(s.goods)
                .shippingFee(s.shippingFee)
                .shopVoucherDiscount(s.shopVoucher)
                .platformVoucherDiscount(s.platformVoucher)
                .platformFreeshipDiscount(s.platformFreeship)
                .buyerPaid(s.buyerPaid)
                .farmerFeeRate(farmerFeeRate)
                .farmerFee(s.farmerFee)
                .shipperFeeRate(shipperFeeRate)
                .shipperFee(s.shipperFee)
                .shop(party(order.getShop()))
                .shopReceive(s.shopReceive)
                .shipper(party(order.getShipper()))
                .shipperReceive(s.shipperReceive)
                .platformReceive(s.platformReceive)
                .codAmount(order.getCodAmount())
                .codCashCollectedAt(order.getCodCashConfirmedAt())
                .codSettled(order.getCodSettled())
                .codSettledAt(order.getCodSettledAt())
                .refundAmount(order.getRefundAmount())
                .refundReason(order.getRefundReason())
                .transactions(txs)
                .build();
    }

    // ───────────────────────────── Ví & bút toán ─────────────────────────────

    private Wallet getOrCreateWallet(User user, String type) {
        if (TYPE_BUYER.equals(type)) {
            Optional<Wallet> existing = walletRepository.findFirstByUser_IdAndType(user.getId(), TYPE_BUYER)
                    .or(() -> walletRepository.findFirstByUser_IdAndType(user.getId(), TYPE_REFERRAL));
            if (existing.isPresent()) return existing.get();
        } else {
            Optional<Wallet> existing = walletRepository.findFirstByUser_IdAndType(user.getId(), type);
            if (existing.isPresent()) return existing.get();
        }
        try {
            return walletRepository.save(Wallet.builder()
                    .user(user)
                    .type(type)
                    .status(WalletStatus.ACTIVE)
                    .createAt(LocalDateTime.now())
                    .updateAt(LocalDateTime.now())
                    .build());
        } catch (DataIntegrityViolationException ex) {
            return walletRepository.findFirstByUser_IdAndType(user.getId(), type)
                    .orElseThrow(() -> ex);
        }
    }

    private Wallet getPlatformWalletEntity() {
        return walletRepository.findFirstByType(TYPE_PLATFORM).orElseGet(() -> {
            User admin = userRepository.findByRole_NameAndManagedHubIsNull("ADMIN").stream()
                    .min(Comparator.comparingInt(User::getId))
                    .orElseThrow(() -> new AppException(ErrorCode.PLATFORM_WALLET_OWNER_MISSING));
            return getOrCreateWallet(admin, TYPE_PLATFORM);
        });
    }

    /** Cộng (amount > 0) hoặc trừ (amount < 0) ví và ghi sổ cái. Bỏ qua bút toán 0đ. */
    private void credit(Wallet wallet, Order order, WalletTransactionType type, BigDecimal amount, String description) {
        creditWithIdempotency(wallet, order, type, amount, description, null);
    }

    private void creditWithIdempotency(Wallet wallet, Order order, WalletTransactionType type,
                                       BigDecimal amount, String description, String idempotencyKey) {
        if (amount == null || amount.signum() == 0) {
            return;
        }
        if (idempotencyKey != null && walletTransactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }
        Wallet locked = walletRepository.findByIdForUpdate(wallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));
        if (idempotencyKey != null && walletTransactionRepository.existsByIdempotencyKey(idempotencyKey)) {
            return;
        }
        BigDecimal balanceBefore = nz(locked.getTotalBalance());
        BigDecimal newBalance = balanceBefore.add(amount);
        locked.setTotalBalance(newBalance);
        if (type == WalletTransactionType.SHOP_INCOME || type == WalletTransactionType.SHIPPER_INCOME
                || type == WalletTransactionType.SHOP_REFUND_DEDUCT) {
            locked.setTotalRevenueAllTime(nz(locked.getTotalRevenueAllTime()).add(amount).max(BigDecimal.ZERO));
        }
        if (type == WalletTransactionType.PLATFORM_FARMER_FEE || type == WalletTransactionType.PLATFORM_SHIPPER_FEE
                || type == WalletTransactionType.PLATFORM_REFUND_DEDUCT) {
            locked.setCommissionWallet(nz(locked.getCommissionWallet()).add(amount).max(BigDecimal.ZERO));
            locked.setTotalRevenueAllTime(nz(locked.getTotalRevenueAllTime()).add(amount).max(BigDecimal.ZERO));
        }
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .idempotencyKey(idempotencyKey)
                .type(type)
                .amount(amount)
                .balanceBefore(balanceBefore)
                .balanceAfter(newBalance)
                .frozenAfter(nz(locked.getFrozenBalance()))
                .codReservedAfter(nz(locked.getCodReserved()))
                .description(description)
                .createdAt(LocalDateTime.now())
                .build());
    }

    @Override
    @Transactional
    public void creditReferralCommission(User referrer, Order order, Long referralCommissionId, BigDecimal amount, String description) {
        if (amount == null || amount.signum() <= 0) {
            return;
        }
        Wallet buyerWallet = getOrCreateWallet(referrer, TYPE_BUYER);
        Wallet locked = walletRepository.findByIdForUpdate(buyerWallet.getWalletId())
                .orElseThrow(() -> new AppException(ErrorCode.WALLET_NOT_FOUND));

        BigDecimal newBalance = money(nz(locked.getTotalBalance()).add(amount));
        locked.setTotalBalance(newBalance);
        locked.setTotalRevenueAllTime(money(nz(locked.getTotalRevenueAllTime()).add(amount)));
        locked.setUpdateAt(LocalDateTime.now());
        walletRepository.save(locked);

        walletTransactionRepository.save(WalletTransaction.builder()
                .wallet(locked)
                .order(order)
                .referralCommissionId(referralCommissionId)
                .type(WalletTransactionType.REFERRAL_COMMISSION)
                .amount(amount)
                .balanceAfter(newBalance)
                .frozenAfter(nz(locked.getFrozenBalance()))
                .description(description)
                .createdAt(LocalDateTime.now())
                .build());

        // Ghi nợ tương ứng từ ví Sàn (TYPE_PLATFORM) để bảo toàn cân đối kế toán hệ thống
        Wallet platform = getPlatformWalletEntity();
        credit(platform, order, WalletTransactionType.PLATFORM_REFERRAL_PAYOUT, amount.negate(),
                "Chi trả hoa hồng tiếp thị liên kết #" + referralCommissionId
                        + (order != null ? " (Đơn #" + order.getOrderId() + ")" : "") + ": -" + vnd(amount));

        log.info("[Wallet] Credited referral commission {} to referrer #{} (buyer wallet #{}, debited platform #{}). New balance={}",
                amount, referrer.getId(), locked.getWalletId(), platform.getWalletId(), newBalance);
    }

    private WalletResponse toResponse(Wallet w) {
        BigDecimal codHolding = null;
        if (TYPE_SHIPPER.equals(w.getType())) {
            codHolding = orderRepository.findByCodCashConfirmedAtIsNotNullAndCodSettledFalseOrderByCodCashConfirmedAtAsc().stream()
                    .filter(o -> o.getShipper() != null && o.getShipper().getId() == w.getUser().getId())
                    .map(o -> nz(o.getCodAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        User owner = w.getUser();
        return WalletResponse.builder()
                .walletId(w.getWalletId())
                .type(w.getType())
                .userId(owner.getId())
                .ownerName(TYPE_PLATFORM.equals(w.getType()) ? "Sàn CapNong"
                        : owner.getShopName() != null ? owner.getShopName() : owner.getFullName())
                .status(w.getStatus() != null ? w.getStatus().name() : null)
                .balance(nz(w.getTotalBalance()))
                .frozenBalance(nz(w.getFrozenBalance()))
                .totalRevenueAllTime(nz(w.getTotalRevenueAllTime()))
                .totalWithdrawn(nz(w.getTotalWithdrawn()))
                .commissionEarned(TYPE_PLATFORM.equals(w.getType()) ? nz(w.getCommissionWallet()) : null)
                .codCashHolding(codHolding)
                .codReserved(nz(w.getCodReserved()))
                .availableBalance(nz(w.getTotalBalance()).subtract(nz(w.getCodReserved())))
                .updatedAt(w.getUpdateAt())
                .build();
    }

    private WalletTransactionResponse toTxResponse(WalletTransaction t) {
        return WalletTransactionResponse.builder()
                .id(t.getId())
                .walletId(t.getWallet().getWalletId())
                .walletType(t.getWallet().getType())
                .orderId(t.getOrder() != null ? t.getOrder().getOrderId() : null)
                .returnId(returnIdOf(t.getType(), t.getIdempotencyKey(), t.getDescription()))
                .type(t.getType().name())
                .amount(t.getAmount())
                .balanceAfter(t.getBalanceAfter())
                .frozenAfter(t.getFrozenAfter())
                .hold(HOLD_TYPES.contains(t.getType())
                        || (CAMPAIGN_ESCROW_TYPES.contains(t.getType()) && TYPE_PLATFORM.equals(t.getWallet().getType())))
                .reserve(t.getType() == WalletTransactionType.COD_RESERVED
                        || t.getType() == WalletTransactionType.COD_RESERVE_RELEASED)
                .description(t.getDescription())
                .createdAt(t.getCreatedAt())
                .build();
    }

    private static final java.util.regex.Pattern RETURN_KEY = java.util.regex.Pattern.compile("^RET_[A-Z_]+:(\\d+)$");
    private static final java.util.regex.Pattern RETURN_DESC = java.util.regex.Pattern.compile(
            "yêu cầu(?: hoàn)? #(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);

    /**
     * Mã yêu cầu hoàn trả của bút toán, null nếu không thuộc đơn hoàn.
     * Bút toán hoàn đều ghi idempotencyKey dạng "RET_...:{returnId}"; riêng cước ship hoàn của Shop
     * không có key nên đọc từ mô tả "Yêu cầu hoàn #{id}".
     */
    static Integer returnIdOf(WalletTransactionType type, String idempotencyKey, String description) {
        if (idempotencyKey != null) {
            java.util.regex.Matcher m = RETURN_KEY.matcher(idempotencyKey);
            if (m.matches()) return Integer.valueOf(m.group(1));
        }
        if ((type == WalletTransactionType.SHOP_RETURN_SHIPPING_DEDUCT
                || type == WalletTransactionType.SHOP_RETURN_SHIPPING_REFUND) && description != null) {
            java.util.regex.Matcher m = RETURN_DESC.matcher(description);
            if (m.find()) return Integer.valueOf(m.group(1));
        }
        return null;
    }

    // ───────────────────────────── Tiện ích ─────────────────────────────

    private void notifyAdminsAfterCommit(String title, String message, String type, Integer referenceId) {
        List<User> admins = userRepository.findByRole_NameAndManagedHubIsNull("ADMIN").stream()
                .filter(a -> a.getManagedCampaign() == null)
                .toList();
        for (User admin : admins) {
            sendNotificationAfterCommit(admin, title, message, type, referenceId);
        }
    }

    private void sendNotificationAfterCommit(User user, String title, String message, String type, Integer referenceId) {
        if (user == null) return;
        int userId = user.getId();
        Runnable send = () -> {
            try {
                User target = userRepository.findById(userId).orElse(user);
                notificationService.sendNotificationToUser(target, title, message, type, referenceId);
            } catch (Exception e) {
                log.warn("[Wallet] Notify user #{} failed: {}", userId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    private User currentUser() {
        String subject = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findById(Integer.parseInt(subject))
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
    }

    private static boolean hasRole(User u, String role) {
        return u.getRole() != null && role.equalsIgnoreCase(u.getRole().getName());
    }

    private static OrderSettlementResponse.Party party(User u) {
        if (u == null) return null;
        return OrderSettlementResponse.Party.builder()
                .userId(u.getId())
                .name(u.getShopName() != null ? u.getShopName() : u.getFullName())
                .build();
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), 100);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal money(BigDecimal v) {
        return nz(v).setScale(0, RoundingMode.HALF_UP);
    }

    private static String vnd(BigDecimal v) {
        return String.format(Locale.US, "%,.0fđ", nz(v)).replace(',', '.');
    }

    private static String pct(BigDecimal rate) {
        return nz(rate).multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString() + "%";
    }
}
