package com.example.saastest.modules.subscription.service;

import com.example.saastest.modules.benutzer.entity.Benutzer;
import com.example.saastest.modules.benutzer.repository.BenutzerRepository;
import com.example.saastest.modules.payment.paypal.dto.LinkDto;
import com.example.saastest.modules.payment.paypal.plans.dto.NameDto;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.SubscriberDto;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.enums.SubscriptionStatusDto;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.request.PaypalCreateSubscriptionRequestBody;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.response.GetSubscriptionByIdResponseBody;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.response.PaypalCreateSubscriptionResponseBody;
import com.example.saastest.modules.payment.paypal.subscriptions.service.PayPalSubscriptionService;
import com.example.saastest.modules.plan.entity.Plan;
import com.example.saastest.modules.plan.enums.PlanType;
import com.example.saastest.modules.plan.repository.PlanRepository;
import com.example.saastest.modules.subscription.dto.request.CreateSubscriptionRequestBody;
import com.example.saastest.modules.subscription.dto.response.CreateSubscriptionResponseBody;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
public class SubscriptionServiceIntegrationTest {
    private final List<LinkDto> APPROVAL_LINKS = List.of(
            new LinkDto("https://paypal.example/approve", "approve", "GET")
    );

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
    private SubscriberDto subscriber;


    @BeforeEach
    void setUp() {
        user = benutzerRepository.save(new Benutzer("Integration", "Test", "test@example.com", "123"));
        subscriber = new SubscriberDto(
                user.getEmail(),
                new NameDto("Ada", "Lovelace")
        );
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
    void createSubscription_shouldCreatePendingSubscriptionAndReturnApprovalLinks() {
        Plan plan = createBasicPlan();
        String createTime = "2026-01-15T10:30:00Z";
        PaypalCreateSubscriptionResponseBody paypalResponse = new PaypalCreateSubscriptionResponseBody(
                "paypal-subscription-123",
                plan.getPlanId(),
                "Basic subscription",
                subscriber,
                SubscriptionStatusDto.APPROVAL_PENDING,
                createTime,
                createTime,
                APPROVAL_LINKS
        );
        when(payPalService.paypalCreateSubscription(any(PaypalCreateSubscriptionRequestBody.class)))
                .thenReturn(paypalResponse);

        CreateSubscriptionResponseBody result = subscriptionService.createSubscription(
                new CreateSubscriptionRequestBody(subscriber, plan.getId().toString())
        );

        assertThat(result.links()).isEqualTo(APPROVAL_LINKS);
        verify(payPalService).paypalCreateSubscription(
                new PaypalCreateSubscriptionRequestBody(plan.getPlanId(), subscriber)
        );

        Subscription createdSubscription = subscriptionRepository
                .findBySubscriptionIdAndSubStatus(
                        "paypal-subscription-123",
                        SubscriptionStatusDto.APPROVAL_PENDING
                )
                .orElseThrow();
        assertThat(createdSubscription.getBenutzer().getId()).isEqualTo(user.getId());
        assertThat(createdSubscription.getPlanType()).isEqualTo(PlanType.BASIC);
        assertThat(createdSubscription.getPlanId()).isEqualTo("paypal-plan-basic");
        assertThat(createdSubscription.getPeriodStart())
                .isEqualTo(OffsetDateTime.parse(createTime).toInstant());
        assertThat(createdSubscription.getPeriodEnd())
                .isEqualTo(OffsetDateTime.parse(createTime).plusMonths(1).toInstant());
    }

    @Test
    void createSubscription_whenPendingSubscriptionExists_shouldRestartPendingSubscription() {
        Plan plan = createBasicPlan();
        Subscription pendingSubscription = subscriptionRepository.saveAndFlush(
                new Subscription(
                        "paypal-pending-123",
                        user,
                        plan.getPlanId(),
                        plan.getPlanType(),
                        SubscriptionStatusDto.APPROVAL_PENDING,
                        Instant.now(),
                        Instant.now().plusSeconds(86400 * 30)
                )
        );
        when(payPalService.getSubscriptionById("paypal-pending-123"))
                .thenReturn(new GetSubscriptionByIdResponseBody(
                        "paypal-pending-123",
                        plan.getPlanId(),
                        "Basic subscription",
                        SubscriptionStatusDto.APPROVAL_PENDING,
                        null,
                        null,
                        null,
                        "2026-01-15T10:30:00Z",
                        APPROVAL_LINKS
                ));

        CreateSubscriptionResponseBody result = subscriptionService.createSubscription(
                new CreateSubscriptionRequestBody(subscriber, plan.getId().toString())
        );

        assertThat(result.links()).isEqualTo(APPROVAL_LINKS);
        assertThat(subscriptionRepository.findById(pendingSubscription.getId()))
                .isPresent()
                .get()
                .extracting(Subscription::getSubStatus)
                .isEqualTo(SubscriptionStatusDto.APPROVAL_PENDING);
        verify(payPalService).getSubscriptionById("paypal-pending-123");
        verify(payPalService, never()).paypalCreateSubscription(any(PaypalCreateSubscriptionRequestBody.class));
    }

    @Test
    void createSubscription_whenActiveSubscriptionExists_shouldThrowIllegalStateException() {
        Plan plan = createBasicPlan();
        Subscription activeSubscription = subscriptionRepository.saveAndFlush(
                getSubscription(PlanType.PREMIUM, SubscriptionStatusDto.ACTIVE)
        );

        assertThatThrownBy(() -> subscriptionService.createSubscription(
                new CreateSubscriptionRequestBody(subscriber, plan.getId().toString())
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Active Subscription already exists");

        assertThat(subscriptionRepository.findById(activeSubscription.getId()))
                .isPresent()
                .get()
                .extracting(Subscription::getSubStatus)
                .isEqualTo(SubscriptionStatusDto.ACTIVE);
        assertThat(subscriptionRepository.findByBenutzer_IdAndSubStatus(
                user.getId(),
                SubscriptionStatusDto.APPROVAL_PENDING
        )).isEmpty();
        verify(payPalService, never()).paypalCreateSubscription(any(PaypalCreateSubscriptionRequestBody.class));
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

    private Plan createBasicPlan() {
        return planRepository.saveAndFlush(
                new Plan(PlanType.BASIC, new BigDecimal("19.99"), "paypal-plan-basic", 2, "product-basic")
        );
    }

}
