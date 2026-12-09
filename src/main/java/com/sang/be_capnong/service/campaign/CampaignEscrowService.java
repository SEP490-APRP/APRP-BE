package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.entity.CampaignDeposit;
import com.sang.be_capnong.entity.CampaignFarmRegistration;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.User;

import java.math.BigDecimal;

/**
 * Bút toán ví cho chiến dịch giải cứu (escrow tiền cọc).
 * Tiền cọc nằm trong frozenBalance của ví Sàn tới khi giải ngân cho nhà vườn hoặc hoàn cho người mua.
 * Tính idempotent do caller đảm bảo: chỉ gọi khi đã khoá dòng CampaignDeposit / PreOrder và kiểm tra trạng thái.
 */
public interface CampaignEscrowService {

    /** Số dư ví người mua dùng được để trả cọc */
    BigDecimal buyerBalance(User buyer);

    /** Người mua trả (một phần) cọc bằng ví: trừ số dư ví người mua */
    void payDepositFromWallet(PreOrder p, BigDecimal amount);

    /** Đơn đặt trước huỷ khi chưa cọc xong: trả lại phần đã trừ ví */
    void refundDepositWalletPart(PreOrder p, BigDecimal amount);

    /** Cọc PayOS đã vào sàn: ví Sàn tạm giữ (frozen +) */
    void holdDeposit(CampaignDeposit deposit);

    /** Chiến dịch huỷ: Sàn gỡ tạm giữ, người mua nhận lại cọc vào ví CapNong */
    void refundDeposit(CampaignDeposit deposit);

    /** Thiếu hàng: hoàn một phần cọc (thùng không giao được) vào ví người mua */
    void refundDepositPart(CampaignDeposit deposit, BigDecimal amount);

    /** Chiến dịch hoàn thành: gỡ tạm giữ, chuyển sang số dư khả dụng của ví Sàn để trả nhà vườn */
    void releaseDeposit(CampaignDeposit deposit);

    /** Phần còn lại đã thu lúc giao hàng (tiền mặt shipper thu hoặc người mua tự đến điểm tập kết trả) */
    void recordRemainingCollected(PreOrder p);

    /** Giải ngân phần tiền ròng cho một lô nhà vườn (từ ví Sàn sang ví Nhà vườn) */
    void payoutFarm(CampaignFarmRegistration reg, BigDecimal netAmount);

    /** Shipper nhận giao đơn đặt trước: ký quỹ bằng số tiền thu hộ còn lại của đơn */
    BigDecimal reserveShipperCod(PreOrder p, User shipper);

    /** Số dư khả dụng của ví shipper để ký quỹ nhận đơn */
    BigDecimal shipperAvailable(User shipper);

    /** Nhả ký quỹ thu hộ của shipper khi trả đơn hoặc giao thất bại */
    void releaseShipperCod(PreOrder p, String reason);

    /** Điều chỉnh ký quỹ thu hộ khi thay đổi số tiền cần thu hộ */
    void adjustShipperCodReserve(PreOrder p, BigDecimal newRemaining);

    /** Ghi nhận tiền mặt thu hộ shipper đã thu khi giao thành công */
    void shipperCashCollected(PreOrder p);

    /** Trả công giao hàng chặng cuối cho shipper sau khi khấu trừ phí dịch vụ */
    BigDecimal payShipper(PreOrder p, BigDecimal gross, BigDecimal feeRate, String what);

    /** Trả cước vận chuyển chuyến xe ra hub cho tài xế */
    BigDecimal payHubTrip(User driver, String what, BigDecimal gross, BigDecimal feeRate);

    /** Tài xế nhận chuyến xe ra hub: ký quỹ 50% giá trị hàng hoá trên chuyến */
    BigDecimal reserveDriverTripDeposit(HubTrip trip, User driver, BigDecimal required);

    /** Khấu trừ tiền hư hỏng hàng hoá vào tiền ký quỹ của tài xế */
    BigDecimal deductDriverTripDamage(HubTrip trip, PreOrder p, BigDecimal damageAmount);

    /** Ghi nhận tiền bồi thường tài xế chuyển khoản QR trực tiếp vào ví Admin/Sàn (không trừ ví tài xế) */
    BigDecimal recordDriverQrDamageCompensation(HubTrip trip, PreOrder p, BigDecimal damageAmount);

    /** Hoàn trả một phần tiền ký quỹ chuyến xe khi chuyến có điều chỉnh */
    BigDecimal releaseDriverTripDepositPart(HubTrip trip, BigDecimal amount, String reason);

    /** Hoàn trả toàn bộ phần ký quỹ còn lại của chuyến xe */
    BigDecimal releaseDriverTripDeposit(HubTrip trip, String reason);

    /** Bồi thường hàng hư từ ví Sàn vào ví người mua */
    void compensateDamage(PreOrder p, BigDecimal amount, BigDecimal kg);
}
