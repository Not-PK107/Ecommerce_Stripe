package com.example.ecommerce.service;

import com.zc.common.ZCProject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

/**
 * Warms the in-memory product catalog cache after startup when the Catalyst SDK can run outside an
 * incoming AppSail HTTP request (local mode or pre-configured OAuth mode).
 */
@Component
public class ProductCacheWarmup {

    private static final Logger logger = LoggerFactory.getLogger(ProductCacheWarmup.class);

    private final ProductService productService;
    private final ObjectProvider<ZCProject> zcProjectProvider;
    private final boolean catalystEnabled;

    public ProductCacheWarmup(
            ProductService productService,
            ObjectProvider<ZCProject> zcProjectProvider,
            @Value("${app.catalyst.enabled:false}") boolean catalystEnabled) {
        this.productService = productService;
        this.zcProjectProvider = zcProjectProvider;
        this.catalystEnabled = catalystEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUpOnReady() {
        if (catalystEnabled && zcProjectProvider.getIfAvailable() == null) {
            logger.debug("Skipping startup product cache warmup in AppSail per-request header mode");
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                productService.getAllProducts();
            } catch (Exception ex) {
                logger.debug("Startup product cache warmup skipped due to error: {}", ex.getMessage());
            }
        });
    }
}
