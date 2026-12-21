package com.dossier.api.service.ent.integrations;

import java.util.Map;

/** Small after-commit event contract used by organization services to fan out outbound webhook deliveries. */
public record OrgDomainEvent(Long orgId, String type, String subjectType, String subjectId, Map<String, Object> data) {}
