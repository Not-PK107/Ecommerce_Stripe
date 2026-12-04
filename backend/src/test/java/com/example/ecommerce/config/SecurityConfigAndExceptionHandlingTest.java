package com.example.ecommerce.config;

import com.example.ecommerce.exception.ApiErrorResponse;
import com.example.ecommerce.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityConfigAndExceptionHandlingTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    SecurityAutoConfiguration.class,
                    ServletWebSecurityAutoConfiguration.class
            ))
            .withUserConfiguration(SecurityConfig.class);

    @Test
    void corsFilter_EnabledByDefaultAndDisabledWhenAppCorsEnabledFalse() {
        contextRunner
                .withPropertyValues(
                        "app.cors.allowed-origin=https://ecommerce-yxmlbxuy.onslate.in",
                        "app.frontend-url=https://ecommerce-yxmlbxuy.onslate.in"
                )
                .run(context -> {
                    assertTrue(context.containsBean("corsConfigurationSource"));
                    assertNotNull(context.getBean(CorsConfigurationSource.class));
                    SecurityFilterChain chain = context.getBean(SecurityFilterChain.class);
                    assertTrue(chain.getFilters().stream().anyMatch(CorsFilter.class::isInstance));
                });

        contextRunner
                .withPropertyValues(
                        "app.cors.enabled=false",
                        "app.cors.allowed-origin=https://ecommerce-yxmlbxuy.onslate.in",
                        "app.frontend-url=https://ecommerce-yxmlbxuy.onslate.in"
                )
                .run(context -> {
                    assertFalse(context.containsBean("corsConfigurationSource"));
                    SecurityFilterChain chain = context.getBean(SecurityFilterChain.class);
                    assertFalse(chain.getFilters().stream().anyMatch(CorsFilter.class::isInstance));
                });
    }

    @Test
    void resolveAllowedOrigins_UsesConfiguredOriginsWithoutForcingLocalhost() {
        List<String> origins = SecurityConfig.resolveAllowedOrigins(
                "https://shop.example.com/, https://admin.example.com",
                "https://shop.example.com"
        );

        assertEquals(List.of("https://shop.example.com", "https://admin.example.com"), origins);
        assertFalse(origins.contains("http://localhost:2000"));
    }

    @Test
    void resolveAllowedOrigins_DefaultsToLocalhostWhenNoOriginsConfigured() {
        List<String> origins = SecurityConfig.resolveAllowedOrigins(" ", null);

        assertEquals(List.of("http://localhost:2000"), origins);
    }

    @Test
    void handleGeneralException_ReturnsGeneric500WithoutLeakingInternalMessage() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/confirm/5001");

        ResponseEntity<ApiErrorResponse> response = handler.handleGeneralException(
                new IllegalStateException("Secret internal stack detail"),
                request
        );

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(500, response.getBody().getStatus());
        assertEquals("Internal Server Error", response.getBody().getError());
        assertEquals("An unexpected error occurred", response.getBody().getMessage());
        assertEquals("/api/payments/confirm/5001", response.getBody().getPath());
    }
}
