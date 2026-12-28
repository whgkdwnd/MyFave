package com.myfave.api.domain.payment.service;

import com.myfave.api.domain.order.entity.Order;
import com.myfave.api.domain.order.entity.OrderType;
import com.myfave.api.domain.order.repository.OrderRepository;
import com.myfave.api.domain.payment.entity.Payment;
import com.myfave.api.domain.payment.provider.PaymentProvider;
import com.myfave.api.domain.payment.provider.PaymentProvider.PortOnePaymentInfo;
import com.myfave.api.domain.payment.repository.PaymentRepository;
import com.myfave.api.domain.user.entity.User;
import com.myfave.api.domain.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * 정리 작업의 결과가 실제로 커밋되는지 검증한다.
 * 테스트에 @Transactional을 붙이면 운영과 트랜잭션 경계가 달라져 결함을 가리므로, 직접 커밋하고 직접 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
class PaymentReconcilePersistenceTest {

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private PaymentProvider paymentProvider;

    private final long seq = System.nanoTime() % 1_000_000_000L;
    private User user;
    private final List<Payment> payments = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Payment p : payments) {
            jdbc.update("DELETE FROM payment_attempts WHERE payment_id = ?", p.getPaymentId());
            jdbc.update("UPDATE orders SET final_payment_id = NULL WHERE final_payment_id = ?", p.getPaymentId());
            jdbc.update("DELETE FROM payments WHERE payment_id = ?", p.getPaymentId());
        }
        if (user != null) {
            jdbc.update("DELETE FROM orders WHERE user_id = ?", user.getUserId());
            jdbc.update("DELETE FROM users WHERE user_id = ?", user.getUserId());
        }
    }

    @Test
    @DisplayName("PG에서 결제된 건은 COMPLETED로, 실패한 건은 FAILED로 저장되고 서로 영향을 주지 않는다")
    void reconcile_persistsEachResultIndependently() {
        user = userRepository.save(User.builder().email("rp" + seq + "@test.com").password("x").name("정리")
                .nickname("r" + seq).phone("r" + seq).build());
        Payment paid = stalePending("paid");
        Payment failed = stalePending("failed");
        Payment paidLater = stalePending("paid-later");
        given(paymentProvider.getPaymentInfo(paid.getIdempotencyKey())).willReturn(info("PAID"));
        given(paymentProvider.getPaymentInfo(failed.getIdempotencyKey())).willReturn(info("FAILED"));
        given(paymentProvider.getPaymentInfo(paidLater.getIdempotencyKey())).willReturn(info("PAID"));

        paymentService.reconcile();

        assertThat(List.of(status(paid), status(failed), status(paidLater)))
                .containsExactly("COMPLETED", "FAILED", "COMPLETED");
        assertThat(jdbc.queryForObject("SELECT o.order_status FROM orders o WHERE o.final_payment_id = ?",
                String.class, paid.getPaymentId())).isEqualTo("PAID");
    }

    private String status(Payment p) {
        return jdbc.queryForObject("SELECT payment_status FROM payments WHERE payment_id = ?", String.class, p.getPaymentId());
    }

    private PortOnePaymentInfo info(String status) {
        return new PortOnePaymentInfo("tx-" + seq, status, 13_000, "https://receipt.test", ZonedDateTime.now());
    }

    private Payment stalePending(String key) {
        Order order = orderRepository.save(Order.builder().user(user)
                .orderNumber("R" + seq + "-" + key).orderType(OrderType.DIRECT).build());
        Payment payment = paymentRepository.save(Payment.builder().order(order).idempotencyKey("rp-" + seq + "-" + key)
                .pgProvider("portone").totalProductPrice(10_000).deliveryFee(3_000).discountPrice(0)
                .totalPaymentPrice(13_000).build());
        payments.add(payment);
        jdbc.update("UPDATE payments SET created_at = now() - interval '1 hour' WHERE payment_id = ?", payment.getPaymentId());
        return payment;
    }
}
