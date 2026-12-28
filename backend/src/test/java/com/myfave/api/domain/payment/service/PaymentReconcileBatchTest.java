package com.myfave.api.domain.payment.service;

import com.myfave.api.domain.payment.provider.PaymentProvider;
import com.myfave.api.domain.payment.provider.PaymentProvider.PortOnePaymentInfo;
import com.myfave.api.domain.payment.service.PaymentService.ReconcileTarget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.LongStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentReconcileBatchTest {

    @InjectMocks private PaymentService paymentService;
    @Mock private PaymentProvider paymentProvider;
    @Mock private PaymentService self;

    // 정리해도 PENDING으로 남는 결제 501건 — DB 조회와 같은 규칙(afterId 초과, ID순, limit개)으로 돌려준다
    @BeforeEach
    void setUp() {
        given(self.findPendingReconcileTargets(any(), anyLong(), anyInt())).willAnswer(call -> {
            long afterId = call.getArgument(1);
            int limit = call.getArgument(2);
            return LongStream.rangeClosed(afterId + 1, 501).limit(limit)
                    .mapToObj(id -> new ReconcileTarget(id, "idem-" + id, 5000)).toList();
        });
    }

    @Test
    @Timeout(10)
    @DisplayName("금액 불일치로 계속 PENDING이어도 결제마다 한 번씩만 조회하고 끝난다")
    void reconcile_mismatchedPayments_visitsEachOnce() {
        given(paymentProvider.getPaymentInfo(anyString()))
                .willReturn(new PortOnePaymentInfo("tx", "PAID", 9999, null, null));

        paymentService.reconcile();

        verify(paymentProvider, times(501)).getPaymentInfo(anyString());
        verify(paymentProvider).getPaymentInfo("idem-501");
    }

    @Test
    @Timeout(10)
    @DisplayName("PG 조회가 계속 실패해도 다음 결제로 넘어가 끝까지 처리한다")
    void reconcile_providerFailures_stillVisitsEachOnce() {
        given(paymentProvider.getPaymentInfo(anyString())).willThrow(new RuntimeException("PG 장애"));

        paymentService.reconcile();

        verify(paymentProvider, times(501)).getPaymentInfo(anyString());
    }
}
