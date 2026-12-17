package com.sang.be_capnong.config;

import com.sang.be_capnong.entity.BotKnowledge;
import com.sang.be_capnong.repository.BotKnowledgeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Tự động đồng bộ (upsert idempotent theo `type`) 13 nhóm tri thức chuẩn của hệ thống CapNong
 * vào bảng `bot_knowledge` có gắn `targetRoles` & `category`, đảm bảo chatbot nắm được
 * đầy đủ tính năng mới nhất (đặc biệt là Chiến dịch giải cứu, HubTrip, Affiliate, Wallet, Meal Plan).
 */
@Component
@Order(50)
@RequiredArgsConstructor
@Slf4j
public class BotKnowledgeSeeder implements ApplicationRunner {

    private final BotKnowledgeRepository botKnowledgeRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        try {
            seedAll();
        } catch (Exception e) {
            log.warn("[BotKnowledgeSeeder] Could not seed system knowledge: {}", e.getMessage());
        }
    }

    public void seedAll() {
        List<SeedEntry> entries = buildSystemEntries();
        LocalDateTime now = LocalDateTime.now();
        int upserted = 0;

        for (SeedEntry e : entries) {
            BotKnowledge existing = botKnowledgeRepository.findFirstByTypeIgnoreCase(e.type()).orElse(null);
            if (existing == null) {
                botKnowledgeRepository.save(BotKnowledge.builder()
                        .type(e.type())
                        .title(e.title())
                        .content(e.content())
                        .keywords(e.keywords())
                        .targetRoles(e.targetRoles())
                        .category(e.category())
                        .priority(e.priority())
                        .active(true)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
                upserted++;
            } else {
                boolean changed = !e.title().equals(existing.getTitle())
                        || !e.content().equals(existing.getContent())
                        || !e.keywords().equals(existing.getKeywords())
                        || !e.targetRoles().equals(existing.getTargetRoles())
                        || !e.category().equals(existing.getCategory())
                        || !Integer.valueOf(e.priority()).equals(existing.getPriority())
                        || !Boolean.TRUE.equals(existing.getActive());
                if (changed) {
                    existing.setTitle(e.title());
                    existing.setContent(e.content());
                    existing.setKeywords(e.keywords());
                    existing.setTargetRoles(e.targetRoles());
                    existing.setCategory(e.category());
                    existing.setPriority(e.priority());
                    existing.setActive(true);
                    existing.setUpdatedAt(now);
                    botKnowledgeRepository.save(existing);
                    upserted++;
                }
            }
        }
        if (upserted > 0) {
            log.info("[BotKnowledgeSeeder] Synced {} system knowledge entries", upserted);
        }
    }

    static List<SeedEntry> buildSystemEntries() {
        return List.of(
                new SeedEntry(
                        "SYS_CAMPAIGN_OVERVIEW",
                        "CAMPAIGN_OVERVIEW",
                        "ALL",
                        1,
                        "Tổng quan Chiến dịch giải cứu nông sản CapNong",
                        "Chiến dịch giải cứu là chương trình gom nông sản quy mô lớn theo vùng mùa vụ do CapNong điều phối cùng nhiều nhà vườn.\n"
                                + "- Vòng đời: DRAFT (kêu gọi nhà vườn góp hàng) -> ACTIVE (mở nhận đặt trước cho người mua) -> THRESHOLD_MET (đạt ngưỡng tối thiểu lúc chốt) -> FULFILLING (tập kết, cân đo, đóng thùng QR, vận chuyển qua Hub) -> COMPLETED.\n"
                                + "- Tự động hủy hoàn tiền: Nếu tới hạn farmCutoffAt nhà vườn góp chưa đủ ngưỡng hoặc tới cutoffAt người mua đặt chưa đạt minThresholdKg, chiến dịch tự hủy (CANCELLED) và hoàn tiền cọc về ví.",
                        "chien dich, giai cuu, vong doi, threshold, cutoff, huy chien dich, tap ket"
                ),
                new SeedEntry(
                        "SYS_CAMPAIGN_BUYER",
                        "CAMPAIGN_BUYER",
                        "GUEST,BUYER",
                        1,
                        "Quy định đặt trước, thùng hàng, phí ship & khiếu nại chiến dịch",
                        "Dành cho Khách mua đặt trước Chiến dịch giải cứu:\n"
                                + "- Thùng chuẩn: Chỉ chọn theo các cỡ thùng 5kg, 10kg, 20kg hoặc 50kg (hệ thống tự tách thành ít thùng nhất).\n"
                                + "- Đặt cọc & Escrow: Đơn PENDING cần thanh toán cọc trong 15 phút (qua PayOS hoặc Ví CapNong). Tiền cọc giữ an toàn trong Escrow.\n"
                                + "- Phí vận chuyển chiến dịch: Tự đến điểm tập kết lấy (PICKUP) = 0đ. Giao tận nơi (DELIVERY): >= 50kg miễn phí (0đ), từ 30 đến < 50kg phí 25.000đ, dưới 30kg phí 35.000đ. Đơn đường dài > 300km có thêm phụ phí 2đ/kg/km cho phần vượt 300km: (km - 300) x tổng kg x 2đ.\n"
                                + "- Hụt sản lượng (Shortfall): Nếu cân thực tế thiếu so với tổng đặt, hệ thống ưu tiên giữ hàng theo thứ tự cọc trước (FIFO), phần thiếu được hoàn cọc tự động vào Ví.\n"
                                + "- Truy xuất QR & Báo hàng hư (DamageClaim): Quét mã QR trên thùng tại /truy-xuat/:token để xem lô vườn & ngày thu hoạch. Nếu hàng hư, tự cân và chụp ảnh/video gửi Khiếu nại hư hỏng — được bồi thường trực tiếp vào Ví (không cần trả hàng về).",
                        "dat truoc, pre-order, thung 5kg, 10kg, 20kg, 50kg, dat coc, escrow, phi ship chien dich, shortfall, qr, truy xuat, damage claim, hu hong"
                ),
                new SeedEntry(
                        "SYS_CAMPAIGN_SHOP",
                        "CAMPAIGN_SHOP",
                        "SHOP",
                        1,
                        "Nghiệp vụ Chiến dịch giải cứu dành cho Nhà vườn (Shop)",
                        "Nhà vườn tham gia Chiến dịch giải cứu qua 2 cách:\n"
                                + "1) Đăng ký lô vào đợt đang kêu gọi (hoặc lời mời bổ sung top-up / lời mời trực tiếp từ Admin): Khai sản lượng dư (kg), ngày thu hoạch, mức độ tươi (2-3 ngày, 3-4 ngày, 5-6 ngày), cam kết giá. Khi Admin duyệt và ký Bên A (AWAITING_SIGNATURE), nhà vườn ký hợp đồng điện tử Bên B để chính thức tham gia và có thể tải bản PDF hợp đồng.\n"
                                + "2) Đề xuất chiến dịch mới (Proposal): Tự tạo đề xuất hoặc mời các nhà vườn lân cận trong bán kính 5-50km cùng tham gia (lời mời có hạn 72 giờ). Admin có thể duyệt và gộp nhiều đề xuất gần nhau thành 1 chiến dịch.\n"
                                + "- Cân đo & Chiết khấu: Hàng giao tại điểm tập kết được cân kiểm thực tế. Phí sàn chiến dịch là 30% (nhà vườn nhận 70% sản lượng đạt chuẩn sau khi chiến dịch hoàn tất).",
                        "nha vuon chien dich, dang ky lo, hop dong dien tu, ky ben b, de xuat chien dich, top-up, do tuoi, phi 30%, 70%, can do"
                ),
                new SeedEntry(
                        "SYS_CAMPAIGN_SHIPPER",
                        "CAMPAIGN_SHIPPER",
                        "SHIPPER",
                        1,
                        "Nghiệp vụ Chiến dịch dành cho Tài xế (HubTrip & Giao chặng cuối)",
                        "Trong Chiến dịch giải cứu có 2 loại vận chuyển:\n"
                                + "1) Chuyến xe tuyến tập kết -> Hub (HubTrip): Chỉ dành cho xe có tải trọng >= 300kg (VAN, TRUCK_1T, TRUCK_2T, TRUCK_5T). Biểu phí 3 hạng xe: Nhỏ <=1T (250k mở 4km + 13k/11k mỗi km), Trung <=2.5T (350k + 15k/13k), Lớn <=5T (500k + 20k/17k). Cần ký quỹ cọc khi xuất phát, check-in GPS 500m tại điểm tập kết và từng Hub, có thể báo thiếu hàng nếu chưa đủ thùng.\n"
                                + "2) Giao chặng cuối từ Hub -> Người mua: Mọi tài xế có thể nhận gom nhiều đơn PreOrder tại cùng 1 Hub (accept-batch trước khi xuất phát), kiểm tra thùng, thu hộ phần tiền còn lại (COD), chụp ảnh giao hàng (POD) trong 500m. Nếu giao thất bại do hàng hỏng/vỡ phải hoàn thùng về lại Hub để mở khóa nhận đơn mới.",
                        "hubtrip, chuyen xe hub, xe tai, bieu phi xe tai, 300kg, pre-order shipper, gom don hub, pod, hoan thung ve hub"
                ),
                new SeedEntry(
                        "SYS_CAMPAIGN_ADMIN_OPS",
                        "CAMPAIGN_ADMIN_OPS",
                        "SYSTEM_ADMIN,CAMPAIGN_ADMIN",
                        1,
                        "Điều phối Chiến dịch giải cứu (WF-01) & Ranh giới quyền",
                        "Quy trình điều hành chiến dịch:\n"
                                + "- Tạo chiến dịch / Duyệt đề xuất -> Đăng lời kêu gọi -> Duyệt lô & Ký Bên A -> Mở bán -> Phân bổ sản lượng & Cân đo đầu vào -> Nếu thiếu hàng đạt chuẩn: mở gọi bổ sung (top-up-call) hoặc xử lý hụt sản lượng FIFO (resolve-shortfall) -> Đóng gói, in nhãn QR -> Lên kế hoạch & gọi xe HubTrip -> Giám sát giao chặng cuối -> Hoàn tất.\n"
                                + "- Giới hạn của Campaign Admin: Chỉ vận hành trên đúng chiến dịch được phân công. Các thao tác tạo/hủy chiến dịch, duyệt khiếu nại hư hỏng (DamageClaim), sửa Banner trang chủ, duyệt đề xuất, quản lý Hub/Tài chính/User thuộc quyền System Admin.",
                        "wf-01, dieu phoi chien dich, shortfall, top-up, package labels, hubtrip, campaign admin, system admin"
                ),
                new SeedEntry(
                        "SYS_HUB_OPS",
                        "HUB_OPS",
                        "SYSTEM_ADMIN,HUB_ADMIN",
                        1,
                        "Vận hành Điểm trung chuyển (Hub Admin)",
                        "Nghiệp vụ tại Điểm trung chuyển (Hub):\n"
                                + "- Theo dõi các chuyến xe HubTrip đang tới Hub và xác nhận nhận hàng, quét mã QR từng thùng.\n"
                                + "- Xử lý sự cố thùng hàng tại Hub: báo sự cố (issue), xác nhận sự cố (confirm-issue) hoặc gỡ sự cố (clear-issue).\n"
                                + "- Bàn giao hàng cho shipper giao chặng cuối; xác nhận hoặc từ chối hàng giao thất bại do shipper hoàn về Hub.\n"
                                + "- Xem và duyệt/từ chối khiếu nại hư hỏng (DamageClaim) của các đơn thuộc Hub mình phụ trách.",
                        "hub, diem trung chuyen, quet qr, su co thung, confirm return, damage claim hub, incoming trips"
                ),
                new SeedEntry(
                        "SYS_ORDER_SHIPPING",
                        "ORDER_SHIPPING",
                        "GUEST,BUYER,SHOP,SHIPPER",
                        2,
                        "Đơn hàng thường, Thanh toán PayOS & Biểu phí vận chuyển",
                        "Vòng đời đơn hàng thường (15 trạng thái): AWAITING_PAYMENT (PayOS hết hạn sau 30 phút) -> PENDING / PAID -> CONFIRMED -> READY -> SHIPPING / PICKED_UP -> DELIVERED (tự động hoàn tất COMPLETED sau 24 giờ nếu không khiếu nại) -> COMPLETED. Các trạng thái ngoại lệ: CANCELLED, FAILED, RETURNING_TO_SHOP, RETURNED_TO_SHOP, REFUND_REQUESTED, REFUNDED.\n"
                                + "- Biểu phí ship đơn thường: dưới 5km = 18.000đ; 5-10km = 25.000đ; trên 10km cộng thêm 4.500đ/km. Phụ phí cân nặng: <=10kg miễn phí, 10-20kg +5k, 20-35kg +10k, 35-60kg +15k, >60kg: 20k + 3k mỗi 10kg thêm.",
                        "don hang, trang thai don, payos, 30 phut, tu dong hoan thanh 24h, phi ship, cuoc giao hang, can nang"
                ),
                new SeedEntry(
                        "SYS_RETURN_REFUND",
                        "RETURN_REFUND",
                        "GUEST,BUYER,SHOP,SHIPPER,SYSTEM_ADMIN",
                        2,
                        "Chính sách Đổi trả 24h, Tranh chấp & Cờ rủi ro Shop",
                        "Quy định đổi trả & hoàn tiền đơn thường:\n"
                                + "- Thời hạn: Trong vòng 24 giờ kể từ lúc giao thành công (DELIVERED), gửi theo từng món kèm lý do và ảnh/video bằng chứng.\n"
                                + "- Luồng xử lý: Shop phản hồi chấp thuận (hoàn tiền luôn hoặc yêu cầu shipper đến thu hồi hàng hoàn về shop) hoặc từ chối -> chuyển sang DISPUTED để Admin sàn phân xử. Nếu Admin duyệt (ADMIN_APPROVED) mà quá 24h Shop chưa chọn phương án hoàn trả, hệ thống tự động hoàn tiền luôn cho khách vào Ví CapNong.\n"
                                + "- Cờ rủi ro (ShopRiskFlag): Các khiếu nại hàng hỏng được Admin xác nhận tạo cờ rủi ro cho Shop để theo dõi chất lượng.",
                        "doi tra 24h, hoan tien, dap ung, khieu nai, tranh chap, disputed, risk flag, co rui ro"
                ),
                new SeedEntry(
                        "SYS_WALLET_FINANCE",
                        "WALLET_FINANCE",
                        "BUYER,SHOP,SHIPPER,SYSTEM_ADMIN",
                        2,
                        "Ví CapNong, Chiết khấu sàn, Ký quỹ COD & Rút tiền",
                        "Hệ thống có 5 loại ví: BUYER, SHOP, SHIPPER, PLATFORM và REFERRAL (hoa hồng tiếp thị liên kết).\n"
                                + "- Phí sàn: Đơn thường Shop chịu 10%, Chiến dịch Shop chịu 30%, Shipper chịu 3%.\n"
                                + "- Nạp & Rút: Nạp tiền qua PayOS từ 10.000đ đến 20.000.000đ. Rút tiền về tài khoản ngân hàng liên kết (hỗ trợ đa tài khoản ngân hàng) tối thiểu 50.000đ/lần.\n"
                                + "- Tiền tạm giữ (frozenBalance): Doanh thu Shop/Shipper tạm giữ cho tới khi đơn COMPLETED và qua 24h đổi trả.\n"
                                + "- Ký quỹ COD Shipper (codReserved): Hạn mức khả dụng = totalBalance - codReserved. Số dư Shipper có thể âm nếu đang giữ tiền mặt COD chưa nộp về sàn.",
                        "vi capnong, so du, frozenBalance, codReserved, am vi, nap tien, rut tien, 50k, chiet khau 10%, 3%, tai khoan ngan hang"
                ),
                new SeedEntry(
                        "SYS_SHIPPER_OPS",
                        "SHIPPER_OPS",
                        "SHIPPER,SYSTEM_ADMIN",
                        2,
                        "Vận hành Tài xế, Điều phối sóng & ShipperTaskGuard",
                        "Quy tắc hoạt động dành cho Tài xế (Shipper):\n"
                                + "- Cổng tài xế chỉ dùng trên Ứng dụng Mobile CapNong (trình duyệt Web không hỗ trợ).\n"
                                + "- Trực tuyến & Điều phối: Gạt Online để nhận đơn (cần giữ app hoạt động, heartbeat 300s tự Offline). Đơn READY phát theo 3 sóng bán kính: 3km -> 6km -> 10km mỗi 60 giây.\n"
                                + "- ShipperTaskGuard: Mỗi thời điểm chỉ làm 1 loại nhiệm vụ (1 đơn thường, HOẶC 1 đơn hoàn trả, HOẶC 1 lô đơn chiến dịch cùng Hub trước khi xuất phát, HOẶC 1 chuyến HubTrip). Nếu có đơn chiến dịch giao thất bại do hàng hỏng chưa hoàn về Hub, hệ thống sẽ khóa nhận đơn mới cho tới khi trả hàng về Hub.\n"
                                + "- Geofence 500m & 6 lý do thất bại: Phải đứng trong bán kính 500m mới bấm giao thành công (kèm ảnh POD). 6 lý do thất bại hợp lệ: Không liên lạc được, Sai địa chỉ, Khách từ chối, Shop đóng cửa, Shop chưa sẵn sàng, Khác.",
                        "shipper, tai xe, taskguard, bi khoa nhan don, online, song 3km, 6km, 10km, geofence 500m, giao that bai, app mobile"
                ),
                new SeedEntry(
                        "SYS_BUYER_FEATURES",
                        "BUYER_FEATURES",
                        "GUEST,BUYER",
                        2,
                        "Tính năng thông minh cho Khách hàng: Meal Plan, Tìm ảnh, Affiliate & Hộp bí ẩn",
                        "Các tính năng nổi bật dành cho Khách mua trên CapNong:\n"
                                + "- AI Meal Planner & Hồ sơ sức khỏe: Khai báo chế độ ăn (Ăn chay, Thuần chay, Bình thường), dị ứng & bệnh lý (hoặc trích xuất bằng AI) để tạo thực đơn 1-7 ngày, kèm Trợ lý đồng hành đổi món và thêm nguyên liệu vào giỏ.\n"
                                + "- Tìm kiếm bằng hình ảnh: Chụp/tải ảnh rau củ (giới hạn 10 lần/phút) để AI nhận diện và tìm sản phẩm tương tự.\n"
                                + "- Tiếp thị liên kết (Affiliate): Tạo link giới thiệu cho sản phẩm, combo, túi mù hoặc shop; hưởng hoa hồng mặc định 2% (lưu ghi nhận 7 ngày), nhận vào ví REFERRAL khi đơn hoàn tất.\n"
                                + "- Túi mù & Combo: Tiết kiệm chi phí; nếu bạn có hồ sơ dị ứng, hãy kiểm tra kỹ trước khi đặt Túi mù vì thành phần ngẫu nhiên.",
                        "meal plan, ke hoach an uong, ho so suc khoe, di ung, tim kiem hinh anh, affiliate, tiep thi lien ket, hoa hong 2%, tui mu, combo"
                ),
                new SeedEntry(
                        "SYS_SHOP_FEATURES",
                        "SHOP_FEATURES",
                        "SHOP",
                        2,
                        "Công cụ bán hàng, Kiểm duyệt ảnh & Quản lý Shop",
                        "Hướng dẫn dành cho Nhà vườn (Shop):\n"
                                + "- Duyệt KYC & Trạng thái bán: Tài khoản Shop mới cần Admin duyệt KYC (PENDING -> ACTIVE). Có thể bật/tắt trạng thái nhận đơn của gian hàng.\n"
                                + "- Sản phẩm, Combo & Túi mù: Đăng nông sản (ảnh được kiểm duyệt tự động qua Google Vision, sản phẩm mới chờ Admin duyệt), ghép Combo bữa ăn, tạo Túi mù xả hàng nhanh.\n"
                                + "- AI Viết mô tả sản phẩm: Dùng nút Gợi ý mô tả bằng AI khi thêm/sửa sản phẩm (giới hạn 10 lần/phút).\n"
                                + "- Marketing & CSKH: Tạo Voucher riêng của Shop, viết bài Chuyện nhà vườn (Blog), phản hồi đánh giá và chat P2P trực tiếp với khách.",
                        "shop kyc, mo ta ai, kiem duyet anh, tui mu shop, ghep combo, voucher shop, blog nha vuon, danh gia"
                ),
                new SeedEntry(
                        "SYS_ADMIN_GOVERNANCE",
                        "ADMIN_GOVERNANCE",
                        "SYSTEM_ADMIN",
                        2,
                        "Quản trị hệ thống, Phân quyền Sub-Admin & Tài chính sàn",
                        "Nghiệp vụ dành cho Quản trị viên tổng (System Admin):\n"
                                + "- Phân quyền 3 cấp: System Admin (toàn quyền), Hub Admin (gắn managedHubId, chỉ điều phối hàng/sự cố/damage claim tại đúng Hub), Campaign Admin (gắn managedCampaignId, điều phối vận hành đúng chiến dịch được giao).\n"
                                + "- Kiểm duyệt: Duyệt hồ sơ KYC Shop/Shipper, duyệt sản phẩm mới & ảnh kiểm duyệt, xem xét cờ rủi ro ShopRiskFlag, mở khóa hoặc khóa tài khoản (khóa tạm tự mở sau 7 ngày tùy chính sách).\n"
                                + "- Tài chính & Truyền thông: Duyệt yêu cầu rút tiền (upload chứng từ), đối soát tiền mặt COD từ Shipper, quản lý ví PLATFORM, phát hành Voucher sàn và gửi thông báo broadcast theo nhóm người dùng.",
                        "system admin, phan quyen, hub admin, campaign admin, duyet kyc, duyet san pham, rut tien, doi soat cod, broadcast"
                )
        );
    }

    public record SeedEntry(
            String type,
            String category,
            String targetRoles,
            int priority,
            String title,
            String content,
            String keywords
    ) {
    }
}
