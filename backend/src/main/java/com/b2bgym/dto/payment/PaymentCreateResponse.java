package com.b2bgym.dto.payment;

import com.b2bgym.domain.payment.Payment;
import com.b2bgym.domain.payment.PaymentStatus;

/**
 * 결제 생성 응답 -> 프론트는 orderId·amount로 토스 결제창을 띄움
 *  - 같은 키로 다시 요청해도 Payment 행으로 똑같은 응답을 다시 만들어 줌 (설계 1번: 저장된 결과를 돌려줌)
 */
public record PaymentCreateResponse(
        Long paymentId,
        String orderId,
        int amount,
        String productName,
        PaymentStatus status
) {
    public static PaymentCreateResponse from(Payment payment) {
        return new PaymentCreateResponse(
                payment.getId(),
                payment.getOrderId(),
                payment.getAmount(),
                payment.getProduct().getName(),
                payment.getStatus());
    }
}
