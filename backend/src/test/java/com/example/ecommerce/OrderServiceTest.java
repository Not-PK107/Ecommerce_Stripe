package com.example.ecommerce;

import com.example.ecommerce.dto.OrderRequest;
import com.example.ecommerce.dto.OrderResponse;
import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Cart;
import com.example.ecommerce.model.CartItem;
import com.example.ecommerce.model.Order;
import com.example.ecommerce.model.Product;
import com.example.ecommerce.repository.OrderRepository;
import com.example.ecommerce.service.CartService;
import com.example.ecommerce.service.CustomerService;
import com.example.ecommerce.service.OrderService;
import com.example.ecommerce.service.ProductService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    @Test
    void createOrder_UsesCurrentProductPriceAndKeepsCartUntilPaymentSucceeds() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        CartItem cartItem = CartItem.builder()
                .productId("product-1")
                .prodName("Stale name")
                .prodPrice(new BigDecimal("0.01"))
                .quantity(2)
                .subtotal(new BigDecimal("0.02"))
                .build();
        Cart cart = new Cart("customer-1", new LinkedHashMap<>());
        cart.getItems().put("product-1", cartItem);
        when(cartService.getCart("customer-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("product-1")).thenReturn(
                Product.builder()
                        .productId("product-1")
                        .prodName("Current name")
                        .prodPrice(new BigDecimal("4.50"))
                        .prodQuantity(10)
                        .build());
        doAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setOrderId("51");
            return order;
        }).when(orderRepository).insertOrder(any(Order.class));

        OrderResponse response = service.createOrder("customer-1", request("customer-1"));

        assertEquals("51", response.getOrderId());
        assertEquals(new BigDecimal("9.00"), response.getTotalAmount());
        assertEquals("PENDING_PAYMENT", response.getOrderStatus());
        assertEquals("Current name", response.getItems().get(0).getProdName());
        assertEquals(new BigDecimal("4.50"), response.getItems().get(0).getProdPrice());
        verify(orderRepository).insertOrderItems(argThat(items ->
                items.size() == 1
                        && "51".equals(items.get(0).getOrderId())
                        && new BigDecimal("9.00").equals(items.get(0).getSubtotal())));
        verify(cartService, never()).clearCart("customer-1");
    }

    @Test
    void createOrder_WhenItemInsertFails_CompensatesAndKeepsCart() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        Cart cart = new Cart("customer-1", new LinkedHashMap<>());
        cart.getItems().put("product-1", CartItem.builder()
                .productId("product-1").quantity(1).build());
        when(cartService.getCart("customer-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("product-1")).thenReturn(
                Product.builder().productId("product-1").prodName("Item")
                        .prodPrice(BigDecimal.ONE).prodQuantity(5).build());
        doAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setOrderId("51");
            return order;
        }).when(orderRepository).insertOrder(any(Order.class));
        doThrow(new IllegalStateException("Item insert failed"))
                .when(orderRepository).insertOrderItems(any());

        assertThrows(IllegalStateException.class,
                () -> service.createOrder("customer-1", request("customer-1")));

        verify(orderRepository).deleteOrderAndItems("51");
        verify(cartService, never()).clearCart("customer-1");
    }

    @Test
    void createOrder_WhenStockIsInsufficient_DoesNotCreateOrder() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        Cart cart = new Cart("customer-1", new LinkedHashMap<>());
        cart.getItems().put("product-1", CartItem.builder()
                .productId("product-1").quantity(2).build());
        when(cartService.getCart("customer-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("product-1")).thenReturn(
                Product.builder().productId("product-1").prodName("Item")
                        .prodPrice(BigDecimal.ONE).prodQuantity(1).build());

        assertThrows(ConflictException.class,
                () -> service.createOrder("customer-1", request("customer-1")));

        verify(orderRepository, never()).insertOrder(any());
    }

    @Test
    void fulfillOrder_DeductsStockAndUpdatesStatusToPaid() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        com.example.ecommerce.model.OrderItem item = com.example.ecommerce.model.OrderItem.builder()
                .productId("product-1")
                .prodName("iPhone 16 Pro Max")
                .quantity(2)
                .prodPrice(new BigDecimal("90000.00"))
                .subtotal(new BigDecimal("180000.00"))
                .build();

        Order order = Order.builder()
                .orderId("51")
                .customerId("customer-1")
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(item))
                .build();

        when(orderRepository.findById("51")).thenReturn(order);
        when(orderRepository.updateStatus(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        OrderResponse response = service.fulfillOrder("51");

        assertEquals("PAID", response.getOrderStatus());
        verify(productService).deductStock("product-1", 2);
        verify(orderRepository).updateStatus(order);
        verify(cartService).clearCart("customer-1");
    }

    @Test
    void fulfillOrder_WhenStockDeductionFails_DoesNotMarkOrderPaid() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        com.example.ecommerce.model.OrderItem item = com.example.ecommerce.model.OrderItem.builder()
                .productId("product-1")
                .quantity(2)
                .build();
        Order order = Order.builder()
                .orderId("51")
                .customerId("customer-1")
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(item))
                .build();

        when(orderRepository.findById("51")).thenReturn(order);
        doThrow(new IllegalStateException("Catalyst update failed"))
                .when(productService).deductStock("product-1", 2);

        assertThrows(IllegalStateException.class, () -> service.fulfillOrder("51"));
        verify(orderRepository, never()).updateStatus(any());
        verify(cartService, never()).clearCart(any());
    }

    @Test
    void fulfillOrder_WhenClearCartFails_StillReturnsPaidOrder() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        Order order = Order.builder()
                .orderId("51")
                .customerId("customer-1")
                .orderStatus("PENDING_PAYMENT")
                .items(List.of())
                .build();

        when(orderRepository.findById("51")).thenReturn(order);
        when(orderRepository.updateStatus(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new IllegalStateException("Cart delete failed")).when(cartService).clearCart("customer-1");

        OrderResponse response = service.fulfillOrder("51");

        assertEquals("PAID", response.getOrderStatus());
        verify(orderRepository).updateStatus(order);
        verify(cartService).clearCart("customer-1");
    }

    @Test
    void createOrder_ValidatesCustomerMatchEmptyCartQuantityAndMissingPrice() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder("cust-1", request("cust-2")));

        when(cartService.getCart("cust-1")).thenReturn(new Cart("cust-1", new LinkedHashMap<>()));
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder("cust-1", request("cust-1")));

        Cart zeroQtyCart = new Cart("cust-1", new LinkedHashMap<>());
        zeroQtyCart.getItems().put("p-1", CartItem.builder().productId("p-1").quantity(0).build());
        when(cartService.getCart("cust-1")).thenReturn(zeroQtyCart);
        when(productService.getActiveProductOrThrow("p-1")).thenReturn(
                Product.builder().productId("p-1").prodName("Item").prodPrice(BigDecimal.ONE).prodQuantity(5).build());
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder("cust-1", request("cust-1")));

        Cart missingPriceCart = new Cart("cust-1", new LinkedHashMap<>());
        missingPriceCart.getItems().put("p-1", CartItem.builder().productId("p-1").quantity(1).build());
        when(cartService.getCart("cust-1")).thenReturn(missingPriceCart);
        when(productService.getActiveProductOrThrow("p-1")).thenReturn(
                Product.builder().productId("p-1").prodName("Item").prodPrice(null).prodQuantity(5).build());
        assertThrows(IllegalStateException.class,
                () -> service.createOrder("cust-1", request("cust-1")));
    }

    @Test
    void createOrder_WhenCompensationAlsoFails_AttachesSuppressedException() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        CustomerService customerService = mock(CustomerService.class);
        CartService cartService = mock(CartService.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(orderRepository, customerService, cartService, productService);

        Cart cart = new Cart("customer-1", new LinkedHashMap<>());
        cart.getItems().put("product-1", CartItem.builder().productId("product-1").quantity(1).build());
        when(cartService.getCart("customer-1")).thenReturn(cart);
        when(productService.getActiveProductOrThrow("product-1")).thenReturn(
                Product.builder().productId("product-1").prodName("Item")
                        .prodPrice(BigDecimal.ONE).prodQuantity(5).build());
        doAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setOrderId("51");
            return order;
        }).when(orderRepository).insertOrder(any(Order.class));
        doThrow(new IllegalStateException("Item insert failed"))
                .when(orderRepository).insertOrderItems(any());
        doThrow(new IllegalStateException("Cleanup failed"))
                .when(orderRepository).deleteOrderAndItems("51");

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.createOrder("customer-1", request("customer-1")));
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals("Cleanup failed", thrown.getSuppressed()[0].getMessage());
    }

    @Test
    void cancel_HandlesPendingMissingAndAlreadyPaidOrders() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        OrderService service = new OrderService(
                orderRepository, mock(CustomerService.class), mock(CartService.class), mock(ProductService.class));

        when(orderRepository.findById("missing")).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> service.cancel("missing"));

        Order paidOrder = Order.builder().orderId("52").orderStatus("PAID").build();
        when(orderRepository.findById("52")).thenReturn(paidOrder);
        assertThrows(ConflictException.class, () -> service.cancel("52"));

        Order pendingOrder = Order.builder().orderId("51").orderStatus("PENDING_PAYMENT").build();
        when(orderRepository.findById("51")).thenReturn(pendingOrder);
        when(orderRepository.updateStatus(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        OrderResponse cancelled = service.cancel("51");
        assertEquals("CANCELLED", cancelled.getOrderStatus());
    }

    @Test
    void fulfillOrder_IsIdempotentRejectsCancelledAndRestoresStockOnPartialFailure() {
        OrderRepository orderRepository = mock(OrderRepository.class);
        ProductService productService = mock(ProductService.class);
        OrderService service = new OrderService(
                orderRepository, mock(CustomerService.class), mock(CartService.class), productService);

        when(orderRepository.findById("missing")).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> service.fulfillOrder("missing"));

        when(orderRepository.findById("cancelled")).thenReturn(
                Order.builder().orderId("cancelled").orderStatus("CANCELLED").build());
        assertThrows(ConflictException.class, () -> service.fulfillOrder("cancelled"));

        when(orderRepository.findById("already-paid")).thenReturn(
                Order.builder().orderId("already-paid").orderStatus("PAID").build());
        assertEquals("PAID", service.fulfillOrder("already-paid").getOrderStatus());
        verify(productService, never()).deductStock(any(), org.mockito.ArgumentMatchers.anyInt());

        com.example.ecommerce.model.OrderItem item1 = com.example.ecommerce.model.OrderItem.builder()
                .productId("prod-1").quantity(2).build();
        com.example.ecommerce.model.OrderItem item2 = com.example.ecommerce.model.OrderItem.builder()
                .productId("prod-2").quantity(3).build();
        Order multiOrder = Order.builder()
                .orderId("55")
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(item1, item2))
                .build();
        when(orderRepository.findById("55")).thenReturn(multiOrder);
        when(productService.getProductById("prod-1"))
                .thenReturn(Product.builder().productId("prod-1").prodQuantity(10).build());
        when(productService.getProductById("prod-2"))
                .thenReturn(Product.builder().productId("prod-2").prodQuantity(5).build());
        doThrow(new IllegalStateException("Second deduction failed"))
                .when(productService).deductStock("prod-2", 3);

        assertThrows(IllegalStateException.class, () -> service.fulfillOrder("55"));
        verify(productService).restoreStock("prod-1", 2);
        verify(orderRepository, never()).updateStatus(any());
    }

    private OrderRequest request(String customerId) {
        OrderRequest request = new OrderRequest();
        request.setCustomerId(customerId);
        return request;
    }
}
