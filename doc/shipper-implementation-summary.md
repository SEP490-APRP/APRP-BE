# Báo Cáo Tổng Hợp Triển Khai Sửa Lỗi & Cải Thiện Luồng Shipper (BE + Mobile)

Tài liệu này tổng hợp toàn bộ các hạng mục đã sửa, tối ưu và kiểm chứng trên **APRP-BE** và **APRP-Mobile** (không đụng `APRP-FE`), kèm danh sách các điểm **được giữ nguyên / tạm hoãn chờ team chốt** và **bộ Test Case trọng tâm** để bạn kiểm chứng thủ công trên DB seed (`d:\SEP\APRP-BE\db\seed_hcm_two_flows.sql`).

---

## Phần 1: Các hạng mục đã triển khai thành công

### A. Backend (`APRP-BE`) — Bảo mật, Nguồn tiền & Số dư Ví/COD

1. **Chặn bypass OTP & JWT khi tài khoản bị khóa / chưa ACTIVE**:
   - `AuthenticationServiceImpl`: Bắt buộc kiểm tra chữ ký HMAC (`MACVerifier`) và claims khi `refreshToken` / `logout`; đưa `validateUserNotLocked(user)` lên trước bước auto-verify ở `findOrCreateGoogleUser`.
   - `CustomJwtDecoder`: Từ chối JWT nếu user trong DB không ở trạng thái `UserStatus.ACTIVE`.
   - `UserServiceImpl`:
     * Xóa bỏ client `emailVerified` bypass khi tạo tài khoản Buyer / Shop / Shipper.
     * Siết `approveShipper`: chỉ duyệt user có role `SHIPPER` đang `PENDING`.
     * `deactivateUser`: chuyển sang `UserStatus.LOCKED`, ghi `lockedAt`, ép shipper offline; `activateUser` xóa `lockedAt`.
     * `getUserById`: ẩn/mask `email`, `cccd`, `licenseClass` (và `phoneNumber`/`address` với non-SHOP) khi không phải chính chủ hoặc Admin.
     * `countDeliveryFailures` / `resetCustomerPenalties`: áp dụng mốc `penaltyResetAt` thật sự thay vì bỏ qua reset.
2. **Bảo toàn số dư Ví, Ký quỹ COD (`codReserved`), Tạm giữ (`frozenBalance`) & Chống Race Condition**:
   - `Wallet` & `WalletSchemaFixer`: Thêm ràng buộc duy nhất `uk_wallets_user_type` theo `(user_id, type)`, khóa lạc quan `@Version`, backfill `version = 0` khi khởi động; `getOrCreateWallet` và `CampaignEscrowServiceImpl.userWallet` bắt `DataIntegrityViolationException` và truy vấn lại an toàn.
   - `WalletTransaction` & `WalletTransactionRepository`: Thêm `idempotencyKey` (unique), `balanceBefore`, `codReservedAfter`; kiểm tra `existsByIdempotencyKey` chống ghi trùng bút toán.
   - **Tách HTTP PayOS khỏi `@Transactional` DB lock**: `WalletServiceImpl.confirmTopup`, `PaymentServiceImpl.confirmPaymentFromClient`, `CampaignServiceImpl.confirmDepositPayment` thực hiện HTTP call ra ngoài rồi mới mở transaction ngắn với `TransactionTemplate` và `findByIdForUpdate`.
   - **Đơn kết hợp COD + Ví khi hoàn trả / giao thất bại (`WalletServiceImpl.settleFailedReturnOrder`)**:
     * Luôn gọi `releaseCodReserveInternal` để mở khóa ký quỹ COD cho shipper dù `walletPaidAmount > 0`.
     * Tính chuẩn `platformFreeship` + phần `prepaidPaid` hoàn về ví Buyer và lưu `Order.walletRefundedAmount` (tách khỏi hàng chờ hoàn thủ công `getRefundsDue`).
   - **Giao thành công đơn COD đã trả toàn phần bằng ví (`WalletServiceImpl.recordCodCashCollected`)**: Khi tiền mặt cần thu `<= 0`, đánh dấu `codSettled = true`, `CodPaymentStatus.SETTLED` ngay (thay vì kẹt `CONFIRMED`).
   - **Đơn hoàn trả (`ReturnRequestServiceImpl` + `WalletServiceImpl.processReturnRefund`)**:
     * Khóa `Order` bằng `findByIdForUpdate` và `ReturnRequest` bằng `lockReturnRequestById`; dùng khóa chống trùng theo từng `returnId` (`RET_*:<returnId>`).
     * Bồi hoàn `Order.walletRefundedAmount`, tính hoàn tiền pro-rata theo tỷ lệ giảm voucher (`computeEffectiveLineRefund`).
     * Tách loại bút toán phí sàn đơn hoàn trả sang `WalletTransactionType.RETURN_SHIPPER_SERVICE_FEE` (tránh trộn với phí ship đơn xuôi khi đối soát).
     * Khớp cước hoàn trả theo phí đơn gốc (bỏ qua giá trị tùy ý Shop truyền lên); hoàn lại phí ship hoàn cho Shop khi `isReturnGoods = false` hoặc `autoResolveAdminApprovedReturn`; tiếp tục chuyển thẳng `RETURN_PICKED_UP` nếu `alreadyPickedUpByShipper` sau `ADMIN_APPROVED`.
     * Tránh gắn Risk Flag oan cho người mua khi shipper đã lấy hàng hoàn (`shipper != null && pickedUpAt != null`).
     * Thêm `validateAccess` tại `checkPayoutStatus`.
   - **Chống cộng tiền ảo & giữ tính nhất quán Ví**:
     * `WalletServiceImpl.releaseHolds`: Chỉ cộng khi chênh lệch `net > 0` (`if (net.signum() > 0)`), không cộng nhầm khoản âm lên `frozenBalance`.
     * `WalletServiceImpl.releaseShipperFeeOnDelivered`: Mở đúng tổng `SHIPPER_INCOME_HOLD` từ sổ cái.
     * `WalletServiceImpl.getPlatformOverview`: Trừ `codReserved` khi tính `shipperAvailable`.
     * `WalletServiceImpl.requestWithdraw` & `approveWithdraw`: Rút tiền bắt buộc số nguyên (`scale <= 0`), user & wallet `ACTIVE`, giới hạn tối đa 5 lệnh `PENDING`, khóa dòng `Wallet` trước khi cập nhật `totalWithdrawn`.
     * `WalletServiceImpl.getOrderSettlement`: Mở quyền xem cho Buyer của đơn hàng.
   - **Bồi thường hư hỏng chuyến xe HubTrip (`CampaignEscrowServiceImpl` & `CampaignServiceImpl`)**:
     * `deductDriverTripDamage`: Ví Sàn chỉ nhận phần thực thu từ ví tài xế (`coveredFromWallet`), không cộng tiền ảo nếu ví tài xế âm nợ.
     * Sửa dấu ghi sổ trong `adjust`; bổ sung ghi `recordDamagePenalty` khi tất toán `QR_TRANSFER`; sửa câu cảnh báo trong `ShipperChatHandler` khớp `requiredDeposit = 0`.

### B. Backend (`APRP-BE`) — Vận hành Shipper, Khóa chéo, KYC & Tracking/Push

1. **Luồng đổi thông tin KYC / Phương tiện (`UserServiceImpl` — `O-03` đã chốt)**:
   - Cho phép Shipper tự cập nhật thông tin cá nhân (`fullName`, `phoneNumber`, `address`, avatar) mà vẫn giữ trạng thái `ACTIVE`.
   - Khi Shipper đang `ACTIVE` cập nhật các trường KYC/phương tiện (`vehicleType`, `vehicleNumber`, `license`, `licenseClass`, `cccd`, `licenseImageUrl`, `vehicleDocImageUrl`) qua `PUT /users/me`:
     * Chặn nếu đang có đơn/chuyến chưa hoàn tất (`SHIPPER_KYC_CHANGE_BUSY`, mã `18093`).
     * Bắt buộc đủ 2 ảnh giấy tờ (`licenseImageUrl` & `vehicleDocImageUrl` — `SHIPPER_KYC_DOCS_REQUIRED`, mã `18092`) và kiểm tra trùng biển số/GPLX (`VEHICLE_NUMBER_EXISTED` `18094`, `LICENSE_EXISTED` `18095`).
     * Tự chuyển trạng thái tài khoản sang `PENDING`, buộc Shipper offline để chờ Admin duyệt lại, và gửi thông báo cho Admin.
2. **Sửa Dead States, Khóa chéo, Đa chặng HubTrip (`O-09`) & Vùng mù tải trọng**:
   - `HubTripServiceImpl`:
     * Vá khoảng trống tải trọng `2001..2500 kg` trong `matchesTier`; khóa mở rộng Hub khi chuyến ở `ARRIVED_AT_SITE` trong `sync()`.
     * **Đa chặng `arriveStop()` & `tryFinishTripOnHubReceived()` (`O-09` đã chốt)**: Bỏ bắn thông báo `NOTI_NEXT_LEG` sớm ngay khi tài xế vừa bấm tới Hub 1 mà Admin Hub 1 chưa kiểm nhận; chỉ khi Admin Hub hiện tại xác nhận nhận hàng xong (`stopConfirmedNow || stopArrivedByAdminNow`) mới thông báo cho tài xế được phép chạy tiếp và bắn `NOTI_NEXT_LEG` cho Hub kế tiếp / Admin chiến dịch. Đồng thời cập nhật lại unit test `HubTripServiceRulesTest`.
   - `ShipperTaskGuard` & `ReturnRequestRepository`: Bổ sung `existsByShipper_IdAndStatusAndPickedUpAtIsNotNull` cho trạng thái `DISPUTED` để shipper đang giữ hàng hoàn tranh chấp không thể nhận thêm nhiệm vụ mới (`SHIPPER_HAS_PENDING_RETURN_DISPUTE`, mã `7014`).
   - `ShippingFeeServiceImpl`: Chặn khoảng cách bất thường `> 150 km` (`DISTANCE_OUT_OF_RANGE`, mã `7013`).
   - `AdminHubScopeInterceptor`: Bổ sung `/pre-orders/\d+/confirm-return` vào `CAMP_PUT`.
   - `OrderServiceImpl` & `OrderLifecycleScheduler`:
     * Khóa `findByIdForUpdate` ở `markOrderAsConfirmed` và `markOrderAsReady`; báo `notifyOrderTakenAfterCommit` khi đơn `READY` bị hủy.
     * Chỉ hoàn voucher khi hàng hoàn về Shop được xác nhận (`finishReturnReceived`) thay vì hoàn sớm ngay lúc bắt đầu `RETURNING_TO_SHOP`.
     * Thêm tự động xác nhận trả hàng về Shop sau 24h (`OrderLifecycleScheduler.autoConfirmReturnedToShopOrders`) và endpoint Admin xác nhận (`PUT /orders/{id}/admin-confirm-return`).
     * Cho phép Shipper `ACTIVE` xem chi tiết đơn `READY` chưa gán shipper (`getOrderById`); kiểm tra hợp lệ tọa độ ở `getReadyOrders`; tính `RETURNING_TO_SHOP` và `RETURNED_TO_SHOP` vào báo cáo đơn đang xử lý.
   - `CampaignServiceImpl` & `CampaignScheduler`: Giới hạn tối đa 3 lần retry trên `retryPreOrder`, kiểm tra `requireActiveShipper` khi `handoverFailedReturn`, bổ sung tự động xác nhận hoàn hàng Hub quá hạn 24h (`autoConfirmStaleFailedReturns`).
3. **Tracking GPS & Push Notifications**:
   - `ShipperWebSocketController` & `ShipperServiceImpl`: Lưu cờ `gpsOff` vào DB qua WS; sắp xếp `findOnlineSince` mới nhất trước; tắt tất cả dòng vị trí khi `goOfflineCurrentShipper`; validate tọa độ trước khi cập nhật `updatedAt`; suy diễn `deliveryPhase` phía server; ngừng theo dõi GPS khi đơn đạt `RETURNED_TO_SHOP`; bổ sung `paymentMethod`/`codAmount`/`totalAmount` và ảnh bằng chứng cho theo dõi đơn.
   - `DispatchServiceImpl`: Bổ sung thông báo & phát WS cho trạng thái `RETURNING_TO_SHOP` và `RETURNED_TO_SHOP`.
   - `WebSocketAuthChannelInterceptor`: Đóng chặt nhánh cuối của `enforceSubscribeScope` (fail-closed).
   - `ExpoPushServiceImpl` & `NotificationServiceImpl`: Bọc `deactivateTokens` trong `TransactionTemplate` (khắc phục `@Async` self-invocation thiếu TX); chỉ gán `orderId` push cho loại thông báo đơn hàng; gán kênh Android `order_updates` cho `RETURN_*`.

### C. Mobile (`APRP-Mobile`) — Logic, Auth, Dòng tiền & Đồng bộ Cài đặt

1. **Dòng tiền & DTO**:
   - `shipperOrders.ts` & `order/[id].tsx`: Sửa `codToCollect` dùng nullish coalescing (`codAmount ?? amountDue ?? (totalAmount - walletPaidAmount)`), không cộng nhầm `totalAmount` thành COD khi đơn COD đã thanh toán hết qua ví (`codAmount === 0`).
   - `order.types.ts` & `wallet.types.ts`: Bổ sung `amountDue`, `pickupProofUrls`, `RETURN_SHIPPER_SERVICE_FEE`, `balanceBefore`, `codReservedAfter`, `proofImageUrl`, `proofImageUrls`, `BankAccountResponse`, `BankAccountCreateRequest`.
   - `wallet.service.ts` & `useWalletQueries.ts` & `topup.ts`: Xóa các hàm mock admin dư thừa; tích hợp API Tài khoản ngân hàng đã lưu (`/wallets/bank-accounts`); thêm `useMyTopups`; thêm nhãn `RETURN_SHIPPER_SERVICE_FEE`.
2. **Auth, Logout & Session**:
   - `useAuthMutations.ts` (`useLogout`): Chuẩn hóa thứ tự đăng xuất an toàn: `goOffline` (nếu là shipper) → `unregisterPushNotificationsAsync` (khi JWT còn hiệu lực) → `chatSocketService.disconnect()` → `authService.logout()` → dọn store/cache.
   - `axiosInstance.ts` & `authErrors.ts`: Xử lý `403` với mã `1026` (LOCKED) và `1034` (ACCOUNT_DEACTIVATED) để tự động thoát phiên; nâng timeout upload avatar lên 60s trong `auth.service.ts`.
   - `verify-otp.tsx`: Đọc fallback role từ `response.result.role.name` khi chuyển màn `pending-approval`.
   - `useProfileQueries.ts`: Đồng bộ `kycStatus` vào session khi hồ sơ thay đổi.
3. **Thông báo, Cài đặt & GPS Broadcast**:
   - `shipperSettings.ts`, `settings.tsx`, `sound.service.ts`, `useShipperOffers.ts`: Liên kết thật 3 công tắc `Rung khi có đơn mới`, `Âm thanh thông báo`, `Thông báo hệ thống`; tách `playAlertSoundOnly()` tránh rung đúp; sửa thông báo yêu cầu khóa tài khoản dẫn về Hỗ trợ tài xế trung thực.
   - `pushNotification.ts` & `useNotificationListener.ts`: Chống hiển thị trùng thông báo foreground giữa 2 kênh STOMP local và Expo Remote Push trong vòng 30s; điều hướng `CHAT_MESSAGE` cho shipper thẳng vào `/shipper/messages/${conversationId}`; sửa deep-link phân loại thông báo chiến dịch.
   - `useShipperHeartbeat.ts`: Thêm cờ `cancelled` tránh gọi `goOnline` sau khi unmount/tắt nhận đơn; `useBroadcastLocation.ts`: lấy sẵn vị trí ban đầu (`getLastKnownPositionAsync`/`getCurrentPositionAsync`), gửi ngay khi STOMP kết nối và tự dọn `fakeScope` khi kết thúc đơn; `useBroadcastPreOrderLocation.ts`: duy trì phát GPS cho đơn chiến dịch `FAILED` cần hoàn về Hub; `useShipperLocation.ts`: dừng polling/WS khi `CANCELLED` hoặc `RETURNED_TO_SHOP`.
   - `useShipperReturns.ts` & `useCampaignQueries.ts`: Dùng `onSettled` và invalidate `walletKeys.all` cho các thao tác nhận đơn hoàn / chuyến xe / đơn chiến dịch để tránh stale cache khi gặp lỗi cạnh tranh.

### D. Mobile (`APRP-Mobile`) — Giao diện & Trải nghiệm người dùng (UI/UX)

1. **Thành phần dùng chung & Chống lỗi Modal iOS/Android**:
   - `BottomSheet.tsx`: Hỗ trợ `KeyboardAvoidingView` `behavior="height"` trên Android; thêm slot `error` hiển thị lỗi ngay bên trong Modal (không bị root `<Toast>` che khuất).
   - `Button.tsx`: Thêm variant `danger-outline` cho các nút hành động tiêu cực (`Thất bại`, `Không lấy được`).
   - `ChatbotFab.tsx`: Ẩn FAB chatbot ở các màn thao tác tài xế (`order/`, `return/`, `wallet`, `wallet-tx/`, `earnings`, `notifications`, `settings`, `support`).
   - `clipboard.ts`: Tiện ích copy nhanh dùng `expo-clipboard`.
2. **Ví Shipper, Rút tiền & Thu nhập**:
   - `WithdrawSheet.tsx`: Bỏ Modal chọn ngân hàng lồng Modal; chuyển thành 3 bước nội bộ (`form` → `bank` có tìm kiếm → `confirm` tóm tắt trước khi gửi); tích hợp **Tài khoản ngân hàng đã lưu** (tự điền mặc định + tùy chọn lưu tài khoản mới); chuẩn hóa tên chủ TK in hoa không dấu.
   - `TopupSheet.tsx` & `useTopupFlow.ts`: Lưới nhanh 2x2 dễ bấm, hiện banner số tiền thiếu ký quỹ COD, hiển thị lỗi PayOS ngay trong sheet.
   - `WithdrawHistoryList.tsx` & `MobileWalletTransactionList.tsx` & `wallet.tsx`: Hiện ảnh chứng từ giải ngân kế toán; liên kết bấm vào xem chi tiết đối soát (`/shipper/wallet-tx/[id]`); thêm nút `Xem thêm giao dịch` phân trang; hiện công thức số dư rõ ràng (`Tổng ví − Ký quỹ COD = Khả dụng`); hỗ trợ kiểm tra lại giao dịch nạp PayOS đang `PENDING`; thay thế các class Tailwind v4 không hợp lệ (`shadow-xs`/`shadow-2xs`) và nâng cỡ chữ nhỏ lên `>= 12px`.
   - `earnings.tsx` & `account.tsx` & `support.tsx`: Bổ sung dòng `Đang ký quỹ COD` ở `earnings.tsx`; gắn badge số dư ví & trạng thái KYC trên menu `account.tsx`; cập nhật FAQ #2 (ghi nhận số cuộc gọi) và FAQ #3 (hoàn ký quỹ COD khi hoàn hàng về Vườn/Hub) ở `support.tsx`.
3. **Trang chủ, Đang giao, Chi tiết đơn, Theo dõi & Hồ sơ KYC**:
   - `index.tsx` & `ShipperOrderCard.tsx`: Thêm `<StatusBar style="light" />`, dùng `useFocusEffect` cho `BackHandler`, sửa `tintColor={colors.leaf700}`, tách `TopupSheet` khỏi `BottomSheet` tránh lồng Modal, thêm `ConfirmDialog` trước khi nhận đơn hoàn trả, bổ sung dải highlight `Thu hộ COD từ khách`.
   - `delivering.tsx`, `ShipperDeliveryActions.tsx`, `DeliveryResultSheet.tsx`, `ShipperReturnActions.tsx`, `ReturnActionSheet.tsx`: Khóa chống bấm đúp (`submittingRef` + `preparing`) khi làm mới GPS; giữ nguyên sheet + hiện lỗi ngay trong Modal khi API thất bại (trừ lỗi geofence `7011`/`7012`); bỏ `<Modal>` phóng to ảnh lồng trong sheet (đổi sang phóng to inline); đổi nhãn `"Mã trùng"` → `"Xác nhận đã lấy hàng"`; dùng `danger-outline` cho nút thất bại.
   - `order/[id].tsx` & `return/[id].tsx`: Thêm copy mã đơn/địa chỉ, nút chỉ đường Google Maps, nút liên hệ lớn `h-10`, đưa `PickupCodeTag` lên phần thân (không làm phình footer), hiện cả `pickupProofUrls`, bổ sung `ConfirmDialog` khi nhận đơn hoàn ở `return/[id].tsx`.
   - `trackingRules.ts` & `ShipperTrackingView.tsx`: Sửa ngữ cảnh `"quán"` → `"nhà vườn"`, bổ sung văn bản lộ trình riêng cho `mode="RETURN"`, thêm thu gọn/mở rộng panel đáy và nút nhanh `Gọi khách` / `Mở Google Maps`.
   - `profile-edit.tsx`, `verification.tsx`, `register/shipper.tsx`: Tự động reset `licenseClass` khi đổi loại xe không tương thích; tích hợp cảnh báo xác nhận chuyển về `PENDING` khi Shipper `ACTIVE` đổi thông tin xe hoặc gửi lại giấy tờ (và hướng dẫn sang Xác minh nếu thiếu 2 ảnh giấy tờ), đồng thời đăng xuất sạch sang `/pending-approval`; thêm `RefreshControl` và `edges={['top', 'bottom']}`.
   - Chiến dịch & Thông báo (`ShipperPreOrderCard.tsx`, `HubTripCard.tsx`, `HubRunPicker.tsx`, `CrateSheet.tsx`, `IssuePhotoSheet.tsx`, `NotificationsView.tsx`): Màu hổ phách cho tiền thu COD đơn chiến dịch; đưa form Fail vào `BottomSheet`; xác nhận trước khi nhận chuyến HubTrip hoặc nhận lô đơn HubRunPicker + thanh tóm tắt nhanh + xử lý mã lỗi `16013` mở `TopupSheet`; `<StatusBar style="light" />` trên `CrateSheet`; thêm `ScrollView` & Android `KeyboardAvoidingView` cho `IssuePhotoSheet`; kéo làm mới khi danh sách thông báo rỗng và sửa chính tả `"CapNong"`.

---

## Phần 2: Các hạng mục giữ nguyên theo định hướng Demo / Tạm hoãn chờ chốt

### A. Giữ nguyên phục vụ Demo & Vận hành hiện tại (không gỡ)
1. **Demo Fake GPS (`DemoGpsControl`, `CampaignDemoGpsControl`)**: Giữ nguyên trên Mobile để team demo/test geofence 500m thuận tiện.
2. **Ký quỹ chuyến xe HubTrip (`requiredDeposit = 0`)**: Giữ nguyên không bật thu ký quỹ trước khi xuất phát; chỉ sửa phần kế toán phạt hư hỏng không cộng tiền ảo vào ví sàn.
3. **Đơn hoàn trả 1 bước (`shipperDeliver -> COMPLETED`)**: Giữ nguyên luồng 1 bước hiện tại.

### B. 2 Điểm nghiệp vụ TẠM HOÃN (chờ hỏi lại bạn cùng team trước khi sửa)
1. **Quyết toán sớm khi Buyer bấm "Đã nhận hàng" vs cho Hoàn hàng 24h (`F-12`)**:
   - *Hiện trạng BE*: `WalletServiceImpl` giải ngân ngay cho Shop khi Buyer bấm "Đã nhận hàng" (`completedAt != null`), trong khi `ReturnRequestServiceImpl` vẫn cho đơn `COMPLETED` tạo yêu cầu hoàn hàng trong vòng 24h. Rủi ro: Shop rút hết tiền về ngân hàng trước rồi mới bị trừ tiền hoàn làm ví Shop âm nợ xấu.
   - *Cần chốt lại với team*: Hoặc khóa không cho tạo `ReturnRequest` nếu Buyer đã chủ động bấm "Đã nhận hàng", hoặc giữ tiền trong `frozenBalance` của Shop đủ 24h kể cả khi đã bấm nhận.
2. **Cước `PreOrder` giao thất bại (`F-07`)**:
   - *Hiện trạng BE*: Trong `CampaignServiceImpl.failPreOrder`: nhánh `damagedReturn = false` đang nhả `codReserved` ngay không ép hoàn hàng về Hub; ngoài ra `failedTripRate = 0.5` đã khai báo sẵn ở dòng 106 nhưng chưa áp dụng (đang trả 100% cước khi thất bại, và 200% nếu `damagedReturn = true`).
   - *Cần chốt lại với team*: Có bắt buộc mọi ca thất bại (kể cả `damagedReturn = false`) phải hoàn hàng về Hub trước khi nhả ký quỹ hay không, và giữ 100% hay áp dụng 50% (`failedTripRate = 0.5`) / điều chỉnh mức 200% của ca hỏng hàng.

---

## Phần 3: Kết quả kiểm thử tự động sau chỉnh sửa cuối cùng

- **APRP-BE (`mvn.cmd test -o`) — 7 suite Shipper/Ví/Geofence/Tracking**: **60/60 tests PASS** (`BUILD SUCCESS`):
  * `AdminHubScopeInterceptorChatbotTest`: 1/1
  * `HubTripServiceRulesTest`: 10/10 (đã cập nhật rule đa chặng chờ Admin Hub 1 xác nhận rồi mới thông báo tài xế + Hub 2)
  * `HubTripTrackingScopeTest`: 6/6
  * `PreOrderGeofenceRulesTest`: 14/14
  * `ShipperFlowRulesTest`: 13/13 (đã cập nhật fixture `UserStatus.ACTIVE`, mock `ShipperTaskGuard` và thêm test chặn tài khoản chưa `ACTIVE`)
  * `WalletCodReserveTest`: 8/8 (đã thêm test đơn COD thanh toán ví toàn phần `cash = 0` chuyển `SETTLED`)
  * `ShipperTaskGuardTest`: 8/8
- **APRP-Mobile TypeScript (`npx tsc --noEmit`)**: **EXIT CODE 0** (0 lỗi type).
- **APRP-Mobile Jest — 7 suite Shipper/Tracking/Wallet/Campaign**: **47/47 tests PASS**:
  * `shipperOrders.test.ts` (đã thêm các case `codAmount = 0` thanh toán ví toàn phần & `amountDue`), `trackingRules.test.ts` (đã thêm case `mode="RETURN"` & thuật ngữ `"nhà vườn"`), `deliveryProof.test.ts`, `routeResample.test.ts`, `topup.test.ts`, `hubRun.test.ts`, `preOrderStatus.test.ts`.
  *(Lưu ý: Khi chạy toàn bộ 40 suite Jest của dự án có 3 suite cũ từ phần Shop/Order/Earnings không thuộc lần sửa này bị lệch kỳ vọng cũ: `shipperEarnings.test.ts`, `shopVoucher.test.ts`, `orderStatus.test.ts` — 37/40 suite còn lại đều pass.)*

---

## Phần 4: Bộ Test Case trọng tâm để bạn kiểm chứng thủ công

> Mật khẩu mặc định của các tài khoản seed trong `d:\SEP\APRP-BE\db\seed_hcm_two_flows.sql` là `Admin@123`.

### TC-01: Đơn COD kết hợp trả Ví (không bị thu nhầm hoặc kẹt hoàn)
- **Tài khoản**: `buyer1@gmail.com` (có 50.000.000đ ví), `shop1@gmail.com`, `giaohang2@gmail.com` (đang rảnh).
- **Các bước**:
  1. Buyer1 đặt 1 đơn chọn thanh toán `COD` kèm dùng Ví thanh toán 100% giá trị đơn (`codAmount = 0`).
  2. Shop1 xác nhận → Đóng gói `READY`.
  3. Shipper `giaohang2` bật Đang nhận đơn, mở thẻ đơn và chi tiết đơn kiểm tra: phải hiển thị **Khách đã trả trước / Thu hộ 0đ** (không hiển thị thu nhầm `totalAmount`).
  4. Kiểm thử 2 nhánh:
     * *Nhánh A*: Giao thành công → Ví Shipper kiểm tra cột `codSettled`, không bị kẹt trạng thái nợ `CONFIRMED`.
     * *Nhánh B*: Lấy hàng xong báo giao thất bại → Trả hàng về Shop1 → Shop1 xác nhận nhận lại hàng hoàn → Kiểm tra ví Buyer1 được hoàn lại đủ phần tiền ví + kiểm tra mục Refunds Due của Admin không còn hiện lặp đơn này.

### TC-02: Khóa chéo nhiệm vụ khi Shipper giữ đơn hoàn trả đang tranh chấp (`DISPUTED`)
- **Tài khoản**: `giaohang2@gmail.com`, `shop1@gmail.com`, `admin@gmail.com`.
- **Các bước**:
  1. Cho Shipper `giaohang2` nhận 1 đơn hoàn trả (`ReturnRequest`), bấm **Đã lấy hàng** (`RETURN_PICKED_UP`), sau đó bấm **Thất bại** ở chặng trả về Shop (đơn hoàn chuyển sang `DISPUTED`).
  2. Quay ra Trang chủ Mobile bật nhận đơn và thử bấm nhận 1 đơn mới `READY` (hoặc đơn hoàn trả khác / chuyến Hub).
  3. **Kỳ vọng**: BE chặn và Mobile báo lỗi mã `7014` (`SHIPPER_HAS_PENDING_RETURN_DISPUTE`) — không cho nhận thêm đơn khi đang giữ hàng hoàn tranh chấp.

### TC-03: Shipper `ACTIVE` đổi thông tin phương tiện / giấy tờ KYC (`O-03`)
- **Tài khoản**: `giaohang2@gmail.com`, `admin@gmail.com`.
- **Các bước**:
  1. Vào **Tài khoản → Thông tin cá nhân**, thử sửa **Họ tên** hoặc **Địa chỉ** (giữ nguyên xe) → Bấm Lưu. **Kỳ vọng**: Lưu thành công ngay, vẫn ở trạng thái `ACTIVE`.
  2. Vào lại **Thông tin cá nhân**, thử đổi **Loại xe** (lưu ý `Hạng GPLX` tự động reset nếu không hợp lệ với xe mới) hoặc **Biển số xe** → Bấm Lưu.
  3. **Kỳ vọng**:
     * Nếu chưa đủ cả 2 ảnh GPLX + Cà vẹt xe: hiện dialog nhắc chuyển sang **Xác minh tài xế** (hoặc lỗi `18092`).
     * Nếu đã đủ 2 ảnh và xác nhận gửi duyệt lại: BE chuyển tài khoản sang `PENDING`, Mobile tự đăng xuất sang màn chờ duyệt và Admin nhận được thông báo duyệt lại; trong lúc `PENDING`, token cũ không gọi được API đơn hàng.

### TC-04: Ví Shipper — Rút tiền dùng tài khoản đã lưu, không lồng Modal & Chống lỗi số dư
- **Tài khoản**: `giaohang2@gmail.com` (đã có số dư khả dụng `>= 50.000đ`).
- **Các bước**:
  1. Vào **Tài khoản → Ví tài xế**, kiểm tra dòng giải thích dưới số dư hiển thị rõ: `Tổng ví − Ký quỹ COD = Khả dụng`.
  2. Bấm **Rút tiền** → Chọn ngân hàng bằng bước nội bộ có ô tìm kiếm (kiểm tra trên iOS/Android không bị kẹt/đứng Modal), nhập thông tin, bật **Lưu tài khoản ngân hàng này cho lần rút sau**, bấm **Tiếp tục** sang bước xác nhận rồi bấm **Xác nhận rút**.
  3. Mở lại **Rút tiền** lần 2: tài khoản vừa lưu tự hiện ở hàng chip phía trên để chọn nhanh 1 chạm.
  4. Kiểm tra tab **Lịch sử rút tiền** (khi Admin đã duyệt kèm ảnh chuyển khoản thì thấy thumbnail `Ảnh chứng từ chuyển khoản`) và bấm vào 1 bút toán ở tab **Biến động số dư** chọn **Xem chi tiết giao dịch & đối soát** để mở trang `/shipper/wallet-tx/[id]`.

### TC-05: Chống bấm đúp & giữ nguyên form báo cáo khi giao/lấy hàng lỗi
- **Tài khoản**: `giaohang1@gmail.com` (đang có đơn `SHIPPING` sẵn trong seed).
- **Các bước**:
  1. Ở tab **Đang giao**, bấm **Đã lấy hàng**, chụp 1 ảnh, bấm liên tiếp 2 lần nút **Xác nhận đã lấy hàng** thật nhanh.
  2. Nếu cố tình test ở ngoài bán kính 500m (chưa bật Fake GPS): BE báo `7011`, Mobile đóng sheet chụp ảnh và hiện hộp thoại gợi ý mở bản đồ. Nếu thử một lỗi khác (ví dụ lỗi mạng / server): sheet chụp ảnh **vẫn mở** kèm banner lỗi đỏ ngay bên trong Modal, không làm mất ảnh vừa chụp.

### TC-06: Cài đặt chuông/rung, Logout sạch & Bảo vệ Chatbot FAB
- **Tài khoản**: `giaohang2@gmail.com`.
- **Các bước**:
  1. Vào **Tài khoản → Cài đặt ứng dụng**, tắt **Rung khi có đơn mới** và **Âm thanh thông báo**. Khi có offer đơn mới qua STOMP/Push, điện thoại không rung/kêu nhưng vẫn hiện thông báo theo cấu hình.
  2. Mở màn **Chi tiết đơn hàng**, **Ví**, **Cài đặt**, **Hỗ trợ**: nút nổi Chatbot phải được ẩn, không che nút hành động dưới chân màn hình.
  3. Bấm **Đăng xuất** ở tab Tài khoản: app gọi offline + hủy push token + ngắt socket trước khi xóa JWT; tài khoản chuyển sang ngoại tuyến trên hệ thống.
