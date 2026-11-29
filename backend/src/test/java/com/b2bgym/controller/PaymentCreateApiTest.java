package com.b2bgym.controller;

import com.b2bgym.TestcontainersConfiguration;
import com.b2bgym.config.security.JwtProvider;
import com.b2bgym.config.security.UserType;
import com.b2bgym.domain.gym.Gym;
import com.b2bgym.domain.member.Member;
import com.b2bgym.domain.membership.MembershipProduct;
import com.b2bgym.domain.payment.Payment;
import com.b2bgym.domain.trainer.Trainer;
import com.b2bgym.repository.GymRepository;
import com.b2bgym.repository.MemberRepository;
import com.b2bgym.repository.MembershipProductRepository;
import com.b2bgym.repository.PaymentRepository;
import com.b2bgym.repository.TrainerRepository;
import com.b2bgym.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 결제 생성 API (2-2) 통합 테스트: 순서대로 들어오는 요청만 다룸
 *  - 같은 키로 "동시에" 두 번 오는 경우(설계 4번)는 별도 동시성 테스트에서 (@Transactional 없이 써야 해서)
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PaymentCreateApiTest {

    private static final String URL = "/api/v1/payments";

    @Autowired WebApplicationContext context;
    @Autowired GymRepository gymRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired TrainerRepository trainerRepository;
    @Autowired MembershipProductRepository productRepository;
    @Autowired PaymentRepository paymentRepository;
    @Autowired JwtProvider jwtProvider;

    MockMvc mockMvc;
    Gym gym;
    Member member;
    MembershipProduct product;
    String memberToken;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        gym = gymRepository.save(TestFixtures.gym());
        member = memberRepository.save(TestFixtures.member());
        product = productRepository.save(TestFixtures.periodProduct(gym)); // 100000원
        memberToken = bearer(member.getId(), UserType.MEMBER);
    }

    @Test
    @DisplayName("결제를 만들면 201이고, READY 상태로 상품 가격이 금액이 된다")
    void create() throws Exception {
        String key = UUID.randomUUID().toString();

        requestCreate(memberToken, key, product.getId())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").isString())
                .andExpect(jsonPath("$.amount").value(100000))
                .andExpect(jsonPath("$.status").value("READY"));

        Payment saved = paymentRepository.findByIdempotencyKey(key).orElseThrow();
        assertThat(saved.getMember().getId()).isEqualTo(member.getId());
    }

    @Test
    @DisplayName("같은 키로 다시 보내면 새로 만들지 않고 처음 결제를 그대로 돌려준다 (설계 1번)")
    void sameKeyReturnsSameResult() throws Exception {
        String key = UUID.randomUUID().toString();
        long before = paymentRepository.count();

        String first = requestCreate(memberToken, key, product.getId())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = requestCreate(memberToken, key, product.getId())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(paymentRepository.count()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("같은 키로 다른 상품을 보내면 422 IDEMPOTENCY_KEY_REUSED (설계 3번)")
    void sameKeyDifferentProduct() throws Exception {
        String key = UUID.randomUUID().toString();
        MembershipProduct other = productRepository.save(TestFixtures.periodProduct(gym));
        requestCreate(memberToken, key, product.getId()).andExpect(status().isCreated());

        requestCreate(memberToken, key, other.getId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    @DisplayName("다른 회원이 같은 키를 쓰면 남의 결제를 돌려주지 않고 422")
    void sameKeyOtherMember() throws Exception {
        String key = UUID.randomUUID().toString();
        Member other = memberRepository.save(TestFixtures.member());
        requestCreate(memberToken, key, product.getId()).andExpect(status().isCreated());

        requestCreate(bearer(other.getId(), UserType.MEMBER), key, product.getId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    @DisplayName("Idempotency-Key 헤더가 없으면 400 INVALID_INPUT")
    void missingKey() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":%d}".formatted(product.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    @DisplayName("판매 중지된 상품은 422 PRODUCT_NOT_ON_SALE, 결제가 생기지 않는다")
    void productNotOnSale() throws Exception {
        product.deactivate();
        long before = paymentRepository.count();

        requestCreate(memberToken, UUID.randomUUID().toString(), product.getId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_ON_SALE"));

        assertThat(paymentRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("없는 상품이면 404 PRODUCT_NOT_FOUND")
    void productNotFound() throws Exception {
        requestCreate(memberToken, UUID.randomUUID().toString(), 999999L)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    @DisplayName("트레이너 토큰으로는 결제를 만들 수 없다 (403)")
    void trainerCannotCreate() throws Exception {
        Trainer trainer = trainerRepository.save(TestFixtures.trainer(gym));

        requestCreate(bearer(trainer.getId(), UserType.TRAINER), UUID.randomUUID().toString(), product.getId())
                .andExpect(status().isForbidden());
    }

    // ---------- 도우미 ----------

    private ResultActions requestCreate(String token, String key, Long productId) throws Exception {
        return mockMvc.perform(post(URL)
                .header(HttpHeaders.AUTHORIZATION, token)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":%d}".formatted(productId)));
    }

    private String bearer(Long id, UserType type) {
        return "Bearer " + jwtProvider.createAccessToken(id, type);
    }
}
