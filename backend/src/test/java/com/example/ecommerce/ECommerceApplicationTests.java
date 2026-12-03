package com.example.ecommerce;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "server.port=0",
        "app.catalyst.enabled=false",
        "stripe.secret-key=sk_test_unit_placeholder",
        "stripe.webhook-secret=whsec_test_unit_placeholder",
        "zoho.catalyst.project-id=test-catalyst-project-id",
        "zoho.catalyst.project-key=test-catalyst-project-key",
        "zoho.catalyst.client-id=test-catalyst-client-id",
        "zoho.catalyst.client-secret=test-catalyst-client-secret",
        "zoho.catalyst.refresh-token=test-catalyst-refresh-token"
})
class ECommerceApplicationTests {

    @Test
    void contextLoads() {
    }

}
