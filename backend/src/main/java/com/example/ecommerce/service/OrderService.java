package com.example.ecommerce.service;

import com.example.ecommerce.model.Product;
import com.example.ecommerce.dto.OrderItemResponse;
import com.example.ecommerce.dto.OrderRequest;
import com.example.ecommerce.dto.OrderResponse;
import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Cart;
import com.example.ecommerce.model.CartItem;
import com.example.ecommerce.model.Order;
import com.example.ecommerce.model.OrderItem;
import com.example.ecommerce.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OrderService {

    private static final Logger logger = LoggerFactory.getLogger(OrderService.class);
    private static final String PENDING_PAYMENT = "PENDING_PAYMENT";
    private static final String CANCELLED = "CANCELLED";

    private final OrderRepository orderRepository;
    private final CustomerService customerService;
    private final CartService cartService;
    private final ProductService productService;
    private final ConcurrentHashMap<String, Object> customerOrderLocks = new ConcurrentHashMap<>();

    public OrderService(
            OrderRepository orderRepository,
            CustomerService customerService,
            CartService cartService,
            ProductService productService) {
        this.orderRepository = orderRepository;
        this.customerService = customerService;
        this.cartService = cartService;
        this.productService = productService;
    }

    public OrderResponse createOrder(String customerId, OrderRequest request) {
        if (customerId == null || customerId.isBlank() || request == null || !customerId.equals(request.getCustomerId())) {
            throw new IllegalArgumentException("Request customerId must match the customerId in the URL");
        }
        Object lock = customerOrderLocks.computeIfAbsent(customerId, key -> new Object());
        synchronized (lock) {
            return createOrderInternal(customerId);
        }
    }

    private OrderResponse createOrderInternal(String customerId) {
        customerService.getCustomerOrThrow(customerId);

        Cart cart = cartService.getCart(customerId);
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) {
            throw new IllegalArgumentException("Cannot create an order from an empty cart");
        }

        List<OrderItem> items = new ArrayList<>();
        Map<String, Integer> requestedByProduct = new LinkedHashMap<>();
        Map<String, Product> loadedProducts = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<String, CartItem> entry : cart.getItems().entrySet()) {
            CartItem cartItem = entry.getValue();
            if (cartItem == null) {
                continue;
            }
            String productId = cartItem.getProductId() == null
                    ? entry.getKey()
                    : cartItem.getProductId();
            Product product = loadedProducts.computeIfAbsent(
                    productId, productService::getActiveProductOrThrow);
            int quantity = cartItem.getQuantity();
            if (quantity <= 0) {
                throw new IllegalArgumentException("Cart item quantity must be greater than zero");
            }
            int cumulativeQuantity = Math.addExact(
                    requestedByProduct.getOrDefault(product.getProductId(), 0),
                    quantity);
            if (cumulativeQuantity > product.getProdQuantity()) {
                throw new ConflictException(
                        "Insufficient stock for product: " + product.getProductId());
            }
            requestedByProduct.put(product.getProductId(), cumulativeQuantity);
            if (product.getProdPrice() == null) {
                throw new IllegalStateException("Product is missing a price: " + product.getProductId());
            }

            BigDecimal subtotal = product.getProdPrice().multiply(BigDecimal.valueOf(quantity));
            total = total.add(subtotal);
            items.add(OrderItem.builder()
                    .productId(product.getProductId())
                    .prodName(product.getProdName())
                    .prodPrice(product.getProdPrice())
                    .quantity(quantity)
                    .subtotal(subtotal)
                    .build());
        }
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Cannot create an order from an empty cart");
        }

        Order order = Order.builder()
                .customerId(customerId)
                .totalAmount(total)
                .orderStatus(PENDING_PAYMENT)
                .orderDate(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .items(items)
                .build();
        orderRepository.insertOrder(order);
        items.forEach(item -> item.setOrderId(order.getOrderId()));

        try {
            orderRepository.insertOrderItems(items);
        } catch (RuntimeException insertionFailure) {
            try {
                orderRepository.deleteOrderAndItems(order.getOrderId());
            } catch (RuntimeException compensationFailure) {
                insertionFailure.addSuppressed(compensationFailure);
                logger.error("Could not fully compensate failed order creation for order {}", order.getOrderId(),
                        compensationFailure);
            }
            throw insertionFailure;
        }

        return toResponse(order);
    }

    public OrderResponse getById(String orderId) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        }
        return toResponse(order);
    }

    public List<OrderResponse> getByCustomerId(String customerId) {
        return orderRepository.findByCustomerId(customerId).stream()
                .map(this::toResponse)
                .toList();
    }

    public OrderResponse cancel(String orderId) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        }
        if (!PENDING_PAYMENT.equals(order.getOrderStatus())) {
            throw new ConflictException("Only unpaid pending orders can be cancelled");
        }

        order.setOrderStatus(CANCELLED);
        return toResponse(orderRepository.updateStatus(order));
    }

    public synchronized OrderResponse fulfillOrder(String orderId) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("Order not found with id: " + orderId);
        }
        if (CANCELLED.equalsIgnoreCase(order.getOrderStatus())) {
            throw new ConflictException("Cannot fulfill a cancelled order: " + orderId);
        }

        if (!"PAID".equals(order.getOrderStatus()) && !"COMPLETED".equals(order.getOrderStatus())) {
            List<OrderItem> items = order.getItems();
            List<Map.Entry<String, Integer>> deducted = new ArrayList<>();
            try {
                if (items != null) {
                    for (OrderItem item : items) {
                        if (item.getProductId() != null && item.getQuantity() > 0) {
                            Product before = productService.getProductById(item.getProductId());
                            int qtyToRestore = before == null
                                    ? item.getQuantity()
                                    : Math.min(before.getProdQuantity(), item.getQuantity());
                            productService.deductStock(item.getProductId(), item.getQuantity());
                            deducted.add(Map.entry(item.getProductId(), qtyToRestore));
                        }
                    }
                }
                order.setOrderStatus("PAID");
                Order savedOrder = orderRepository.updateStatus(order);
                clearCartAfterFulfillment(savedOrder.getCustomerId(), orderId);
                return toResponse(savedOrder);
            } catch (RuntimeException failure) {
                for (int i = deducted.size() - 1; i >= 0; i--) {
                    Map.Entry<String, Integer> entry = deducted.get(i);
                    if (entry.getValue() > 0) {
                        try {
                            productService.restoreStock(entry.getKey(), entry.getValue());
                        } catch (RuntimeException restoreFailure) {
                            failure.addSuppressed(restoreFailure);
                            logger.error("Failed to restore stock for product {} after order {} fulfillment failure",
                                    entry.getKey(), orderId, restoreFailure);
                        }
                    }
                }
                throw failure;
            }
        }

        return toResponse(order);
    }

    private void clearCartAfterFulfillment(String customerId, String orderId) {
        if (customerId == null || customerId.isBlank()) {
            return;
        }
        try {
            cartService.clearCart(customerId);
        } catch (RuntimeException ex) {
            logger.warn("Order {} is marked PAID, but failed to clear cart for customer {}",
                    orderId, customerId, ex);
        }
    }

    private OrderResponse toResponse(Order order) {
        List<OrderItem> items = order.getItems() == null ? List.of() : order.getItems();
        return OrderResponse.builder()
                .orderId(order.getOrderId())
                .customerId(order.getCustomerId())
                .totalAmount(order.getTotalAmount())
                .orderStatus(order.getOrderStatus())
                .orderDate(order.getOrderDate())
                .items(items.stream()
                        .map(item -> OrderItemResponse.builder()
                                .productId(item.getProductId())
                                .prodName(item.getProdName())
                                .prodPrice(item.getProdPrice())
                                .quantity(item.getQuantity())
                                .subtotal(item.getSubtotal())
                                .build())
                        .toList())
                .build();
    }
}
