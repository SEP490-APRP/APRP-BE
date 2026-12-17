package com.sang.be_capnong.repository;

import com.sang.be_capnong.entity.ReferralClick;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public interface ReferralClickRepository extends JpaRepository<ReferralClick, Long> {

    long countByIpAddressAndCreatedAtAfter(String ipAddress, LocalDateTime after);

    long countByReferralLink_IdAndIpAddressAndCreatedAtAfter(Long linkId, String ipAddress, LocalDateTime after);

    @Modifying
    @Query("DELETE FROM ReferralClick c WHERE c.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") LocalDateTime cutoff);
}

