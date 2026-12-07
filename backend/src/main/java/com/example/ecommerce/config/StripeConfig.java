
package com.example.ecommerce.config;

import com.stripe.StripeClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class StripeConfig {

    @Bean
    @Lazy
    public StripeClient stripeClient(
            @Value("${stripe.secret-key:}") String secretKey) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("stripe.secret-key must be configured");
        }
        return new StripeClient(secretKey);
    }


}
