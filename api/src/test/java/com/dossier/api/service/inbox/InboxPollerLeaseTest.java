package com.dossier.api.service.inbox;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dossier.api.repository.InboxConnectionRepository;
import com.dossier.api.repository.UserRepository;
import com.dossier.api.repository.org.OrgMemberRepository;
import com.dossier.api.service.privacy.JobLeaseService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InboxPollerLeaseTest {

    private final InboxConnectionRepository connections = mock(InboxConnectionRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final InboxEntitlement entitlement = mock(InboxEntitlement.class);
    private final OrgMemberRepository members = mock(OrgMemberRepository.class);
    private final InboxService service = mock(InboxService.class);
    private final InboxSyncService sync = mock(InboxSyncService.class);
    private final SecretBox box = mock(SecretBox.class);
    private final JobLeaseService leases = mock(JobLeaseService.class);
    private InboxPoller poller;

    @BeforeEach
    void setUp() {
        when(box.usable()).thenReturn(true);
        when(connections.findAll()).thenReturn(List.of());
        poller = new InboxPoller(connections, users, entitlement, members, service, sync, box, leases);
    }

    @Test
    void aSecondInstanceHoldingTheLeaseSkipsThePollRound() {
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class)))
            .thenReturn(Optional.empty());

        poller.poll();

        verify(leases).withLease(eq("inbox:poll"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(connections, never()).findAll();
    }

    @Test
    void anAcquiredLeaseRunsThePollRound() {
        runWorkImmediately();

        poller.poll();

        verify(leases).withLease(eq("inbox:poll"), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class));
        verify(connections).findAll();
    }

    @Test
    void anUnavailableInboxKeyDoesNotTakeTheLease() {
        when(box.usable()).thenReturn(false);

        poller.poll();

        verifyNoInteractions(leases);
    }

    @SuppressWarnings("unchecked")
    private void runWorkImmediately() {
        when(leases.withLease(anyString(), any(Duration.class), any(Instant.class), any(Supplier.class), any(Function.class))).thenAnswer(invocation -> {
            Supplier<Object> work = invocation.getArgument(3);
            return Optional.ofNullable(work.get());
        });
    }
}
