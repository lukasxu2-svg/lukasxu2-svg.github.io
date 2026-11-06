package com.example.saastest.modules.subscription.service;

import com.example.saastest.modules.benutzer.entity.Benutzer;
import com.example.saastest.modules.benutzer.repository.BenutzerRepository;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.enums.SubscriptionStatusDto;
import com.example.saastest.modules.payment.paypal.subscriptions.service.PayPalSubscriptionService;
import com.example.saastest.modules.plan.entity.Plan;
import com.example.saastest.modules.plan.enums.PlanType;
import com.example.saastest.modules.plan.repository.PlanRepository;
import com.example.saastest.modules.subscription.dto.response.getCurrentSubscriptionResponseBody;
import com.example.saastest.modules.subscription.entity.Subscription;
import com.example.saastest.modules.subscription.repository.SubscriptionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Transactional
public class SubscriptionServiceIntegrationTest {
    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private BenutzerRepository benutzerRepository;

    @Autowired
    private PlanRepository planRepository;

    @MockitoBean
    private PayPalSubscriptionService payPalService;

    private Benutzer user;
    private Plan premiumPlan;


    @BeforeEach
    void setUp() {
        user = benutzerRepository.save(new Benutzer("Integration", "Test", "test@example.com", "123"));
    }

    @Test
    void getCurrentSubscription_shouldReturnNullIfSubscriptionEmpty() {
        //Assure DB is empty
        Optional<Subscription> before =
                subscriptionRepository.findByBenutzer_IdAndSubStatus(
                        user.getId(),
                        SubscriptionStatusDto.ACTIVE
                );

        assertThat(before).isEmpty();


        getCurrentSubscriptionResponseBody result =
                subscriptionService.getCurrentSubscription(user.getId());

        assertThat(result).isNull();

        // And verify DB state AFTER the call
        Optional<Subscription> after =
                subscriptionRepository.findByBenutzer_IdAndSubStatus(
                        user.getId(),
                        SubscriptionStatusDto.ACTIVE
                );

        assertThat(after).isEmpty();
    }

    @Test
    void getCurrentSubscription_whenPaidSubscriptionExpired_createsFreeSubscription() {
        Subscription subscription =
                new Subscription(
                        "paypal-sub-123",
                        user,
                        "paypal-plan-123",
                        PlanType.PREMIUM,
                        SubscriptionStatusDto.ACTIVE,
                        Instant.now().minusSeconds(86400 * 30),
                        Instant.now().minusSeconds(60)
                );

        subscription.setCanceled();

        subscriptionRepository.saveAndFlush(subscription);

        // Verify initial DB state
        Optional<Subscription> before =
                subscriptionRepository.findByBenutzer_IdAndSubStatus(
                        user.getId(),
                        SubscriptionStatusDto.ACTIVE
                );

        assertThat(before).isPresent();
        assertThat(before.get().getPlanType())
                .isEqualTo(PlanType.PREMIUM);


        // Assure that after method call, result is null and that a Free subscription entry has been created
        getCurrentSubscriptionResponseBody result = subscriptionService.getCurrentSubscription(user.getId());

        assertThat(result).isNull();

        // Old subscription should be flagged as canceled
        Subscription oldSubscription = subscriptionRepository.findById(subscription.getId()).orElseThrow();

        assertThat(oldSubscription.getSubStatus()).isEqualTo(SubscriptionStatusDto.CANCELLED);

        // Check that a new ACTIVE subscription exists
        Optional<Subscription> activeSubscription =
                subscriptionRepository.findByBenutzer_IdAndSubStatus(
                        user.getId(),
                        SubscriptionStatusDto.ACTIVE
                );

        assertThat(activeSubscription).isPresent();
        assertThat(activeSubscription.get().getPlanType()).isEqualTo(PlanType.FREE);
    }

    @Test
    void cancelCurrentSubscription_FreeSubscriptionGetsCancelledImmediately() {
        Subscription freeSubscription = getSubscription(PlanType.FREE, SubscriptionStatusDto.ACTIVE);
        freeSubscription = subscriptionRepository.save(freeSubscription);

        subscriptionService.cancelCurrentSubscription(user.getId());


        Optional<Subscription> cancelledSubscription = subscriptionRepository.findById(freeSubscription.getId());


        assertThat(cancelledSubscription.isPresent());
        assertThat(cancelledSubscription.get().getSubStatus()).isEqualTo(SubscriptionStatusDto.CANCELLED);
    }

    @Test
    void cancelCurrentSubscription_NonFreeSubscriptionAwaitWebhookAndSendRequestToPaypalApi() {
        Subscription subscription = getSubscription(PlanType.BASIC, SubscriptionStatusDto.ACTIVE);
        subscription = subscriptionRepository.save(subscription);

        subscriptionService.cancelCurrentSubscription(user.getId());

        verify(payPalService).paypalCancelSubscription(
                eq("I-123456789"),
                argThat(body -> "Cancel".equals(body.reason()))
        );

        Optional<Subscription> cancelledSubscription = subscriptionRepository.findById(subscription.getId());
        assertThat(cancelledSubscription.isPresent());
        assertThat(cancelledSubscription.get().getSubStatus()).isEqualTo(SubscriptionStatusDto.ACTIVE);
    }

    private Subscription getSubscription(PlanType planType, SubscriptionStatusDto status) {
        return new Subscription(
                "I-123456789",
                user,
                "paypal-plan-123",
                planType,
                status,
                Instant.now().minusSeconds(86400 * 30),
                Instant.now().minusSeconds(60));
    }

}
