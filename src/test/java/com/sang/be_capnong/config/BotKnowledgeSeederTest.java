package com.sang.be_capnong.config;

import com.sang.be_capnong.entity.BotKnowledge;
import com.sang.be_capnong.enums.ChatbotPersona;
import com.sang.be_capnong.repository.BotKnowledgeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BotKnowledgeSeederTest {

    @Mock
    BotKnowledgeRepository repository;

    @Test
    @DisplayName("BotKnowledgeSeeder: nạp đủ 13 nhóm tri thức và chạy lại không tạo trùng")
    void seedsIdempotentlyAcrossAllRoles() {
        when(repository.findFirstByTypeIgnoreCase(anyString())).thenReturn(Optional.empty());
        BotKnowledgeSeeder seeder = new BotKnowledgeSeeder(repository);

        seeder.seedAll();

        ArgumentCaptor<BotKnowledge> captor = ArgumentCaptor.forClass(BotKnowledge.class);
        verify(repository, times(13)).save(captor.capture());

        List<BotKnowledge> saved = captor.getAllValues();
        assertTrue(saved.stream().anyMatch(k -> "SYS_CAMPAIGN_BUYER".equals(k.getType())));
        assertTrue(saved.stream().anyMatch(k -> "SYS_CAMPAIGN_SHOP".equals(k.getType())));
        assertTrue(saved.stream().anyMatch(k -> "SYS_CAMPAIGN_SHIPPER".equals(k.getType())));
        assertTrue(saved.stream().anyMatch(k -> "SYS_HUB_OPS".equals(k.getType())));
        assertTrue(saved.stream().anyMatch(k -> "SYS_ADMIN_GOVERNANCE".equals(k.getType())));

        // Kiểm tra idempotency khi dữ liệu đã khớp
        BotKnowledge first = saved.get(0);
        reset(repository);
        when(repository.findFirstByTypeIgnoreCase(anyString())).thenAnswer(inv -> {
            String t = inv.getArgument(0);
            return saved.stream().filter(k -> k.getType().equals(t)).findFirst();
        });
        seeder.seedAll();
        verify(repository, never()).save(any());
        assertNotNull(first.getTargetRoles());
        assertNotNull(ChatbotPersona.values());
    }
}
