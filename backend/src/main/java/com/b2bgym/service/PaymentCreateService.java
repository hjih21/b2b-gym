package com.b2bgym.service;

import com.b2bgym.dto.payment.PaymentCreateRequest;
import com.b2bgym.dto.payment.PaymentCreateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 결제 생성 + 멱등성 (설계 1~4번)
 *  1. 같은 키로 이미 만든 결제가 있나? -> 있으면 그 결과를 그대로 돌려줌
 *  2. 없으면 새로 만듦
 *  3. 두 요청이 동시에 2번까지 왔으면 UK가 늦은 쪽 INSERT를 거부
 *     -> 예외를 "트랜잭션 밖(여기)"에서 잡고, 새 트랜잭션으로 먼저 온 요청의 결과를 다시 조회해서 돌려줌
 *
 * 여기에 @Transactional을 붙이지 않는 이유
 *  - UK 위반이 난 트랜잭션은 롤백 전용이 돼서 그 안에서 다시 조회할 수 없음
 *  - 그래서 생성(create)과 재조회(findExisting)를 각자 다른 트랜잭션으로 부름
 */
@Service
@RequiredArgsConstructor
public class PaymentCreateService {

    private final PaymentCreateTxService txService;

    public PaymentCreateResponse create(Long memberId, String idempotencyKey, PaymentCreateRequest request) {
        return txService.findExisting(memberId, idempotencyKey, request)
                .orElseGet(() -> createOrReturnWinner(memberId, idempotencyKey, request));
    }

    private PaymentCreateResponse createOrReturnWinner(Long memberId, String idempotencyKey, PaymentCreateRequest request) {
        try {
            return txService.create(memberId, idempotencyKey, request);
        } catch (DataIntegrityViolationException e) {
            // 같은 키의 다른 요청이 먼저 INSERT -> 그 결과를 돌려줌 (설계 4번)
            return txService.findExisting(memberId, idempotencyKey, request)
                    .orElseThrow(() -> e); // 다른 UK(orderId 등) 위반이면 그대로 던짐 -> 409 DATA_CONFLICT
        }
    }
}
