package com.b2bgym.service;

import com.b2bgym.domain.member.Member;
import com.b2bgym.domain.membership.MembershipProduct;
import com.b2bgym.domain.payment.Payment;
import com.b2bgym.dto.payment.PaymentCreateRequest;
import com.b2bgym.dto.payment.PaymentCreateResponse;
import com.b2bgym.exception.BusinessException;
import com.b2bgym.exception.ErrorCode;
import com.b2bgym.repository.MemberRepository;
import com.b2bgym.repository.MembershipProductRepository;
import com.b2bgym.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * 결제 생성의 트랜잭션 구간 (PaymentCreateService가 다른 클래스로 호출 -> 프록시를 거침)
 *  - findExisting: 같은 키로 만든 결제가 있으면 그 결과를 돌려줌 (설계 1·3번)
 *  - create: 새 결제(READY)를 INSERT. 같은 키가 동시에 들어오면 idempotency_key UK가 두 번째를 거부 (설계 4번)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentCreateTxService {

    private final PaymentRepository paymentRepository;
    private final MemberRepository memberRepository;
    private final MembershipProductRepository productRepository;

    /**
     * 같은 키로 이미 만든 결제가 있으면 그 응답을 다시 만들어 줌
     *  - 내용이 다르면(다른 회원, 다른 상품) 키를 잘못 재사용한 것 -> 422 IDEMPOTENCY_KEY_REUSED (설계 3번)
     *  - 응답을 트랜잭션 안에서 만드는 이유: product 이름(LAZY)을 읽어야 해서
     */
    public Optional<PaymentCreateResponse> findExisting(Long memberId, String idempotencyKey, PaymentCreateRequest request) {
        return paymentRepository.findByIdempotencyKey(idempotencyKey)
                .map(payment -> {
                    boolean sameRequest = payment.getMember().getId().equals(memberId)
                            && payment.getProduct().getId().equals(request.productId());
                    if (!sameRequest) {
                        throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
                    }
                    return PaymentCreateResponse.from(payment);
                });
    }

    @Transactional
    public PaymentCreateResponse create(Long memberId, String idempotencyKey, PaymentCreateRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        MembershipProduct product = productRepository.findById(request.productId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_FOUND));
        if (!product.isOnSale(LocalDate.now())) {
            throw new BusinessException(ErrorCode.PRODUCT_NOT_ON_SALE);
        }
        // TODO 2-6: 체험 PT 1회권이면 회원당 트레이너별 1번 검사

        Payment payment = Payment.createPayment(member, product, newOrderId(), idempotencyKey);
        // saveAndFlush: INSERT를 지금 바로 실행 -> UK 위반이 커밋 시점이 아니라 여기서 DataIntegrityViolationException으로 터짐
        paymentRepository.saveAndFlush(payment);
        return PaymentCreateResponse.from(payment);
    }

    // 토스 orderId 규칙: 영문·숫자·-·_ 6~64자
    private String newOrderId() {
        return "order_" + UUID.randomUUID().toString().replace("-", "");
    }
}
