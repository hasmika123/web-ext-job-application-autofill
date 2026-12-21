package com.dossier.api.repository.org;

import com.dossier.api.domain.org.ConsentEvent;
import org.springframework.data.repository.Repository;

/** Append-only org-scoped consent history. There is deliberately no delete or update method. */
public interface ConsentEventRepository extends Repository<ConsentEvent, Long> {
    <S extends ConsentEvent> S save(S event);
}
