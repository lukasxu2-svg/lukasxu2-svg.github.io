package com.example.saastest.modules.subscription.service;

import com.example.saastest.modules.benutzer.repository.BenutzerRepository;
import com.example.saastest.modules.benutzer.service.BenutzerService;
import com.example.saastest.modules.payment.paypal.subscriptions.dto.enums.SubscriptionStatusDto;
import com.example.saastest.modules.payment.paypal.subscriptions.service.PayPalSubscriptionService;
import com.example.saastest.modules.plan.repository.PlanRepository;
import com.example.saastest.modules.plan.service.PlanService;
import com.example.saastest.modules.subscription.entity.Subscription;
import com.example.saastest.modules.subscription.repository.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class SubscriptionServiceTest {
    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private PayPalSubscriptionService payPalService;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private BenutzerRepository benutzerRepository;

    @Mock
    private PlanService planService;

    @Mock
    private BenutzerService benutzerService;

    @InjectMocks
    private SubscriptionService subscriptionService;

    @Test
    void findActiveSubscription_shouldReturnActiveSubscription() {
        // Arrange
        Long benutzerId = 1L;
        Subscription subscription = new Subscription();

        when(subscriptionRepository.findByBenutzer_IdAndSubStatus(
                benutzerId,
                SubscriptionStatusDto.ACTIVE
        )).thenReturn(Optional.of(subscription));

        // Act
        Optional<Subscription> result =
                subscriptionService.findActiveSubscription(benutzerId);

        // Assert
        assertTrue(result.isPresent());
        assertSame(subscription, result.get());

        verify(subscriptionRepository).findByBenutzer_IdAndSubStatus(
                benutzerId,
                SubscriptionStatusDto.ACTIVE
        );
    }
    
}
