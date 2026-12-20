package com.dossier.api.service.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dossier.api.domain.ent.billing.UsageCounter;
import com.dossier.api.domain.ent.billing.UsageEvent;
import com.dossier.api.repository.ent.billing.UsageCounterRepository;
import com.dossier.api.repository.ent.billing.UsageEventRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaOrgUsageLedgerTest {

    private static final Long ORG = 7L;
    private static final Long PROFILE = 100L;
    private static final Long MEMBER = 42L;
    private static final String FEATURE = FeatureKeys.AI_RESUME_TAILORING;
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private UsageEventRepository events;
    private UsageCounterRepository counters;
    private JpaOrgUsageLedger ledger;

    @BeforeEach
    void setUp() {
        events = mock(UsageEventRepository.class);
        counters = mock(UsageCounterRepository.class);
        ledger = new JpaOrgUsageLedger(events, counters);
    }

    @Test
    void reserveCreatesOneEventAndCounterWhenAllowanceIsAvailable() {
        when(events.findByOrgIdAndIdempotencyKey(ORG, "attempt-1")).thenReturn(Optional.empty());
        when(counters.findByOrgIdAndConsultantIdAndFeatureKeyAndPeriodKey(ORG, PROFILE, FEATURE, "M:2026-12"))
            .thenReturn(Optional.empty());
        UsageEvent saved = new UsageEvent();
        saved.setId(55L);
        when(events.saveAndFlush(any(UsageEvent.class))).thenReturn(saved);

        OrgUsageLedger.Reservation reservation = ledger.reserve(request(2, 10, "attempt-1"));

        assertThat(reservation.status()).isEqualTo(OrgUsageLedger.Status.RESERVED);
        assertThat(reservation.id()).isEqualTo(55L);
        assertThat(reservation.used()).isEqualTo(2L);
        verify(counters).saveAndFlush(any(UsageCounter.class));
        verify(events).saveAndFlush(any(UsageEvent.class));
    }

    @Test
    void idempotentReplayDoesNotCreateAnotherEvent() {
        UsageEvent prior = new UsageEvent();
        prior.setId(56L);
        prior.setStatus("COMMITTED");
        prior.setQuantity(2L);
        prior.setReservedQuantity(2L);
        prior.setAllowanceSnapshot(10L);
        when(events.findByOrgIdAndIdempotencyKey(ORG, "attempt-2")).thenReturn(Optional.of(prior));

        OrgUsageLedger.Reservation reservation = ledger.reserve(request(2, 10, "attempt-2"));

        assertThat(reservation.status()).isEqualTo(OrgUsageLedger.Status.EXISTING);
        assertThat(reservation.id()).isEqualTo(56L);
        verify(events).findByOrgIdAndIdempotencyKey(ORG, "attempt-2");
    }

    @Test
    void releaseReturnsReservedUnitsAndMarksEventReleased() {
        UsageEvent event = new UsageEvent();
        event.setId(57L);
        event.setOrgId(ORG);
        event.setConsultantId(PROFILE);
        event.setFeatureKey(FEATURE);
        event.setPeriodKey("M:2026-12");
        event.setStatus("RESERVED");
        event.setQuantity(2L);
        event.setReservedQuantity(2L);
        UsageCounter counter = new UsageCounter();
        counter.setUsed(2L);
        when(events.findByOrgIdAndId(ORG, 57L)).thenReturn(Optional.of(event));
        when(counters.findByOrgIdAndConsultantIdAndFeatureKeyAndPeriodKey(ORG, PROFILE, FEATURE, "M:2026-12"))
            .thenReturn(Optional.of(counter));

        ledger.release(ORG, 57L, "DENIED", NOW);

        assertThat(event.getStatus()).isEqualTo("RELEASED");
        assertThat(counter.getUsed()).isZero();
        verify(events).saveAndFlush(event);
        verify(counters).saveAndFlush(counter);
    }

    private static OrgUsageLedger.Request request(long quantity, long allowance, String key) {
        return new OrgUsageLedger.Request(
            ORG,
            MEMBER,
            PROFILE,
            11L,
            "sarah@example.test",
            "anika@example.test",
            FEATURE,
            "tailorings",
            quantity,
            allowance,
            "M:2026-12",
            NOW,
            NOW.plusSeconds(3600),
            key,
            "resume",
            77L,
            NOW,
            900
        );
    }
}
