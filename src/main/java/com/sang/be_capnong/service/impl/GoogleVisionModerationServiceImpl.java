package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.vision.v1.*;
import com.google.protobuf.ByteString;
import com.sang.be_capnong.dto.ModerationCheckResult;
import com.sang.be_capnong.enums.AgriculturalProduceLabel;
import com.sang.be_capnong.enums.CookedFoodLabel;
import com.sang.be_capnong.enums.HumanPresenceLabel;
import com.sang.be_capnong.enums.NonAgriculturalItem;
import com.sang.be_capnong.enums.PackagingLabel;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.service.ImageDownloadService;
import com.sang.be_capnong.service.ImageModerationService;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Service
@FieldDefaults(level = AccessLevel.PRIVATE)
@Slf4j
public class GoogleVisionModerationServiceImpl implements ImageModerationService {

    final ImageAnnotatorClient imageAnnotatorClient;
    final ObjectMapper objectMapper;
    final ImageDownloadService imageDownloadService;

    // Nhãn quá chung chung (mọi món ăn/thịt/bánh đều có) — không dùng để đẩy điểm nông sản vượt ngưỡng
    private static final Set<String> GENERIC_FOOD_LABELS = Set.of("FOOD", "INGREDIENT", "STAPLE FOOD");
    private static final float COOKED_FOOD_REJECT_THRESHOLD = 75.0f;

    @Value("${google.vision.min-confidence:70.0}")
    float minConfidenceThreshold;

    @Value("${google.vision.non-agri-threshold:80.0}")
    float nonAgriThreshold;

    @Value("${google.vision.max-labels:30}")
    int maxLabels;

    @Autowired
    public GoogleVisionModerationServiceImpl(
            @Autowired(required = false) ImageAnnotatorClient imageAnnotatorClient,
            ObjectMapper objectMapper,
            ImageDownloadService imageDownloadService
    ) {
        this.imageAnnotatorClient = imageAnnotatorClient;
        this.objectMapper = objectMapper;
        this.imageDownloadService = imageDownloadService;
    }

    private boolean isComboOrMysteryBoxContext(String productName, Integer categoryId) {
        if (categoryId != null && categoryId == 5) {
            return true;
        }
        if (productName != null) {
            String lower = productName.toLowerCase();
            return lower.contains("combo")
                    || lower.contains("túi mù")
                    || lower.contains("tui mu")
                    || lower.contains("hộp mù")
                    || lower.contains("hop mu")
                    || lower.contains("blind box")
                    || lower.contains("mystery")
                    || lower.contains("mâm cơm")
                    || lower.contains("set rau")
                    || lower.contains("gói rau");
        }
        return false;
    }

    @Override
    public ModerationCheckResult checkImageUrl(String imageUrl) {
        return checkImageUrl(imageUrl, null, null);
    }

    @Override
    public ModerationCheckResult checkImageUrl(String imageUrl, String productName) {
        return checkImageUrl(imageUrl, productName, null);
    }

    @Override
    public ModerationCheckResult checkImageUrl(String imageUrl, String productName, Integer categoryId) {
        log.info("Starting image moderation via Google Cloud Vision API for URL: {} (product: {}, categoryId: {})", imageUrl, productName, categoryId);

        // Trường hợp credentials chưa được cấu hình -> Kích hoạt cơ chế Controlled Fail-Open
        if (imageAnnotatorClient == null) {
            log.warn("ImageAnnotatorClient is null (credentials not provided). Applying Controlled Fail-Open.");
            return buildFailOpenResult(new IllegalStateException("Google Cloud Vision credentials are not configured."));
        }

        try {
            // TRẠM 3: Phòng vệ an ninh SSRF 4 lớp (validate scheme, DNS rebinding, private IP, redirect never, <= 5MB)
            byte[] imageBytes = imageDownloadService.download(imageUrl);
            ByteString imgBytes = ByteString.copyFrom(imageBytes);

            // Xây dựng request đơn gộp cả LABEL_DETECTION và SAFE_SEARCH_DETECTION (Tiết kiệm 50% thời gian round-trip)
            Image img = Image.newBuilder().setContent(imgBytes).build();
            Feature featLabels = Feature.newBuilder()
                    .setType(Feature.Type.LABEL_DETECTION)
                    .setMaxResults(maxLabels)
                    .build();
            Feature featSafeSearch = Feature.newBuilder()
                    .setType(Feature.Type.SAFE_SEARCH_DETECTION)
                    .build();

            AnnotateImageRequest request = AnnotateImageRequest.newBuilder()
                    .setImage(img)
                    .addFeatures(featLabels)
                    .addFeatures(featSafeSearch)
                    .build();

            BatchAnnotateImagesResponse response = imageAnnotatorClient.batchAnnotateImages(List.of(request));
            if (response.getResponsesList().isEmpty()) {
                throw new RuntimeException("Empty response from Google Cloud Vision API");
            }

            AnnotateImageResponse annotateResponse = response.getResponses(0);
            if (annotateResponse.hasError()) {
                log.error("Google Cloud Vision API returned error: {}", annotateResponse.getError().getMessage());
                throw new RuntimeException(annotateResponse.getError().getMessage());
            }

            // BƯỚC 1: Phân tích nhãn nông sản (LABEL_DETECTION)
            boolean isComboOrMysteryBox = isComboOrMysteryBoxContext(productName, categoryId);
            float highestAgriConfidence = 0.0f;
            float highestSpecificAgriConfidence = 0.0f;
            float highestNonAgriConfidence = 0.0f;
            String topNonAgriName = null;
            float highestCookedFoodConfidence = 0.0f;
            String topCookedFoodName = null;
            float highestPackagingConfidence = 0.0f;
            String topPackagingName = null;
            boolean hasHumanOrBodyPresence = false;

            List<ModerationCheckResult.ModerationLabelItem> matchedLabels = new ArrayList<>();
            List<Map<String, Object>> rawLabelList = new ArrayList<>();

            for (EntityAnnotation annotation : annotateResponse.getLabelAnnotationsList()) {
                String description = annotation.getDescription();
                float scorePercent = annotation.getScore() * 100.0f;
                String upperDesc = description != null ? description.trim().toUpperCase() : "";

                Map<String, Object> rawItem = new HashMap<>();
                rawItem.put("name", description);
                rawItem.put("confidence", scorePercent);
                rawLabelList.add(rawItem);

                // 1. Kiểm tra dấu hiệu con người / cơ thể
                if (HumanPresenceLabel.isHumanPresence(description)) {
                    hasHumanOrBodyPresence = true;
                }

                // 2. Kiểm tra nhãn nông sản (loại trừ nhãn quá chung FOOD/INGREDIENT khỏi điểm nông sản)
                if (AgriculturalProduceLabel.isAgricultural(description) && !GENERIC_FOOD_LABELS.contains(upperDesc)) {
                    if (scorePercent > highestAgriConfidence) {
                        highestAgriConfidence = scorePercent;
                    }
                    boolean isSpecific = AgriculturalProduceLabel.findByLabel(description)
                            .map(AgriculturalProduceLabel::isSpecificProduce)
                            .orElse(false);
                    if (isSpecific && scorePercent > highestSpecificAgriConfidence) {
                        highestSpecificAgriConfidence = scorePercent;
                    }
                    matchedLabels.add(ModerationCheckResult.ModerationLabelItem.builder()
                            .labelName(description)
                            .parentLabel("GoogleVision")
                            .confidence(BigDecimal.valueOf(scorePercent).setScale(2, RoundingMode.HALF_UP))
                            .build());
                }

                // 3. Kiểm tra thức ăn nhanh / thực phẩm chế biến sẵn / thịt
                if (NonAgriculturalItem.isNonAgricultural(description)) {
                    if (scorePercent > highestNonAgriConfidence) {
                        highestNonAgriConfidence = scorePercent;
                        topNonAgriName = description;
                    }
                }

                // 4. Nhận diện món ăn nấu chín (cho phép gắn cờ ở Combo/Túi mù, nhưng dùng để chặn ở nông sản thường)
                if (CookedFoodLabel.isCookedFood(description) && !GENERIC_FOOD_LABELS.contains(upperDesc)) {
                    if (scorePercent > highestCookedFoodConfidence) {
                        highestCookedFoodConfidence = scorePercent;
                        topCookedFoodName = description;
                    }
                    if (isComboOrMysteryBox) {
                        matchedLabels.add(ModerationCheckResult.ModerationLabelItem.builder()
                                .labelName(description)
                                .parentLabel("CookedDish")
                                .confidence(BigDecimal.valueOf(scorePercent).setScale(2, RoundingMode.HALF_UP))
                                .build());
                    }
                }

                // 5. Nếu là Combo hoặc Túi mù: Nhận diện nhãn bao bì quà tặng
                if (isComboOrMysteryBox && PackagingLabel.isPackaging(description)) {
                    if (scorePercent > highestPackagingConfidence) {
                        highestPackagingConfidence = scorePercent;
                        topPackagingName = description;
                    }
                    matchedLabels.add(ModerationCheckResult.ModerationLabelItem.builder()
                            .labelName(description)
                            .parentLabel("Packaging")
                            .confidence(BigDecimal.valueOf(scorePercent).setScale(2, RoundingMode.HALF_UP))
                            .build());
                }
            }

            log.info("Google Vision labels: count={}, highestAgriConfidence={}%, highestNonAgriConfidence={}%, isComboOrBox={}",
                    annotateResponse.getLabelAnnotationsList().size(), highestAgriConfidence, highestNonAgriConfidence, isComboOrMysteryBox);

            // BƯỚC 2: Kiểm duyệt an toàn nội dung (SAFE_SEARCH_DETECTION) - MỨC 1 (Chặn cứng)
            SafeSearchAnnotation safeSearch = annotateResponse.getSafeSearchAnnotation();
            if (safeSearch != null) {
                Optional<ModerationCheckResult> unsafeResult = evaluateSafeSearch(safeSearch, highestAgriConfidence);
                if (unsafeResult.isPresent()) {
                    return unsafeResult.get();
                }
            }

            // BƯỚC 2.1: Chặn tuyệt đối đồ uống có cồn (Bia, Rượu, Cocktail) cho mọi trường hợp
            if (topNonAgriName != null && NonAgriculturalItem.isAlcoholLabel(topNonAgriName)) {
                return ModerationCheckResult.builder()
                        .isAgricultural(false)
                        .isFlagged(true)
                        .overallConfidence(BigDecimal.valueOf(highestNonAgriConfidence).setScale(2, RoundingMode.HALF_UP))
                        .rejectionReason("Ảnh sản phẩm chứa đồ uống có cồn (" + NonAgriculturalItem.getVietnameseNameOrDefault(topNonAgriName) + "), vi phạm quy định sàn.")
                        .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                        .labels(matchedLabels)
                        .build();
            }

            // BƯỚC 2.2: Xử lý ngữ cảnh COMBO & MYSTERY BOX (Nới lỏng vòng 1, gắn cờ Mức 2)
            if (isComboOrMysteryBox) {
                if (highestCookedFoodConfidence >= 45.0f) {
                    String foodVi = CookedFoodLabel.getVietnameseNameOrDefault(topCookedFoodName);
                    log.info("Combo context: detected cooked food '{}' ({}) ({}%), allowing with Level 2 flag for Admin review.",
                            topCookedFoodName, foodVi, highestCookedFoodConfidence);
                    return ModerationCheckResult.builder()
                            .isAgricultural(true)
                            .isFlagged(true)
                            .overallConfidence(BigDecimal.valueOf(Math.max(highestCookedFoodConfidence, highestAgriConfidence)).setScale(2, RoundingMode.HALF_UP))
                            .rejectionReason("Ảnh minh họa món ăn thành phẩm của Combo (" + foodVi + "), cần Admin kiểm duyệt mắt thường.")
                            .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                            .labels(matchedLabels)
                            .build();
                }
                if (highestPackagingConfidence >= 45.0f) {
                    String pkgVi = PackagingLabel.getVietnameseNameOrDefault(topPackagingName);
                    log.info("MysteryBox context: detected packaging '{}' ({}) ({}%), allowing with Level 2 flag for Admin review.",
                            topPackagingName, pkgVi, highestPackagingConfidence);
                    return ModerationCheckResult.builder()
                            .isAgricultural(true)
                            .isFlagged(true)
                            .overallConfidence(BigDecimal.valueOf(Math.max(highestPackagingConfidence, highestAgriConfidence)).setScale(2, RoundingMode.HALF_UP))
                            .rejectionReason("Ảnh bao bì / hộp quà của Túi mù Mystery Box (" + pkgVi + "), cần Admin kiểm duyệt mắt thường.")
                            .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                            .labels(matchedLabels)
                            .build();
                }
            }

            // BƯỚC 3: Đánh giá chất lượng & Phân loại 2 mức thông thường
            // Nhánh 3.1: MỨC 1 - Thức ăn nhanh / thịt / chế biến sẵn (Chặn cứng nếu không có nông sản cụ thể chiếm ưu thế)
            if (highestNonAgriConfidence >= nonAgriThreshold && highestSpecificAgriConfidence < minConfidenceThreshold) {
                String nonAgriVi = NonAgriculturalItem.getVietnameseNameOrDefault(topNonAgriName);
                return ModerationCheckResult.builder()
                        .isAgricultural(false)
                        .isFlagged(true)
                        .overallConfidence(BigDecimal.valueOf(highestNonAgriConfidence).setScale(2, RoundingMode.HALF_UP))
                        .rejectionReason("Ảnh sản phẩm là thực phẩm chế biến sẵn hoặc đồ uống (" + nonAgriVi + "), không phải nông sản tươi sống giải cứu.")
                        .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                        .labels(matchedLabels)
                        .build();
            }

            // Nhánh 3.1b: MỨC 1 - Món ăn nấu chín (chỉ áp dụng chặn cho nông sản thường, Combo/Túi mù đã xử lý ở Bước 2.2)
            if (!isComboOrMysteryBox && highestCookedFoodConfidence >= COOKED_FOOD_REJECT_THRESHOLD && highestSpecificAgriConfidence < minConfidenceThreshold) {
                String foodVi = CookedFoodLabel.getVietnameseNameOrDefault(topCookedFoodName);
                return ModerationCheckResult.builder()
                        .isAgricultural(false)
                        .isFlagged(true)
                        .overallConfidence(BigDecimal.valueOf(highestCookedFoodConfidence).setScale(2, RoundingMode.HALF_UP))
                        .rejectionReason("Ảnh sản phẩm là món ăn đã chế biến (" + foodVi + "), không phải nông sản tươi sống giải cứu.")
                        .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                        .labels(matchedLabels)
                        .build();
            }

            // Nhánh 3.2: MỨC 1 - Không phát hiện bất kỳ dấu hiệu nông sản nào (< 40%) (Chặn cứng)
            if (highestAgriConfidence < 40.0f) {
                return ModerationCheckResult.builder()
                        .isAgricultural(false)
                        .isFlagged(true)
                        .overallConfidence(BigDecimal.valueOf(highestAgriConfidence).setScale(2, RoundingMode.HALF_UP))
                        .rejectionReason("Ảnh sản phẩm không phải là nông sản (không phát hiện dấu hiệu rau, củ, quả, cây trồng).")
                        .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                        .labels(matchedLabels)
                        .build();
            }

            // Nhánh 3.3: MỨC 2 - Nông sản có độ nét thấp / xấu mã (40% <= confidence < 70%)
            // Vẫn cho phép lưu ảnh nhưng gắn cờ để Admin kiểm tra mắt thường
            if (highestAgriConfidence < minConfidenceThreshold) {
                return ModerationCheckResult.builder()
                        .isAgricultural(true)
                        .isFlagged(true)
                        .overallConfidence(BigDecimal.valueOf(highestAgriConfidence).setScale(2, RoundingMode.HALF_UP))
                        .rejectionReason("Nông sản có hình thức xấu mã hoặc ảnh chụp góc khuất/độ phân giải thấp (Độ tin cậy: "
                                + String.format(Locale.US, "%.1f", highestAgriConfidence) + "% < ngưỡng " + minConfidenceThreshold + "%). Đề nghị Admin kiểm tra thủ công.")
                        .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                        .labels(matchedLabels)
                        .build();
            }

            // Nhánh 3.4: Nông sản đạt chuẩn độ tin cậy (>= 70%) -> Kiểm tra so khớp loại nông sản cụ thể
            boolean isMismatch = false;
            String mismatchReason = null;

            if (!isComboOrMysteryBox) {
                Optional<AgriculturalProduceLabel> expectedProduceOpt = AgriculturalProduceLabel.detectExpectedProduce(productName);
                if (expectedProduceOpt.isPresent()) {
                    AgriculturalProduceLabel expected = expectedProduceOpt.get();
                    AgriculturalProduceLabel topConflictProduce = null;
                    float topConflictScore = 0.0f;
                    AgriculturalProduceLabel topGroupConflict = null;
                    float topGroupConflictScore = 0.0f;
                    boolean hasExpectedProduceFamily = false;

                    for (ModerationCheckResult.ModerationLabelItem item : matchedLabels) {
                        Optional<AgriculturalProduceLabel> detectedOpt = AgriculturalProduceLabel.findByLabel(item.getLabelName());
                        if (detectedOpt.isPresent()) {
                            AgriculturalProduceLabel detected = detectedOpt.get();
                            if (detected.isSpecificProduce() && expected.isFamilyCompatibleWith(detected)) {
                                hasExpectedProduceFamily = true;
                            } else if (detected.isSpecificProduce() && item.getConfidence().floatValue() >= 50.0f) {
                                if (item.getConfidence().floatValue() > topConflictScore) {
                                    topConflictProduce = detected;
                                    topConflictScore = item.getConfidence().floatValue();
                                }
                            } else if (detected == AgriculturalProduceLabel.ROOT_VEGETABLE && item.getConfidence().floatValue() >= 65.0f) {
                                if (item.getConfidence().floatValue() > topGroupConflictScore) {
                                    topGroupConflict = detected;
                                    topGroupConflictScore = item.getConfidence().floatValue();
                                }
                            }
                        }
                    }

                    // Nếu hoàn toàn không có họ hàng mong đợi, mà lại nhận diện ra loại cụ thể khác >= 50%
                    if (!hasExpectedProduceFamily && topConflictProduce != null) {
                        isMismatch = true;
                        mismatchReason = "Nghi ngờ ảnh chưa khớp với tên sản phẩm: Tên sản phẩm là '" + expected.getVietnameseName()
                                + "' nhưng AI nhận diện có đặc điểm '" + topConflictProduce.getVietnameseName()
                                + "' (" + String.format(Locale.US, "%.1f", topConflictScore) + "%). Đề nghị Admin kiểm tra mắt thường.";
                    } else if (!hasExpectedProduceFamily && topGroupConflict != null) {
                        isMismatch = true;
                        mismatchReason = "Nghi ngờ ảnh chưa khớp với tên sản phẩm: Tên sản phẩm là '" + expected.getVietnameseName()
                                + "' nhưng AI nhận diện thuộc nhóm '" + topGroupConflict.getVietnameseName()
                                + "' (" + String.format(Locale.US, "%.1f", topGroupConflictScore) + "%). Đề nghị Admin kiểm tra mắt thường.";
                    }
                }
            }

            return ModerationCheckResult.builder()
                    .isAgricultural(true)
                    .isFlagged(isMismatch)
                    .overallConfidence(BigDecimal.valueOf(highestAgriConfidence).setScale(2, RoundingMode.HALF_UP))
                    .rejectionReason(mismatchReason)
                    .rawResponse(objectMapper.writeValueAsString(rawLabelList))
                    .labels(matchedLabels)
                    .build();

        } catch (AppException e) {
            // Lỗi nghiệp vụ SSRF hoặc file invalid từ ImageDownloadService -> Ném ra ngoài, KHÔNG fail-open
            throw e;
        } catch (Exception e) {
            log.error("Error occurred while moderating image via Google Cloud Vision: {}. Applying Fail-Open mechanism.",
                    e.getMessage(), e);
            return buildFailOpenResult(e);
        }
    }

    private Optional<ModerationCheckResult> evaluateSafeSearch(SafeSearchAnnotation safeSearch, float agriConfidence) {
        Likelihood adult = safeSearch.getAdult();
        Likelihood violence = safeSearch.getViolence();
        Likelihood racy = safeSearch.getRacy();

        boolean isAdult = adult == Likelihood.LIKELY || adult == Likelihood.VERY_LIKELY;
        boolean isViolence = violence == Likelihood.LIKELY || violence == Likelihood.VERY_LIKELY;

        if (isAdult) {
            log.warn("Image rejected by Google SafeSearch: Adult content detected ({})", adult);
            return Optional.of(ModerationCheckResult.builder()
                    .isAgricultural(false)
                    .isFlagged(true)
                    .overallConfidence(BigDecimal.valueOf(95.0).setScale(2, RoundingMode.HALF_UP))
                    .rejectionReason("Ảnh sản phẩm chứa nội dung không phù hợp hoặc nhạy cảm người lớn (SafeSearch: Adult)")
                    .rawResponse("{\"adult\":\"" + adult.name() + "\"}")
                    .labels(Collections.emptyList())
                    .build());
        }

        if (isViolence) {
            log.warn("Image rejected by Google SafeSearch: Violence detected ({})", violence);
            return Optional.of(ModerationCheckResult.builder()
                    .isAgricultural(false)
                    .isFlagged(true)
                    .overallConfidence(BigDecimal.valueOf(95.0).setScale(2, RoundingMode.HALF_UP))
                    .rejectionReason("Ảnh sản phẩm chứa nội dung bạo lực hoặc gây phản cảm (SafeSearch: Violence)")
                    .rawResponse("{\"violence\":\"" + violence.name() + "\"}")
                    .labels(Collections.emptyList())
                    .build());
        }

        // Cơ chế chống oan sai (False-positive quả chuối / cà tím):
        // Nếu nông sản rất rõ nét (agriConfidence >= 85%) và racy ở mức LIKELY -> Không chặn oan người nông dân
        if (racy == Likelihood.LIKELY || racy == Likelihood.VERY_LIKELY) {
            if (agriConfidence >= 85.0f && racy == Likelihood.LIKELY) {
                log.info("Detected suggestive racy flag ({}) on high-confidence agricultural produce ({}%). Ignoring false positive.",
                        racy, agriConfidence);
                return Optional.empty();
            }

            log.warn("Image rejected by Google SafeSearch: Racy content detected ({})", racy);
            return Optional.of(ModerationCheckResult.builder()
                    .isAgricultural(false)
                    .isFlagged(true)
                    .overallConfidence(BigDecimal.valueOf(85.0).setScale(2, RoundingMode.HALF_UP))
                    .rejectionReason("Ảnh sản phẩm chứa nội dung nhạy cảm hoặc gợi cảm (SafeSearch: Racy)")
                    .rawResponse("{\"racy\":\"" + racy.name() + "\"}")
                    .labels(Collections.emptyList())
                    .build());
        }

        return Optional.empty();
    }

    private ModerationCheckResult buildFailOpenResult(Exception e) {
        return ModerationCheckResult.builder()
                .isAgricultural(true)
                .isFlagged(true)
                .overallConfidence(BigDecimal.valueOf(75.0).setScale(2, RoundingMode.HALF_UP))
                .rejectionReason("Hệ thống AI kiểm duyệt tạm thời gián đoạn, ảnh đã được lưu và đưa vào hàng đợi kiểm duyệt thủ công của Quản trị viên.")
                .rawResponse("FAIL_OPEN_FALLBACK: " + e.getMessage())
                .labels(Collections.emptyList())
                .build();
    }
}
