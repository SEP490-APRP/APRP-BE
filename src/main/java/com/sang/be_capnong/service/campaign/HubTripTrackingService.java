package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.HubTripLocationRequest;
import com.sang.be_capnong.dto.response.hub.HubTripLocationResponse;
import com.sang.be_capnong.dto.response.hub.HubTripSummaryResponse;
import com.sang.be_capnong.dto.response.hub.HubTripTrackingResponse;
import com.sang.be_capnong.entity.HubTrip;

import java.security.Principal;
import java.util.List;

/** Theo dõi vị trí realtime và trạng thái lộ trình xe tải chở hàng chiến dịch từ điểm tập kết ra các Hub */
public interface HubTripTrackingService {

    HubTripTrackingResponse getAdminTracking(int tripId);

    HubTripTrackingResponse getShipperTracking(int tripId);

    List<HubTripSummaryResponse> getHubIncomingTrips(int hubId);

    boolean canPublishLocation(Integer tripId, Principal principal);

    HubTripLocationResponse updateAndBroadcastLocation(HubTripLocationRequest request, Principal principal);

    void broadcastTripStateChange(HubTrip trip);

    void broadcastTripStateChange(int tripId);

    void broadcastTripDroppedFromHubs(int tripId, java.util.Collection<Integer> droppedHubIds);
}
