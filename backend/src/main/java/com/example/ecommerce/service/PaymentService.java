package com.example.ecommerce.service;

import com.example.ecommerce.dto.OrderItemResponse;
import com.example.ecommerce.dto.OrderResponse;
import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.model.Payment;
import com.example.ecommerce.repository.PaymentRepository;
import com.stripe.StripeClient;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.StripeCollection;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionListParams;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class PaymentService {

    private static final Set<String> PENDING_STATUSES = Set.of("PENDING", "PENDING_PAYMENT");
    private static final int MAX_SESSION_LOOKUP_PAGES = 5;
    private static final long SESSION_LOOKUP_PAGE_SIZE = 100L;

    private final StripeClient stripeClient;
    private final OrderService orderService;
    private final PaymentRepository paymentRepository;

    public PaymentService(
            @Lazy StripeClient stripeClient,
            OrderService orderService,
            PaymentRepository paymentRepository) {
        this.stripeClient = stripeClient;
        this.orderService = orderService;
        this.paymentRepository = paymentRepository;
    }

    @Value("${stripe.webhook-secret:}")
    private String stripeWebhookSecret;

    @Value("${app.frontend-url:http://localhost:2000}")
    private String frontendUrl;

    public Map<String, Object> createPayment(String orderId) {
        OrderResponse orderResponse = orderService.getById(orderId);
        if (!PENDING_STATUSES.contains(orderResponse.getOrderStatus())) {
            throw new ConflictException("Payment can only be created for pending orders");
        }

        List<OrderItemResponse> items = orderResponse.getItems();
        if (items == null || items.isEmpty()) {
            throw new IllegalStateException("Order has no items to checkout");
        }

        List<SessionCreateParams.LineItem> lineItems = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        long totalAmountInPaise = 0;

        for (OrderItemResponse item : items) {
            if (item.getProdPrice() == null || item.getProdPrice().signum() <= 0) {
                throw new IllegalStateException("Order item has an invalid product price");
            }
            int quantity = item.getQuantity();
            if (quantity <= 0) {
                throw new IllegalStateException("Order item quantity must be greater than zero");
            }

            BigDecimal unitPrice = normalizeToTwoDecimals(item.getProdPrice());
            BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
            totalAmount = totalAmount.add(subtotal);

            long amountInPaise = unitPrice.movePointRight(2).longValueExact();
            totalAmountInPaise = Math.addExact(
                    totalAmountInPaise,
                    Math.multiplyExact(amountInPaise, (long) quantity));

            SessionCreateParams.LineItem.PriceData.ProductData productData = SessionCreateParams.LineItem.PriceData.ProductData.builder()
                    .setName(item.getProdName())
                    .build();

            SessionCreateParams.LineItem.PriceData priceData = SessionCreateParams.LineItem.PriceData.builder()
                    .setCurrency("inr")
                    .setUnitAmount(amountInPaise)
                    .setProductData(productData)
                    .build();

            SessionCreateParams.LineItem lineItem = SessionCreateParams.LineItem.builder()
                    .setQuantity((long) quantity)
                    .setPriceData(priceData)
                    .build();

            lineItems.add(lineItem);
        }

        BigDecimal normalizedTotal = normalizeToTwoDecimals(totalAmount);
        if (orderResponse.getTotalAmount() == null
                || normalizedTotal.compareTo(orderResponse.getTotalAmount()) != 0) {
            throw new IllegalStateException("Order total mismatch while creating checkout session");
        }

        Optional<Payment> existingPaymentOpt = paymentRepository.findByOrderId(orderId);
        if (existingPaymentOpt.isPresent()
                && "PAID".equalsIgnoreCase(existingPaymentOpt.get().getPaymentStatus())) {
            throw new ConflictException("Payment has already been completed for order: " + orderId);
        }

        SessionCreateParams.Builder paramsBuilder = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(frontendUrl + "/?checkout=success&orderId=" + orderResponse.getOrderId())
                .setCancelUrl(frontendUrl + "/?checkout=cancelled&orderId=" + orderResponse.getOrderId())
                .addAllLineItem(lineItems)
                .putMetadata("orderId", orderResponse.getOrderId());
        if (orderResponse.getCustomerId() != null && !orderResponse.getCustomerId().isBlank()) {
            paramsBuilder.putMetadata("customerId", orderResponse.getCustomerId());
        }
        SessionCreateParams sessionCreateParams = paramsBuilder.build();

        Session session;
        try {
            session = stripeClient.v1().checkout().sessions().create(sessionCreateParams);
        } catch (StripeException ex) {
            throw new IllegalStateException("Failed to create Stripe checkout session", ex);
        }

        String now = Instant.now().toString();
        Payment savedPayment;
        if (existingPaymentOpt.isPresent()) {
            Payment existingPayment = existingPaymentOpt.get();
            existingPayment.setStripeSessionId(session.getId());
            existingPayment.setStripePaymentIntentId(session.getPaymentIntent());
            existingPayment.setAmount(totalAmountInPaise);
            existingPayment.setCurrency("INR");
            existingPayment.setPaymentStatus("PENDING");
            existingPayment.setUpdatedAt(now);
            savedPayment = paymentRepository.update(existingPayment);
        } else {
            Payment payment = Payment.builder()
                    .orderId(orderId)
                    .stripeSessionId(session.getId())
                    .stripePaymentIntentId(session.getPaymentIntent())
                    .amount(totalAmountInPaise)
                    .currency("INR")
                    .paymentStatus("PENDING")
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            savedPayment = paymentRepository.insert(payment);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("orderId", orderId);
        response.put("paymentId", savedPayment.getPaymentId());
        response.put("sessionId", savedPayment.getStripeSessionId());
        response.put("checkoutUrl", session.getUrl());
        response.put("currency", "INR");
        response.put("amount", normalizedTotal);
        return response;
    }

    public OrderResponse confirmPayment(String orderId) {
        OrderResponse orderResponse = orderService.getById(orderId);
        if ("CANCELLED".equalsIgnoreCase(orderResponse.getOrderStatus())) {
            throw new ConflictException("Cannot confirm payment for a cancelled order");
        }
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found for order: " + orderId));

        if ("PAID".equals(payment.getPaymentStatus())) {
            return orderService.fulfillOrder(orderId);
        }

        String sessionId = payment.getStripeSessionId();
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalStateException("Stripe checkout session ID is missing for order: " + orderId);
        }

        Session session = retrieveCheckoutSession(orderId, payment);
        if (session == null) {
            throw new IllegalStateException("Stripe checkout session payload was missing");
        }

        String metadataOrderId = session.getMetadata() == null ? null : session.getMetadata().get("orderId");
        if (metadataOrderId != null && !metadataOrderId.isBlank() && !orderId.equals(metadataOrderId)) {
            throw new IllegalStateException("Stripe session order does not match stored payment");
        }

        if (!"paid".equalsIgnoreCase(session.getPaymentStatus())) {
            throw new ConflictException("Payment has not been completed in Stripe");
        }

        validateSessionAmountAndCurrency(session, payment, false);

        if (session.getPaymentIntent() != null && !session.getPaymentIntent().isBlank()) {
            payment.setStripePaymentIntentId(session.getPaymentIntent());
        }
        payment.setPaymentStatus("PAID");
        payment.setUpdatedAt(Instant.now().toString());
        paymentRepository.update(payment);
        return orderService.fulfillOrder(orderId);
    }

    public String handleWebhook(String payload, String stripeSignature) {
        if (stripeWebhookSecret == null || stripeWebhookSecret.isBlank()) {
            throw new IllegalStateException("STRIPE_WEBHOOK_SECRET is not configured");
        }
        if (stripeSignature == null || stripeSignature.isBlank()) {
            throw new IllegalArgumentException("Missing Stripe signature");
        }

        Event event;
        try {
            event = Webhook.constructEvent(payload, stripeSignature, stripeWebhookSecret);
        } catch (SignatureVerificationException ex) {
            throw new IllegalArgumentException("Invalid Stripe signature", ex);
        }

        String eventId = event.getId();
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("Stripe event is missing an ID");
        }
        if (paymentRepository.isEventProcessed(eventId)) {
            return "duplicate";
        }

        if ("checkout.session.completed".equals(event.getType())) {
            Session session = deserializeSession(event, "checkout session");
            String orderId = requireOrderIdMetadata(session, "checkout session");

            if (!"paid".equalsIgnoreCase(session.getPaymentStatus())) {
                return "ignored";
            }

            Payment payment = findPaymentForSession(session.getId(), orderId)
                    .orElseThrow(() -> new IllegalStateException("Payment not found for Stripe session: " + session.getId()));

            if (!orderId.equals(payment.getOrderId())) {
                throw new IllegalArgumentException("Stripe session order does not match stored payment");
            }
            validateSessionAmountAndCurrency(session, payment, true);

            if (session.getPaymentIntent() != null && !session.getPaymentIntent().isBlank()) {
                payment.setStripePaymentIntentId(session.getPaymentIntent());
            }
            payment.setCurrency(session.getCurrency().toUpperCase());
            payment.setPaymentStatus("PAID");
            payment.setUpdatedAt(Instant.now().toString());
            paymentRepository.update(payment);
            orderService.fulfillOrder(orderId);
            paymentRepository.markEventProcessed(eventId);
            return "ok";
        }

        if ("checkout.session.async_payment_succeeded".equals(event.getType())
                || "checkout.session.async_payment_failed".equals(event.getType())) {
            Session session = deserializeSession(event, "async checkout session");
            String orderId = requireOrderIdMetadata(session, "async checkout session");

            Payment payment = findPaymentForSession(session.getId(), orderId)
                    .orElseThrow(() -> new IllegalStateException("Payment not found for Stripe session: " + session.getId()));

            if (!orderId.equals(payment.getOrderId())) {
                throw new IllegalArgumentException("Stripe session order does not match stored payment");
            }
            if (session.getPaymentIntent() != null && !session.getPaymentIntent().isBlank()) {
                payment.setStripePaymentIntentId(session.getPaymentIntent());
            }
            payment.setUpdatedAt(Instant.now().toString());
            if ("checkout.session.async_payment_succeeded".equals(event.getType())) {
                validateSessionAmountAndCurrency(session, payment, true);
                payment.setPaymentStatus("PAID");
                paymentRepository.update(payment);
                orderService.fulfillOrder(orderId);
            } else {
                payment.setPaymentStatus("FAILED");
                paymentRepository.update(payment);
            }
            paymentRepository.markEventProcessed(eventId);
            return "ok";
        }

        paymentRepository.markEventProcessed(eventId);
        return "ignored";
    }

    /**
     * Retrieves the Stripe Checkout Session by ID, falling back to a metadata search by order ID when
     * the stored session ID was truncated by the datastore column limit.
     */
    private Session retrieveCheckoutSession(String orderId, Payment payment) {
        String storedSessionId = payment.getStripeSessionId();
        try {
            return stripeClient.v1().checkout().sessions().retrieve(storedSessionId);
        } catch (InvalidRequestException ex) {
            if (isMissingResourceException(ex)) {
                Optional<Session> recovered = findCheckoutSessionByOrderId(orderId, storedSessionId, ex);
                if (recovered.isPresent()) {
                    Session resolved = recovered.get();
                    payment.setStripeSessionId(resolved.getId());
                    return resolved;
                }
            }
            throw new IllegalStateException("Failed to verify Stripe checkout session", ex);
        } catch (StripeException ex) {
            throw new IllegalStateException("Failed to verify Stripe checkout session", ex);
        }
    }

    private Optional<Session> findCheckoutSessionByOrderId(
            String orderId,
            String sessionIdPrefix,
            StripeException originalException) {
        Session firstMatch = null;
        String startingAfter = null;

        try {
            for (int pageIndex = 0; pageIndex < MAX_SESSION_LOOKUP_PAGES; pageIndex++) {
                SessionListParams.Builder params = SessionListParams.builder()
                        .setLimit(SESSION_LOOKUP_PAGE_SIZE);
                if (startingAfter != null) {
                    params.setStartingAfter(startingAfter);
                }
                StripeCollection<Session> page = stripeClient.v1().checkout().sessions().list(params.build());
                List<Session> sessions = page == null ? null : page.getData();
                if (sessions == null || sessions.isEmpty()) {
                    break;
                }

                for (Session candidate : sessions) {
                    if (candidate == null || !matchesOrderSession(candidate, orderId, sessionIdPrefix)) {
                        continue;
                    }
                    if ("paid".equalsIgnoreCase(candidate.getPaymentStatus())) {
                        return Optional.of(candidate);
                    }
                    if (firstMatch == null) {
                        firstMatch = candidate;
                    }
                }

                if (!Boolean.TRUE.equals(page.getHasMore())) {
                    break;
                }
                startingAfter = sessions.get(sessions.size() - 1).getId();
                if (startingAfter == null || startingAfter.isBlank()) {
                    break;
                }
            }
        } catch (StripeException listEx) {
            originalException.addSuppressed(listEx);
        }

        return Optional.ofNullable(firstMatch);
    }

    private static boolean matchesOrderSession(Session candidate, String orderId, String sessionIdPrefix) {
        String candidateOrderId = candidate.getMetadata() == null ? null : candidate.getMetadata().get("orderId");
        if (!orderId.equals(candidateOrderId)) {
            return false;
        }
        if (sessionIdPrefix == null || sessionIdPrefix.isBlank()) {
            return true;
        }
        return candidate.getId() != null && candidate.getId().startsWith(sessionIdPrefix);
    }

    private static boolean isMissingResourceException(InvalidRequestException ex) {
        return Integer.valueOf(404).equals(ex.getStatusCode())
                || "resource_missing".equalsIgnoreCase(ex.getCode());
    }

    private Optional<Payment> findPaymentForSession(String sessionId, String orderId) {
        Optional<Payment> bySession = paymentRepository.findByStripeSessionId(sessionId);
        if (bySession.isPresent()) {
            return bySession;
        }
        return paymentRepository.findByOrderId(orderId)
                .filter(p -> p.getStripeSessionId() == null || sessionId.startsWith(p.getStripeSessionId()));
    }

    private static BigDecimal normalizeToTwoDecimals(BigDecimal amount) {
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Amount cannot have more than 2 decimal places", ex);
        }
    }

    private static Session deserializeSession(Event event, String label) {
        try {
            Session session = (Session) event.getDataObjectDeserializer().deserializeUnsafe();
            if (session == null) {
                throw new IllegalStateException("Stripe " + label + " payload was missing");
            }
            return session;
        } catch (EventDataObjectDeserializationException ex) {
            throw new IllegalStateException("Failed to deserialize Stripe " + label + " payload", ex);
        }
    }

    private static String requireOrderIdMetadata(Session session, String label) {
        String orderId = session.getMetadata() == null ? null : session.getMetadata().get("orderId");
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("Stripe " + label + " was missing the orderId metadata");
        }
        return orderId;
    }

    private static void validateSessionAmountAndCurrency(Session session, Payment payment, boolean webhookMode) {
        if (payment.getAmount() == null
                || session.getAmountTotal() == null
                || !payment.getAmount().equals(session.getAmountTotal())) {
            String msg = "Stripe session total does not match the stored payment amount";
            throw webhookMode ? new IllegalArgumentException(msg) : new IllegalStateException(msg);
        }
        if (webhookMode) {
            if (!"inr".equalsIgnoreCase(session.getCurrency())
                    || !"INR".equalsIgnoreCase(payment.getCurrency())) {
                throw new IllegalArgumentException("Stripe session currency does not match the stored payment currency");
            }
        } else if (payment.getCurrency() != null
                && (session.getCurrency() == null
                        || !payment.getCurrency().equalsIgnoreCase(session.getCurrency()))) {
            throw new IllegalStateException("Stripe session currency does not match the stored payment currency");
        }
    }

}
