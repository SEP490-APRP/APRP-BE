package com.sang.be_capnong.entity;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Entity
@Table(name = "bot_knowledge")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class BotKnowledge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    int id;

    String type;

    @Column(length = 255)
    String title;

    @Column(columnDefinition = "TEXT")
    String content;

    @Column(columnDefinition = "TEXT")
    String keywords;

    /** Danh sách ChatbotPersona phân cách bằng dấu phẩy hoặc ALL (vd: "GUEST,BUYER" hoặc "SHOP"). Null = ALL. */
    @Column(name = "target_roles", length = 255)
    String targetRoles;

    /** Nhóm tri thức (vd: CAMPAIGN_BUYER, WALLET_FINANCE, SHIPPER_OPS...). */
    @Column(name = "category", length = 80)
    String category;

    @Column(name = "priority")
    Integer priority;

    Boolean active;
    LocalDateTime createdAt;
    LocalDateTime updatedAt;
}
