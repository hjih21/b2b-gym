package com.b2bgym.service;

import com.b2bgym.TestcontainersConfiguration;
import com.b2bgym.domain.gym.Gym;
import com.b2bgym.domain.member.Member;
import com.b2bgym.domain.membership.MembershipProduct;
import com.b2bgym.dto.payment.PaymentCreateRequest;
import com.b2bgym.dto.payment.PaymentCreateResponse;
import com.b2bgym.repository.GymRepository;
import com.b2bgym.repository.MemberRepository;
import com.b2bgym.repository.MembershipProductRepository;
import com.b2bgym.repository.PaymentRepository;
import com.b2bgym.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2-2 설계 4번: 같은 Idempotency-Key로 결제 생성 요청 2개가 동시에 오면
 *  - 기대: Payment는 1개만 생기고, 두 요청 모두 성공하며, 같은 결제를 돌려받는다
 *
 * @Transactional 없음: 두 쓰레드가 각자 커밋해야 동시 INSERT가 재현됨 -> 정리는 @AfterEach
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentCreateConcurrencyTest {

    @Autowired PaymentCreateService paymentCreateService;
    @Autowired GymRepository gymRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired MembershipProductRepository productRepository;
    @Autowired PaymentRepository paymentRepository;

    Member member;
    MembershipProduct product;

    @BeforeEach
    void setUp() {
        Gym gym = gymRepository.save(TestFixtures.gym());
        member = memberRepository.save(TestFixtures.member());
        product = productRepository.save(TestFixtures.periodProduct(gym));
    }

    @AfterEach
    void tearDown() {
        // FK 순서대로 (결제 -> 상품 -> 회원 -> 헬스장)
        paymentRepository.deleteAll();
        productRepository.deleteAll();
        memberRepository.deleteAll();
        gymRepository.deleteAll();
    }

    @Test
    @DisplayName("같은 키로 결제 생성 요청 2개가 동시에 오면 결제는 1개만 생기고 둘 다 같은 결제를 받는다")
    void sameKeyAtSameTime() throws Exception {
        String key = UUID.randomUUID().toString();                     // 두 요청이 같이 쓰는 키
        PaymentCreateRequest request = new PaymentCreateRequest(product.getId());

        int threadCount = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);
        List<Throwable> errors = new CopyOnWriteArrayList<>();
        List<PaymentCreateResponse> responses = new CopyOnWriteArrayList<>(); // 성공한 요청의 응답

        for (int i = 0; i < threadCount; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();

                    // ===== When =====
                    PaymentCreateResponse response = paymentCreateService.create(member.getId(), key, request);
                    responses.add(response);

                } catch (Throwable e) {
                    errors.add(e);
                } finally {
                    done.countDown();
                }
            });
        }
        ready.await();
        start.countDown();
        boolean finished = done.await(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(finished).as("10초 안에 두 요청이 끝나야 함").isTrue();

        // ===== Then =====
        // 1. 결제는 1개만 생겨야 함 (늦게 온 INSERT는 idempotency_key UK가 거부)
        assertThat(paymentRepository.count()).isEqualTo(1);

        // 2. 두 요청 모두 성공해야 함 (UK 위반을 PaymentCreateService가 잡아서 먼저 온 결과를 돌려줌)
        assertThat(errors).as("실패한 요청: %s", errors).isEmpty();

        // 3. 두 응답이 같은 결제를 가리켜야 함
        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).paymentId()).isEqualTo(responses.get(1).paymentId());

    }
}
