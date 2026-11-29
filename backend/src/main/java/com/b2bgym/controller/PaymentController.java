package com.b2bgym.controller;

import com.b2bgym.config.security.LoginUser;
import com.b2bgym.dto.payment.PaymentCreateRequest;
import com.b2bgym.dto.payment.PaymentCreateResponse;
import com.b2bgym.service.PaymentCreateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 결제 API (2-2, 회원만 -> SecurityConfig)
 *  - 생성: Idempotency-Key 헤더 필수. 없으면 400 (MissingRequestHeaderException -> INVALID_INPUT)
 *  - 같은 키로 다시 보내면 처음 만든 결제를 그대로 201로 돌려줌 (재시도해도 결과가 같음)
 *  - 승인(POST /confirm)은 실제 토스 연동 후에 추가
 */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentCreateService paymentCreateService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentCreateResponse create(@AuthenticationPrincipal LoginUser loginUser,
                                        @RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @Valid @RequestBody PaymentCreateRequest request) {
        return paymentCreateService.create(loginUser.id(), idempotencyKey, request);
    }
}
