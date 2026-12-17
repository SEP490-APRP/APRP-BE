package com.sang.be_capnong.scheduler;

import com.sang.be_capnong.config.ReferralProperties;
import com.sang.be_capnong.entity.ReferralCommission;
import com.sang.be_capnong.repository.ReferralAttributionRepository;
import com.sang.be_capnong.repository.ReferralClickRepository;
import com.sang.be_capnong.repository.ReferralCommissionRepository;
import com.sang.be_capnong.service.ReferralSettlementService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Quét bù định kỳ các khoản hoa hồng PENDING của những đơn hàng đã quyết toán và hết thời hạn 24h hoàn hàng,
 * đồng thời dọn dẹp log click cũ và đánh dấu attribution hết hạn.
 */
@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class ReferralCommissionRetryScheduler {

    ReferralCommissionRepository referralCommissionRepository;
    ReferralClickRepository referralClickRepository;
    ReferralAttributionRepository referralAttributionRepository;
    ReferralSettlementService referralSettlementService;
    ReferralProperties referralProperties;

    @Scheduled(fixedDelayString = "${capnong.referral.retry-delay-ms:300000}", initialDelay = 120000)
    public void retryPendingCommissionsOfSettledOrders() {
        try {
            List<ReferralCommission> pendings = referralCommissionRepository.findPendingCommissionsOfSettledOrders();
            if (pendings.isEmpty()) {
                return;
            }

            log.info("[ReferralRetryScheduler] Found {} pending referral commissions for settled orders to check/settle", pendings.size());
            for (ReferralCommission comm : pendings) {
                try {
                    referralSettlementService.settleSingleCommission(comm.getId());
                } catch (Exception e) {
                    log.error("[ReferralRetryScheduler] Failed to settle commission #{}: {}", comm.getId(), e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("[ReferralRetryScheduler] Scheduled scan failed: {}", e.getMessage(), e);
        }
    }

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void cleanupExpiredData() {
        try {
            LocalDateTime now = LocalDateTime.now();
            int retentionDays = Math.max(1, referralProperties.getClickRetentionDays());
            int deletedClicks = referralClickRepository.deleteOlderThan(now.minusDays(retentionDays));
            int expiredAttrs = referralAttributionRepository.markExpiredAttributions(now);
            if (deletedClicks > 0 || expiredAttrs > 0) {
                log.info("[ReferralCleanup] Deleted {} click logs (>{}d) and marked {} expired attributions",
                        deletedClicks, retentionDays, expiredAttrs);
            }
        } catch (Exception e) {
            log.error("[ReferralCleanup] Cleanup failed: {}", e.getMessage(), e);
        }
    }
}

