package com.example.ecommerce;

import com.example.ecommerce.dto.AddToCartRequest;
import com.example.ecommerce.dto.UpdateCartRequest;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Cart;
import com.example.ecommerce.model.CartItem;
import com.example.ecommerce.model.Product;
import com.example.ecommerce.repository.CartRepository;
import com.example.ecommerce.service.CartService;
import com.example.ecommerce.service.ProductService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CartServiceTest {

    private final CartRepository cartRepository = mock(CartRepository.class);
    private final ProductService productService = mock(ProductService.class);
    private final CartService cartService = new CartService(cartRepository, productService);

    @Test
    void addItem_WhenNewItem_AddsToCartAndCalculatesSubtotal() {
        Product product = product("prod-1", "Keyboard", "1500.00", 5);
        Cart cart = new Cart("cust-1", new LinkedHashMap<>());

        when(productService.getActiveProductOrThrow("prod-1")).thenReturn(product);
        when(cartRepository.getOrCreate("cust-1")).thenReturn(cart);
        when(cartRepository.save(eq("cust-1"), any(Cart.class))).thenAnswer(inv -> inv.getArgument(1));

        Cart saved = cartService.addItem("cust-1", new AddToCartRequest("prod-1", 2));

        assertEquals(1, saved.getItems().size());
        CartItem item = saved.getItems().get("prod-1");
        assertEquals(2, item.getQuantity());
        assertEquals(new BigDecimal("3000.00"), item.getSubtotal());
        assertEquals(new BigDecimal("3000.00"), saved.getTotalAmount());
    }

    @Test
    void addItem_WhenItemAlreadyInCart_MergesQuantityAndRefreshesCatalogPrice() {
        Product product = product("prod-1", "Keyboard V2", "2000.00", 5);
        Cart cart = new Cart("cust-1", new LinkedHashMap<>());
        cart.addItem(CartItem.builder()
                .productId("prod-1")
                .prodName("Keyboard V1")
                .prodPrice(new BigDecimal("1500.00"))
                .quantity(2)
                .subtotal(new BigDecimal("3000.00"))
                .build());

        when(productService.getActiveProductOrThrow("prod-1")).thenReturn(product);
        when(cartRepository.getOrCreate("cust-1")).thenReturn(cart);
        when(cartRepository.save(eq("cust-1"), any(Cart.class))).thenAnswer(inv -> inv.getArgument(1));

        Cart saved = cartService.addItem("cust-1", new AddToCartRequest("prod-1", 3));

        CartItem updated = saved.getItems().get("prod-1");
        assertEquals(5, updated.getQuantity());
        assertEquals("Keyboard V2", updated.getProdName());
        assertEquals(new BigDecimal("2000.00"), updated.getProdPrice());
        assertEquals(new BigDecimal("10000.00"), updated.getSubtotal());
    }

    @Test
    void addItem_WhenCombinedQuantityExceedsStockOrNonPositive_ThrowsIllegalArgumentException() {
        Product product = product("prod-1", "Keyboard", "1500.00", 3);
        Cart cart = new Cart("cust-1", new LinkedHashMap<>());
        cart.addItem(CartItem.builder().productId("prod-1").quantity(2).build());

        when(productService.getActiveProductOrThrow("prod-1")).thenReturn(product);
        when(cartRepository.getOrCreate("cust-1")).thenReturn(cart);

        assertThrows(IllegalArgumentException.class,
                () -> cartService.addItem("cust-1", new AddToCartRequest("prod-1", 2)));
        assertThrows(IllegalArgumentException.class,
                () -> cartService.addItem("cust-1", new AddToCartRequest("prod-1", Integer.MAX_VALUE)));
        assertThrows(IllegalArgumentException.class,
                () -> cartService.addItem("cust-1", new AddToCartRequest("prod-1", 0)));

        verify(cartRepository, never()).save(any(), any());
    }

    @Test
    void updateItemQuantity_WhenCartMissingOrEmpty_ThrowsResourceNotFoundException() {
        when(cartRepository.findByCustomerId("cust-null")).thenReturn(null);
        when(cartRepository.findByCustomerId("cust-empty")).thenReturn(new Cart("cust-empty", new LinkedHashMap<>()));

        assertThrows(ResourceNotFoundException.class,
                () -> cartService.updateItemQuantity("cust-null", "prod-1", new UpdateCartRequest(1)));
        assertThrows(ResourceNotFoundException.class,
                () -> cartService.updateItemQuantity("cust-empty", "prod-1", new UpdateCartRequest(1)));
    }

    @Test
    void updateItemQuantity_WhenItemMissingOrExceedsStock_ThrowsExpectedException() {
        Cart cart = new Cart("cust-1", new LinkedHashMap<>());
        cart.addItem(CartItem.builder().productId("prod-1").quantity(1).build());
        when(cartRepository.findByCustomerId("cust-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("prod-1"))
                .thenReturn(product("prod-1", "Keyboard", "1500.00", 2));

        assertThrows(ResourceNotFoundException.class,
                () -> cartService.updateItemQuantity("cust-1", "prod-missing", new UpdateCartRequest(1)));
        assertThrows(IllegalArgumentException.class,
                () -> cartService.updateItemQuantity("cust-1", "prod-1", new UpdateCartRequest(3)));
        assertThrows(IllegalArgumentException.class,
                () -> cartService.updateItemQuantity("cust-1", "prod-1", new UpdateCartRequest(0)));
    }

    @Test
    void updateItemQuantity_WhenValid_UpdatesQuantityAndSubtotal() {
        Cart cart = new Cart("cust-1", new LinkedHashMap<>());
        cart.addItem(CartItem.builder()
                .productId("prod-1")
                .prodName("Old Name")
                .prodPrice(new BigDecimal("100.00"))
                .quantity(1)
                .subtotal(new BigDecimal("100.00"))
                .build());

        when(cartRepository.findByCustomerId("cust-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("prod-1"))
                .thenReturn(product("prod-1", "New Name", "250.00", 5));
        when(cartRepository.save(eq("cust-1"), any(Cart.class))).thenAnswer(inv -> inv.getArgument(1));

        Cart updated = cartService.updateItemQuantity("cust-1", "prod-1", new UpdateCartRequest(4));

        assertEquals(4, updated.getItems().get("prod-1").getQuantity());
        assertEquals("New Name", updated.getItems().get("prod-1").getProdName());
        assertEquals(new BigDecimal("1000.00"), updated.getItems().get("prod-1").getSubtotal());
    }

    @Test
    void removeItemAndClearCart_DelegateToRepository() {
        Cart afterRemove = new Cart("cust-1", new LinkedHashMap<>());
        when(cartRepository.getOrCreate("cust-1")).thenReturn(afterRemove);

        Cart result = cartService.removeItem("cust-1", "prod-1");
        assertEquals(afterRemove, result);
        verify(cartRepository).deleteItem("cust-1", "prod-1");

        cartService.clearCart("cust-1");
        verify(cartRepository).deleteByCustomerId("cust-1");
    }

    private static Product product(String id, String name, String price, int qty) {
        return Product.builder()
                .productId(id)
                .prodName(name)
                .prodDescription("Description")
                .prodPrice(new BigDecimal(price))
                .prodQuantity(qty)
                .prodImage("https://example.com/img.jpg")
                .prodCategory("Electronics")
                .active(true)
                .build();
    }
}
