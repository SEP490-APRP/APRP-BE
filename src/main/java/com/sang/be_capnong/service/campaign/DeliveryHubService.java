package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.DeliveryHubRequest;
import com.sang.be_capnong.dto.response.campaign.CampaignHubOptionResponse;
import com.sang.be_capnong.dto.response.hub.DeliveryHubResponse;
import com.sang.be_capnong.entity.DeliveryHub;

import java.util.List;

/** Điểm trung chuyển: admin quản lý, hệ thống gán hub gần người mua nhất khi đưa đơn ra hub */
public interface DeliveryHubService {

    List<DeliveryHubResponse> list(boolean activeOnly);

    /** Danh sách Hub đang hoạt động (tối giản toạ độ & địa chỉ) phục vụ lập kế hoạch giao hàng chiến dịch */
    List<CampaignHubOptionResponse> listActiveHubOptions();

    DeliveryHubResponse create(DeliveryHubRequest request);

    DeliveryHubResponse update(int hubId, DeliveryHubRequest request);

    /** Ngưng dùng hub: không xoá vì đơn cũ còn trỏ tới */
    DeliveryHubResponse deactivate(int hubId);

    DeliveryHub find(int hubId);

    /** Hub đang hoạt động gần toạ độ nhất; không có toạ độ hoặc chưa có hub thì trả null */
    DeliveryHub nearest(Double lat, Double lng);
}
