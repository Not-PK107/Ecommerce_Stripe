package com.example.ecommerce;

import com.example.ecommerce.controller.PaymentController;
import com.example.ecommerce.dto.OrderItemResponse;
import com.example.ecommerce.dto.OrderResponse;
import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.GlobalExceptionHandler;
import com.example.ecommerce.model.Payment;
import com.example.ecommerce.repository.PaymentRepository;
import com.example.ecommerce.service.OrderService;
import com.example.ecommerce.service.PaymentService;
import com.stripe.Stripe;
import com.stripe.StripeClient;
import com.stripe.exception.ApiException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.model.StripeCollection;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionListParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentServiceAndControllerTest {

    private StripeClient stripeClient;
    private OrderService orderService;
    private PaymentRepository paymentRepository;
    private PaymentService paymentService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        stripeClient = mock(StripeClient.class, RETURNS_DEEP_STUBS);
        orderService = mock(OrderService.class);
        paymentRepository = mock(PaymentRepository.class);
        paymentService = new PaymentService(stripeClient, orderService, paymentRepository);
        ReflectionTestUtils.setField(paymentService, "stripeWebhookSecret", "whsec_test_secret");
        ReflectionTestUtils.setField(paymentService, "frontendUrl", "http://localhost:2000");

        mockMvc = MockMvcBuilders.standaloneSetup(new PaymentController(paymentService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void createPayment_CreatesStripeSessionAndStoresPayment() throws Exception {
        OrderResponse order = OrderResponse.builder()
                .orderId("5001")
                .customerId("cust-1")
                .totalAmount(new BigDecimal("199.00"))
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(OrderItemResponse.builder()
                        .productId("prod-1")
                        .prodName("Mouse")
                        .prodPrice(new BigDecimal("199.00"))
                        .quantity(1)
                        .subtotal(new BigDecimal("199.00"))
                        .build()))
                .build();
        when(orderService.getById("5001")).thenReturn(order);

        Session mockSession = mock(Session.class);
        when(mockSession.getId()).thenReturn("cs_test_session_1");
        when(mockSession.getPaymentIntent()).thenReturn("pi_test_1");
        when(mockSession.getUrl()).thenReturn("https://checkout.stripe.com/pay/cs_test_session_1");
        when(stripeClient.v1().checkout().sessions().create(any(SessionCreateParams.class)))
                .thenReturn(mockSession);

        when(paymentRepository.insert(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            p.setPaymentId("7001");
            return p;
        });

        mockMvc.perform(post("/api/payments/checkout/5001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("5001"))
                .andExpect(jsonPath("$.paymentId").value("7001"))
                .andExpect(jsonPath("$.sessionId").value("cs_test_session_1"))
                .andExpect(jsonPath("$.checkoutUrl").value("https://checkout.stripe.com/pay/cs_test_session_1"))
                .andExpect(jsonPath("$.currency").value("INR"));
    }

    @Test
    void confirmPayment_UpdatesPaymentStatusAndFulfillsOrder() throws Exception {
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId("cs_test_session_1")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        when(orderService.getById("5001")).thenReturn(OrderResponse.builder()
                .orderId("5001")
                .orderStatus("PENDING_PAYMENT")
                .build());
        when(paymentRepository.findByOrderId("5001")).thenReturn(Optional.of(pending));

        Session paidSession = mock(Session.class);
        when(paidSession.getPaymentStatus()).thenReturn("paid");
        when(paidSession.getPaymentIntent()).thenReturn("pi_test_99");
        when(paidSession.getAmountTotal()).thenReturn(19900L);
        when(paidSession.getCurrency()).thenReturn("inr");
        when(paidSession.getMetadata()).thenReturn(Map.of("orderId", "5001"));
        when(stripeClient.v1().checkout().sessions().retrieve("cs_test_session_1"))
                .thenReturn(paidSession);

        when(orderService.fulfillOrder("5001")).thenReturn(OrderResponse.builder()
                .orderId("5001")
                .orderStatus("PAID")
                .build());

        mockMvc.perform(post("/api/payments/confirm/5001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("5001"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        verify(paymentRepository).update(argThat(p ->
                "PAID".equals(p.getPaymentStatus()) && "pi_test_99".equals(p.getStripePaymentIntentId())));
        verify(orderService).fulfillOrder("5001");
    }

    @Test
    void confirmPayment_WhenStripeSessionUnpaid_ReturnsConflictAndDoesNotFulfillOrder() throws Exception {
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId("cs_test_session_unpaid")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        when(orderService.getById("5001")).thenReturn(OrderResponse.builder()
                .orderId("5001")
                .orderStatus("PENDING_PAYMENT")
                .build());
        when(paymentRepository.findByOrderId("5001")).thenReturn(Optional.of(pending));

        Session unpaidSession = mock(Session.class);
        when(unpaidSession.getPaymentStatus()).thenReturn("unpaid");
        when(unpaidSession.getMetadata()).thenReturn(Map.of("orderId", "5001"));
        when(stripeClient.v1().checkout().sessions().retrieve("cs_test_session_unpaid"))
                .thenReturn(unpaidSession);

        mockMvc.perform(post("/api/payments/confirm/5001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Payment has not been completed in Stripe"));

        verify(paymentRepository, never()).update(any(Payment.class));
        verify(orderService, never()).fulfillOrder("5001");
    }

    @Test
    void confirmPayment_WhenStoredSessionIdWasTruncated_RecoversViaOrderMetadataAndFulfillsOrder() throws Exception {
        String truncatedSessionId = "cs_test_a06W0jBCyglU";
        String fullSessionId = "cs_test_a06W0jBCyglUt2NdwaFZCPJbINSITc6vaXVSlJiv4g9whng0YGB2ckTcYn";
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId(truncatedSessionId)
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        when(orderService.getById("5001")).thenReturn(OrderResponse.builder()
                .orderId("5001")
                .orderStatus("PENDING_PAYMENT")
                .build());
        when(paymentRepository.findByOrderId("5001")).thenReturn(Optional.of(pending));
        when(stripeClient.v1().checkout().sessions().retrieve(truncatedSessionId))
                .thenThrow(new InvalidRequestException(
                        "No such checkout.session: " + truncatedSessionId,
                        null,
                        "req_123",
                        "resource_missing",
                        404,
                        null));

        Session paidSession = mock(Session.class);
        when(paidSession.getId()).thenReturn(fullSessionId);
        when(paidSession.getPaymentStatus()).thenReturn("paid");
        when(paidSession.getPaymentIntent()).thenReturn("pi_test_99");
        when(paidSession.getAmountTotal()).thenReturn(19900L);
        when(paidSession.getCurrency()).thenReturn("inr");
        when(paidSession.getMetadata()).thenReturn(Map.of("orderId", "5001"));

        StripeCollection<Session> collection = new StripeCollection<>();
        collection.setData(List.of(paidSession));
        collection.setHasMore(false);
        when(stripeClient.v1().checkout().sessions().list(any(SessionListParams.class)))
                .thenReturn(collection);
        when(orderService.fulfillOrder("5001")).thenReturn(OrderResponse.builder()
                .orderId("5001")
                .orderStatus("PAID")
                .build());

        mockMvc.perform(post("/api/payments/confirm/5001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("5001"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        verify(paymentRepository).update(argThat(p ->
                "PAID".equals(p.getPaymentStatus())
                        && fullSessionId.equals(p.getStripeSessionId())
                        && "pi_test_99".equals(p.getStripePaymentIntentId())));
        verify(orderService).fulfillOrder("5001");
    }

    @Test
    void webhook_WhenMissingOrInvalidSignature_ReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/payments/webhook")
                        .content("{\"id\":\"evt_1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Missing Stripe signature"));

        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", "t=123,v1=invalidsig")
                        .content("{\"id\":\"evt_1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Invalid Stripe signature"));
    }

    @Test
    void handleWebhook_WhenSecretBlank_ThrowsIllegalStateException() {
        ReflectionTestUtils.setField(paymentService, "stripeWebhookSecret", "");
        assertThrows(IllegalStateException.class,
                () -> paymentService.handleWebhook("{}", "t=1,v1=sig"));
    }

    @Test
    void webhook_WithValidSignedCheckoutCompletedEvent_FulfillsOrderAndMarksIdempotent() throws Exception {
        String payload = """
                {
                  "id": "evt_signed_1",
                  "object": "event",
                  "api_version": "%s",
                  "type": "checkout.session.completed",
                  "data": {
                    "object": {
                      "id": "cs_test_session_1",
                      "object": "checkout.session",
                      "amount_total": 19900,
                      "currency": "inr",
                      "payment_intent": "pi_test_99",
                      "payment_status": "paid",
                      "metadata": {
                        "orderId": "5001"
                      }
                    }
                  }
                }
                """.formatted(Stripe.API_VERSION);

        String signature = signStripePayload(payload, "whsec_test_secret");
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId("cs_test_session_1")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();

        when(paymentRepository.isEventProcessed("evt_signed_1")).thenReturn(false).thenReturn(true);
        when(paymentRepository.findByStripeSessionId("cs_test_session_1")).thenReturn(Optional.of(pending));

        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signature)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));

        verify(paymentRepository).update(argThat(p ->
                "PAID".equals(p.getPaymentStatus()) && "pi_test_99".equals(p.getStripePaymentIntentId())));
        verify(orderService).fulfillOrder("5001");
        verify(paymentRepository).markEventProcessed("evt_signed_1");

        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signature)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(content().string("duplicate"));
    }

    @Test
    void webhook_WhenStoredSessionIdWasTruncated_FallsBackToOrderIdLookup() throws Exception {
        String truncatedSessionId = "cs_test_session_1";
        String fullSessionId = "cs_test_session_1_full_suffix_that_was_truncated";
        String payload = """
                {
                  "id": "evt_signed_trunc_1",
                  "object": "event",
                  "api_version": "%s",
                  "type": "checkout.session.completed",
                  "data": {
                    "object": {
                      "id": "%s",
                      "object": "checkout.session",
                      "amount_total": 19900,
                      "currency": "inr",
                      "payment_intent": "pi_test_99",
                      "payment_status": "paid",
                      "metadata": {
                        "orderId": "5001"
                      }
                    }
                  }
                }
                """.formatted(Stripe.API_VERSION, fullSessionId);

        String signature = signStripePayload(payload, "whsec_test_secret");
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId(truncatedSessionId)
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();

        when(paymentRepository.isEventProcessed("evt_signed_trunc_1")).thenReturn(false);
        when(paymentRepository.findByStripeSessionId(fullSessionId)).thenReturn(Optional.empty());
        when(paymentRepository.findByOrderId("5001")).thenReturn(Optional.of(pending));

        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signature)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));

        verify(paymentRepository).update(argThat(p ->
                "PAID".equals(p.getPaymentStatus()) && "pi_test_99".equals(p.getStripePaymentIntentId())));
        verify(orderService).fulfillOrder("5001");
    }

    @Test
    void createPayment_HandlesInvalidStatePrecisionRetryAndAlreadyPaid() throws Exception {
        when(orderService.getById("paid-order")).thenReturn(OrderResponse.builder()
                .orderId("paid-order").orderStatus("PAID").build());
        mockMvc.perform(post("/api/payments/checkout/paid-order"))
                .andExpect(status().isConflict());

        when(orderService.getById("empty-order")).thenReturn(OrderResponse.builder()
                .orderId("empty-order").orderStatus("PENDING_PAYMENT").items(List.of()).build());
        assertThrows(IllegalStateException.class, () -> paymentService.createPayment("empty-order"));

        OrderResponse badScaleOrder = OrderResponse.builder()
                .orderId("bad-scale")
                .customerId("cust-1")
                .totalAmount(new BigDecimal("10.999"))
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(OrderItemResponse.builder()
                        .productId("p-1").prodName("Item").prodPrice(new BigDecimal("10.999")).quantity(1).build()))
                .build();
        when(orderService.getById("bad-scale")).thenReturn(badScaleOrder);
        assertThrows(IllegalArgumentException.class, () -> paymentService.createPayment("bad-scale"));

        OrderResponse pendingOrder = OrderResponse.builder()
                .orderId("5002")
                .customerId("cust-1")
                .totalAmount(new BigDecimal("199.00"))
                .orderStatus("PENDING_PAYMENT")
                .items(List.of(OrderItemResponse.builder()
                        .productId("p-1").prodName("Mouse").prodPrice(new BigDecimal("199.00")).quantity(1).build()))
                .build();
        when(orderService.getById("5002")).thenReturn(pendingOrder);

        Payment alreadyPaid = Payment.builder().paymentId("7002").orderId("5002").paymentStatus("PAID").build();
        when(paymentRepository.findByOrderId("5002")).thenReturn(Optional.of(alreadyPaid));
        assertThrows(ConflictException.class, () -> paymentService.createPayment("5002"));

        Payment existingPending = Payment.builder()
                .paymentId("7002").orderId("5002").stripeSessionId("cs_old").paymentStatus("PENDING").build();
        when(paymentRepository.findByOrderId("5002")).thenReturn(Optional.of(existingPending));
        Session newSession = mock(Session.class);
        when(newSession.getId()).thenReturn("cs_new");
        when(newSession.getUrl()).thenReturn("https://checkout.stripe.com/pay/cs_new");
        when(stripeClient.v1().checkout().sessions().create(any(SessionCreateParams.class)))
                .thenReturn(newSession);
        when(paymentRepository.update(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> response = paymentService.createPayment("5002");
        assertEquals("cs_new", response.get("sessionId"));
        verify(paymentRepository, never()).insert(any(Payment.class));
        verify(paymentRepository).update(argThat(p -> "cs_new".equals(p.getStripeSessionId())));
    }

    @Test
    void confirmPayment_RejectsCancelledMissingPaymentAndMismatchesAndRecoversMultiPage() throws Exception {
        when(orderService.getById("cancelled")).thenReturn(OrderResponse.builder()
                .orderId("cancelled").orderStatus("CANCELLED").build());
        mockMvc.perform(post("/api/payments/confirm/cancelled"))
                .andExpect(status().isConflict());

        when(orderService.getById("no-pay")).thenReturn(OrderResponse.builder()
                .orderId("no-pay").orderStatus("PENDING_PAYMENT").build());
        when(paymentRepository.findByOrderId("no-pay")).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/payments/confirm/no-pay"))
                .andExpect(status().isNotFound());

        when(orderService.getById("already-paid")).thenReturn(OrderResponse.builder()
                .orderId("already-paid").orderStatus("PENDING_PAYMENT").build());
        when(paymentRepository.findByOrderId("already-paid")).thenReturn(Optional.of(
                Payment.builder().paymentId("7003").orderId("already-paid").paymentStatus("PAID").build()));
        when(orderService.fulfillOrder("already-paid")).thenReturn(
                OrderResponse.builder().orderId("already-paid").orderStatus("PAID").build());
        mockMvc.perform(post("/api/payments/confirm/already-paid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("PAID"));
        verify(stripeClient.v1().checkout().sessions(), never()).retrieve("already-paid");

        Payment pending = Payment.builder()
                .paymentId("7004")
                .orderId("5004")
                .stripeSessionId("cs_trunc")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        when(orderService.getById("5004")).thenReturn(OrderResponse.builder()
                .orderId("5004").orderStatus("PENDING_PAYMENT").build());
        when(paymentRepository.findByOrderId("5004")).thenReturn(Optional.of(pending));

        Session wrongAmountSession = mock(Session.class);
        when(wrongAmountSession.getPaymentStatus()).thenReturn("paid");
        when(wrongAmountSession.getAmountTotal()).thenReturn(null);
        when(wrongAmountSession.getCurrency()).thenReturn("inr");
        when(wrongAmountSession.getMetadata()).thenReturn(Map.of("orderId", "5004"));
        when(stripeClient.v1().checkout().sessions().retrieve("cs_trunc")).thenReturn(wrongAmountSession);
        assertThrows(IllegalStateException.class, () -> paymentService.confirmPayment("5004"));

        // Multi-page recovery test
        when(stripeClient.v1().checkout().sessions().retrieve("cs_trunc"))
                .thenThrow(new InvalidRequestException("Missing", null, "req_1", "resource_missing", 404, null));

        Session page1Item = mock(Session.class);
        when(page1Item.getId()).thenReturn("cs_other");
        when(page1Item.getMetadata()).thenReturn(Map.of("orderId", "other-order"));
        StripeCollection<Session> page1 = new StripeCollection<>();
        page1.setData(List.of(page1Item));
        page1.setHasMore(true);

        Session page2Paid = mock(Session.class);
        when(page2Paid.getId()).thenReturn("cs_trunc_full");
        when(page2Paid.getPaymentStatus()).thenReturn("paid");
        when(page2Paid.getAmountTotal()).thenReturn(19900L);
        when(page2Paid.getCurrency()).thenReturn("inr");
        when(page2Paid.getPaymentIntent()).thenReturn("pi_page2");
        when(page2Paid.getMetadata()).thenReturn(Map.of("orderId", "5004"));
        StripeCollection<Session> page2 = new StripeCollection<>();
        page2.setData(List.of(page2Paid));
        page2.setHasMore(false);

        when(stripeClient.v1().checkout().sessions().list(any(SessionListParams.class)))
                .thenReturn(page1)
                .thenReturn(page2);
        when(orderService.fulfillOrder("5004"))
                .thenReturn(OrderResponse.builder().orderId("5004").orderStatus("PAID").build());

        OrderResponse recovered = paymentService.confirmPayment("5004");
        assertEquals("PAID", recovered.getOrderStatus());
        verify(paymentRepository).update(argThat(p -> "cs_trunc_full".equals(p.getStripeSessionId())));

        // Non-404 Stripe error should fail directly
        pending.setPaymentStatus("PENDING");
        pending.setStripeSessionId("cs_api_err");
        when(stripeClient.v1().checkout().sessions().retrieve("cs_api_err"))
                .thenThrow(new ApiException("Stripe down", "req_2", "api_error", 500, null));
        assertThrows(IllegalStateException.class, () -> paymentService.confirmPayment("5004"));
    }

    @Test
    void webhook_HandlesUnpaidAsyncEventsAndUnknownTypes() throws Exception {
        String unpaidPayload = """
                {
                  "id": "evt_unpaid_1",
                  "object": "event",
                  "api_version": "%s",
                  "type": "checkout.session.completed",
                  "data": {
                    "object": {
                      "id": "cs_async_1",
                      "object": "checkout.session",
                      "amount_total": 19900,
                      "currency": "inr",
                      "payment_status": "unpaid",
                      "metadata": { "orderId": "5001" }
                    }
                  }
                }
                """.formatted(Stripe.API_VERSION);
        when(paymentRepository.isEventProcessed("evt_unpaid_1")).thenReturn(false);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signStripePayload(unpaidPayload, "whsec_test_secret"))
                        .content(unpaidPayload))
                .andExpect(status().isOk())
                .andExpect(content().string("ignored"));
        verify(paymentRepository, never()).markEventProcessed("evt_unpaid_1");

        String asyncBadAmountPayload = """
                {
                  "id": "evt_async_bad_amt",
                  "object": "event",
                  "api_version": "%s",
                  "type": "checkout.session.async_payment_succeeded",
                  "data": {
                    "object": {
                      "id": "cs_async_1",
                      "object": "checkout.session",
                      "amount_total": 100,
                      "currency": "inr",
                      "payment_intent": "pi_async_1",
                      "metadata": { "orderId": "5001" }
                    }
                  }
                }
                """.formatted(Stripe.API_VERSION);
        Payment pending = Payment.builder()
                .paymentId("7001")
                .orderId("5001")
                .stripeSessionId("cs_async_1")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        when(paymentRepository.isEventProcessed("evt_async_bad_amt")).thenReturn(false);
        when(paymentRepository.findByStripeSessionId("cs_async_1")).thenReturn(Optional.of(pending));
        String badAmtSig = signStripePayload(asyncBadAmountPayload, "whsec_test_secret");
        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", badAmtSig)
                        .content(asyncBadAmountPayload))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Stripe session total does not match the stored payment amount"));
        verify(orderService, never()).fulfillOrder("5001");

        String asyncSucceededPayload = asyncBadAmountPayload
                .replace("evt_async_bad_amt", "evt_async_ok")
                .replace("\"amount_total\": 100", "\"amount_total\": 19900");
        when(paymentRepository.isEventProcessed("evt_async_ok")).thenReturn(false);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signStripePayload(asyncSucceededPayload, "whsec_test_secret"))
                        .content(asyncSucceededPayload))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));
        verify(orderService).fulfillOrder("5001");
        verify(paymentRepository).markEventProcessed("evt_async_ok");

        Payment pendingForFail = Payment.builder()
                .paymentId("7002")
                .orderId("5001")
                .stripeSessionId("cs_async_fail")
                .amount(19900L)
                .currency("INR")
                .paymentStatus("PENDING")
                .build();
        String asyncFailedPayload = """
                {
                  "id": "evt_async_fail",
                  "object": "event",
                  "api_version": "%s",
                  "type": "checkout.session.async_payment_failed",
                  "data": {
                    "object": {
                      "id": "cs_async_fail",
                      "object": "checkout.session",
                      "metadata": { "orderId": "5001" }
                    }
                  }
                }
                """.formatted(Stripe.API_VERSION);
        when(paymentRepository.isEventProcessed("evt_async_fail")).thenReturn(false);
        when(paymentRepository.findByStripeSessionId("cs_async_fail")).thenReturn(Optional.of(pendingForFail));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signStripePayload(asyncFailedPayload, "whsec_test_secret"))
                        .content(asyncFailedPayload))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));
        verify(paymentRepository).update(argThat(p ->
                "7002".equals(p.getPaymentId()) && "FAILED".equals(p.getPaymentStatus())));
        verify(paymentRepository).markEventProcessed("evt_async_fail");

        String unknownPayload = """
                {
                  "id": "evt_other_1",
                  "object": "event",
                  "api_version": "%s",
                  "type": "payment_intent.created",
                  "data": { "object": { "id": "pi_1", "object": "payment_intent" } }
                }
                """.formatted(Stripe.API_VERSION);
        when(paymentRepository.isEventProcessed("evt_other_1")).thenReturn(false);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("Stripe-Signature", signStripePayload(unknownPayload, "whsec_test_secret"))
                        .content(unknownPayload))
                .andExpect(status().isOk())
                .andExpect(content().string("ignored"));
        verify(paymentRepository).markEventProcessed("evt_other_1");
    }

    private static String signStripePayload(String payload, String secret) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        String signedPayload = timestamp + "." + payload;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(hash);
    }
}
