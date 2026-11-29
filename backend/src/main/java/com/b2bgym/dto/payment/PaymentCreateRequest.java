package com.b2bgym.dto.payment;

import jakarta.validation.constraints.NotNull;

/**
 * 결제 생성 요청 (POST /api/v1/payments, 헤더 Idempotency-Key 필수)
 *  - 금액은 받지 않음: 서버가 상품 가격으로 정함 (클라이언트 값은 믿지 않음)
 */
public record PaymentCreateRequest(
        @NotNull(message = "상품을 선택해 주세요.") Long productId
) {
}
