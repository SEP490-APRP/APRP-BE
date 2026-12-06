package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.campaign.AdminCampaignInviteRequest;
import com.sang.be_capnong.dto.request.proposal.CampaignProposalRequest;
import com.sang.be_capnong.dto.request.proposal.ProposalApproveRequest;
import com.sang.be_capnong.dto.request.proposal.ProposalInviteRequest;
import com.sang.be_capnong.dto.request.proposal.ProposalReplyRequest;
import com.sang.be_capnong.dto.response.campaign.CampaignResponse;
import com.sang.be_capnong.dto.response.proposal.CampaignProposalResponse;
import com.sang.be_capnong.dto.response.proposal.NearbyShopResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * Shop đề xuất mở chiến dịch giải cứu, mời shop lân cận, gửi admin duyệt.
 * Admin có thể gộp nhiều đơn gần nhau thành 1 chiến dịch nháp. Shop khởi xướng không có ưu đãi riêng:
 * khi admin đăng lời kêu gọi, mọi shop (kể cả shop không được mời) đăng ký như bình thường.
 */
public interface CampaignProposalService {

    BigDecimal MIN_SUBMIT_KG = BigDecimal.valueOf(200);
    double DEFAULT_RADIUS_KM = 10;
    double MAX_RADIUS_KM = 50;

    CampaignProposalResponse create(CampaignProposalRequest req);

    CampaignProposalResponse update(int id, CampaignProposalRequest req);

    CampaignProposalResponse get(int id);

    List<CampaignProposalResponse> my();

    List<CampaignProposalResponse> myInvites();

    List<NearbyShopResponse> nearbyShops(int id, Double radiusKm, boolean sameCategoryOnly);

    CampaignProposalResponse invite(int id, ProposalInviteRequest req);

    CampaignProposalResponse removeMember(int id, int shopId);

    CampaignProposalResponse submit(int id);

    CampaignProposalResponse withdraw(int id);

    CampaignProposalResponse acceptInvite(int memberId, ProposalReplyRequest req);

    CampaignProposalResponse declineInvite(int memberId);

    CampaignProposalResponse acceptAdjustment(int proposalId);

    CampaignProposalResponse declineAdjustment(int proposalId);

    List<CampaignProposalResponse> adminList(String status);

    CampaignProposalResponse adminGet(int id);

    CampaignResponse approve(ProposalApproveRequest req);

    CampaignProposalResponse requestChanges(int id, ProposalReplyRequest req);

    CampaignProposalResponse reject(int id, ProposalReplyRequest req);

    int expireStaleInvites();

    List<NearbyShopResponse> adminNearbyShops(int campaignId, Double radiusKm, boolean sameCategoryOnly);

    List<NearbyShopResponse> adminSearchShops(int campaignId, String q);

    int adminInviteShops(int campaignId, AdminCampaignInviteRequest req);
}
