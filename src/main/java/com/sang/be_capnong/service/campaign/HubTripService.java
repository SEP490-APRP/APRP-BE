package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.HubTripBoxRequest;
import com.sang.be_capnong.dto.request.hub.HubTripShortageRequest;
import com.sang.be_capnong.dto.request.hub.HubTripSyncRequest;
import com.sang.be_capnong.dto.response.hub.HubTripResponse;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.User;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chuyến xe chở hàng từ điểm tập kết ra hub:
 * admin lập kế hoạch (kêu gọi trước, chốt sau khi cân), tài xế nhận chuyến / lấy hàng / giao tới hub.
 */
public interface HubTripService {

    List<HubTripResponse> listForCampaign(int campaignId);

    List<HubTripResponse> sync(int campaignId, HubTripSyncRequest request);

    boolean trucksCalled(int campaignId);

    String hubStageOf(int campaignId, int orderId);

    Set<Integer> orderIdsArrived(int campaignId);

    Set<Integer> orderIdsOnTheWay(int campaignId);

    List<HubTripResponse> openTrips();

    List<HubTripResponse> myTrips();

    HubTripResponse accept(int tripId);

    HubTripResponse decline(int tripId);

    HubTripResponse release(int tripId);

    HubTripResponse loadBoxes(int tripId, HubTripBoxRequest request);

    HubTripResponse reportShortage(int tripId, HubTripShortageRequest request);

    HubTripResponse resolveShortageRestocked(int tripId);

    HubTripResponse resolveShortageDepartPartial(int tripId);

    HubTripResponse start(int tripId, String photoUrl);

    HubTripResponse arriveStop(int tripId, int hubId, String photoUrl);

    User driverOf(int campaignId, int orderId);

    HubTrip tripOfOrder(int campaignId, int orderId);

    void recordDamagePenalty(int tripId, int orderId, BigDecimal penalty);

    void tryFinishTripOnHubReceived(int campaignId, int hubId);

    Map<Integer, HubTrip> tripsByOrderId(int campaignId);
}
