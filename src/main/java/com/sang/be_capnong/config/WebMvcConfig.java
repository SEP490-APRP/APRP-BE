package com.sang.be_capnong.config;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WebMvcConfig implements WebMvcConfigurer {

    ObjectProvider<AdminHubScopeInterceptor> adminHubScopeInterceptorProvider;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        adminHubScopeInterceptorProvider.ifAvailable(
                interceptor -> registry.addInterceptor(interceptor).addPathPatterns("/**")
        );
    }
}
