package com.dossier.api.repository.ent.talent;

import com.dossier.api.domain.ent.talent.MarketerAssignmentVisibility;
import java.util.List;
import org.springframework.data.repository.Repository;

/** Org-scoped access to the O6 visibility rows. */
public interface MarketerAssignmentVisibilityRepository extends Repository<MarketerAssignmentVisibility, Long> {
    <S extends MarketerAssignmentVisibility> S save(S entity);

    <S extends MarketerAssignmentVisibility> List<S> saveAll(Iterable<S> entities);

    List<MarketerAssignmentVisibility> findByOrgIdAndAssignmentId(Long orgId, Long assignmentId);

    void deleteByOrgIdAndAssignmentId(Long orgId, Long assignmentId);
}
