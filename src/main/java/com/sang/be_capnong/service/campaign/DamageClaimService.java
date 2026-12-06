package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.campaign.DamageClaimRequest;
import com.sang.be_capnong.dto.request.campaign.DamageClaimReviewRequest;
import com.sang.be_capnong.dto.response.campaign.DamageClaimResponse;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.PreOrderDamageClaim;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Báo hàng hư cho đơn đặt trước chiến dịch (thay cho hoàn hàng).
 * <ol>
 *   <li>Đơn đã giao: trong {@value #CLAIM_WINDOW_HOURS} giờ, người mua tự cân phần hư, chụp 1–5 ảnh (cân + hàng) và gửi.</li>
 *   <li>Admin xem ảnh, chốt số kg chấp nhận (≤ số kg khai), sàn trả tiền từ ví sàn vào ví người mua = kg x giá/kg.</li>
 *   <li>Không cần gửi hàng về; mỗi đơn chỉ có 1 yêu cầu chờ duyệt, tổng kg báo không vượt số kg của đơn.</li>
 * </ol>
 */
public interface DamageClaimService {

    int CLAIM_WINDOW_HOURS = 24;

    /** Hạn báo hư của đơn (null nếu chưa giao) */
    static LocalDateTime deadline(PreOrder p) {
        return p.getDeliveredAt() == null ? null : p.getDeliveredAt().plusHours(CLAIM_WINDOW_HOURS);
    }

    DamageClaimResponse submit(int preOrderId, DamageClaimRequest request);

    List<DamageClaimResponse> myClaims(int preOrderId);

    List<DamageClaimResponse> campaignClaims(int campaignId);

    List<DamageClaimResponse> allClaims();

    /** Admin duyệt: sàn trả tiền phần hư từ ví sàn vào ví người mua */
    DamageClaimResponse approve(int claimId, DamageClaimReviewRequest request);

    DamageClaimResponse reject(int claimId, DamageClaimReviewRequest request);

    DamageClaimResponse toResponse(PreOrderDamageClaim c);
}
