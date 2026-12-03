package com.example.ecommerce;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Product;
import com.example.ecommerce.repository.ProductRepository;
import com.example.ecommerce.service.ProductService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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
}
