package com.sang.be_capnong.config;

import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.service.AdminScopeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminHubScopeInterceptorChatbotTest {

    @Test
    @DisplayName("Sub-Admin (HUB_ADMIN & CAMPAIGN_ADMIN) gọi được chatbot nhưng vẫn bị chặn route ngoài scope")
    void subAdminsCanUseChatbotWithinScope() {
        AdminScopeService hubScope = mock(AdminScopeService.class);
        when(hubScope.currentScope()).thenReturn(AdminScopeService.AdminScopeType.HUB_ADMIN);
        AdminHubScopeInterceptor hubInterceptor = new AdminHubScopeInterceptor(hubScope);

        assertTrue(hubInterceptor.preHandle(req("POST", "/chatbot/message"), new MockHttpServletResponse(), new Object()));
        assertTrue(hubInterceptor.preHandle(req("POST", "/api/v1/chatbot/message"), new MockHttpServletResponse(), new Object()));
        assertTrue(hubInterceptor.preHandle(req("GET", "/chatbot/history"), new MockHttpServletResponse(), new Object()));
        assertTrue(hubInterceptor.preHandle(req("DELETE", "/api/v1/chatbot/history"), new MockHttpServletResponse(), new Object()));
        assertTrue(hubInterceptor.preHandle(req("GET", "/chatbot/config"), new MockHttpServletResponse(), new Object()));

        AppException hubDenied = assertThrows(AppException.class,
                () -> hubInterceptor.preHandle(req("GET", "/admin/users"), new MockHttpServletResponse(), new Object()));
        assertEquals(ErrorCode.HUB_ACCESS_DENIED, hubDenied.getErrorCode());

        AdminScopeService campScope = mock(AdminScopeService.class);
        when(campScope.currentScope()).thenReturn(AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN);
        AdminHubScopeInterceptor campInterceptor = new AdminHubScopeInterceptor(campScope);

        assertTrue(campInterceptor.preHandle(req("POST", "/chatbot/message"), new MockHttpServletResponse(), new Object()));
        assertTrue(campInterceptor.preHandle(req("GET", "/api/v1/chatbot/config"), new MockHttpServletResponse(), new Object()));

        AppException campDenied = assertThrows(AppException.class,
                () -> campInterceptor.preHandle(req("POST", "/admin/campaigns/1/cancel"), new MockHttpServletResponse(), new Object()));
        assertEquals(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY, campDenied.getErrorCode());
    }

    private static MockHttpServletRequest req(String method, String uri) {
        MockHttpServletRequest r = new MockHttpServletRequest(method, uri);
        r.setServletPath(uri);
        return r;
    }
}
