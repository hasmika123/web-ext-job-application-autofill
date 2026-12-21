package com.dossier.api.service.ent.integrations;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Publishes webhook events through Spring so dispatch happens only after the caller transaction commits. */
@Component
public class OrgDomainEventPublisher {

    private final ApplicationEventPublisher publisher;

    public OrgDomainEventPublisher(ApplicationEventPublisher publisher) { this.publisher = publisher; }

    public void publish(OrgDomainEvent event) { publisher.publishEvent(event); }
}
