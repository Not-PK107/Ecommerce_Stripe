package com.example.ecommerce;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Product;
import com.example.ecommerce.repository.ProductRepository;
import com.example.ecommerce.service.ProductService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceTest {

    @Test
    void deductStock_ReducesQuantityCorrectly() {
        ProductRepository repository = mock(ProductRepository.class);
        ProductService service = new ProductService(repository);

        Product product = Product.builder()
                .productId("prod-1")
                .prodName("iPhone 16 Pro Max")
                .prodPrice(new BigDecimal("90000.00"))
                .prodQuantity(11)
                .active(true)
                .build();

        when(repository.findById("prod-1")).thenReturn(product);
        when(repository.update(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Product updated = service.deductStock("prod-1", 1);

        assertEquals(10, updated.getProdQuantity());
        verify(repository).update(product);
    }

    @Test
    void deductStock_DoesNotDropBelowZero() {
        ProductRepository repository = mock(ProductRepository.class);
        ProductService service = new ProductService(repository);

        Product product = Product.builder()
                .productId("prod-1")
                .prodName("iPhone 16 Pro Max")
                .prodPrice(new BigDecimal("90000.00"))
                .prodQuantity(2)
                .active(true)
                .build();

        when(repository.findById("prod-1")).thenReturn(product);
        when(repository.update(any(Product.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Product updated = service.deductStock("prod-1", 5);

        assertEquals(0, updated.getProdQuantity());
        verify(repository).update(product);
    }

    @Test
    void crudAndStockEdgeCases_ValidateInputsAndDelegateProperly() {
        ProductRepository repository = mock(ProductRepository.class);
        ProductService service = new ProductService(repository);

        Product existing = Product.builder()
                .productId("prod-1")
                .prodName("Old")
                .prodDescription("Old desc")
                .prodPrice(new BigDecimal("10.00"))
                .prodQuantity(5)
                .prodImage("https://example.com/1.jpg")
                .prodCategory("Cat")
                .active(true)
                .build();

        when(repository.save(existing)).thenReturn(existing);
        when(repository.findAll()).thenReturn(List.of(existing));
        when(repository.findById("prod-1")).thenReturn(existing);
        when(repository.findById("missing")).thenReturn(null);
        when(repository.update(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repository.deleteById("prod-1")).thenReturn(true);

        assertEquals(existing, service.addProduct(existing));
        assertEquals(1, service.getAllProducts().size());
        assertThrows(ResourceNotFoundException.class, () -> service.getActiveProductOrThrow("missing"));
        assertThrows(IllegalArgumentException.class, () -> service.deductStock("prod-1", 0));
        assertThrows(IllegalArgumentException.class, () -> service.restoreStock("prod-1", 0));

        Product restored = service.restoreStock("prod-1", 3);
        assertEquals(8, restored.getProdQuantity());

        Product updatedPayload = Product.builder()
                .prodName("New")
                .prodDescription("New desc")
                .prodPrice(new BigDecimal("20.00"))
                .prodQuantity(12)
                .prodImage("https://example.com/2.jpg")
                .prodCategory("NewCat")
                .build();
        Product updated = service.updateProduct("prod-1", updatedPayload);
        assertEquals("New", updated.getProdName());
        assertEquals(12, updated.getProdQuantity());

        assertTrue(service.deleteProduct("prod-1"));
    }

    @Test
    void getAllProducts_CachesWithinTtlAndInvalidatesOnWriteOrExpiry() {
        ProductRepository repository = mock(ProductRepository.class);
        AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        ProductService service = new ProductService(repository, nowNanos::get, Duration.ofSeconds(60).toNanos(), false);

        Product item = Product.builder()
                .productId("prod-1")
                .prodName("Lamp")
                .prodPrice(new BigDecimal("100.00"))
                .prodQuantity(5)
                .active(true)
                .build();

        when(repository.findAll()).thenReturn(List.of(item));
        when(repository.findById("prod-1")).thenReturn(item);
        when(repository.update(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));
        when(repository.save(any(Product.class))).thenReturn(item);
        when(repository.deleteById("prod-1")).thenReturn(true);

        // First call loads from repository; second call within TTL hits cache
        assertEquals(1, service.getAllProducts().size());
        assertEquals(1, service.getAllProducts().size());
        verify(repository, times(1)).findAll();

        // Advance clock past TTL -> reloads from repository
        nowNanos.addAndGet(Duration.ofSeconds(61).toNanos());
        service.getAllProducts();
        verify(repository, times(2)).findAll();

        // Stock deduction invalidates cache -> next read reloads
        service.deductStock("prod-1", 1);
        service.getAllProducts();
        verify(repository, times(3)).findAll();

        // Add/delete invalidates cache -> next read reloads
        service.addProduct(item);
        service.getAllProducts();
        verify(repository, times(4)).findAll();

        service.deleteProduct("prod-1");
        service.getAllProducts();
        verify(repository, times(5)).findAll();
    }

    @Test
    void getAllProducts_StaleWhileRevalidateReturnsImmediatelyAndDeduplicatesRefresh() throws Exception {
        ProductRepository repository = mock(ProductRepository.class);
        AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        ProductService service = new ProductService(repository, nowNanos::get, Duration.ofSeconds(60).toNanos(), true);

        Product initial = Product.builder()
                .productId("prod-1")
                .prodName("Lamp")
                .prodPrice(new BigDecimal("100.00"))
                .prodQuantity(5)
                .active(true)
                .build();
        Product refreshed = Product.builder()
                .productId("prod-1")
                .prodName("Lamp v2")
                .prodPrice(new BigDecimal("120.00"))
                .prodQuantity(4)
                .active(true)
                .build();

        CountDownLatch refreshStarted = new CountDownLatch(1);
        CountDownLatch allowRefreshFinish = new CountDownLatch(1);
        when(repository.findAll())
                .thenReturn(List.of(initial))
                .thenAnswer(inv -> {
                    refreshStarted.countDown();
                    assertTrue(allowRefreshFinish.await(2, TimeUnit.SECONDS));
                    return List.of(refreshed);
                });

        // Cold miss loads synchronously
        assertEquals("Lamp", service.getAllProducts().get(0).getProdName());

        // Advance past TTL -> returns stale immediately and triggers a single background refresh
        nowNanos.addAndGet(Duration.ofSeconds(61).toNanos());
        assertEquals("Lamp", service.getAllProducts().get(0).getProdName());
        assertTrue(refreshStarted.await(2, TimeUnit.SECONDS));
        assertEquals("Lamp", service.getAllProducts().get(0).getProdName());
        allowRefreshFinish.countDown();

        // Wait briefly for cache swap after refresh latch
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline && !"Lamp v2".equals(service.getAllProducts().get(0).getProdName())) {
            Thread.sleep(10);
        }
        assertEquals("Lamp v2", service.getAllProducts().get(0).getProdName());
        verify(repository, times(2)).findAll();
    }
}
