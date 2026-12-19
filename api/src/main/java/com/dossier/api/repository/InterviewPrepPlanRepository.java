package com.dossier.api.repository;

import com.dossier.api.domain.InterviewPrepPlan;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Person-owned interview prep plans. No organization finder exists by design. */
public interface InterviewPrepPlanRepository extends JpaRepository<InterviewPrepPlan, Long> {
    Optional<InterviewPrepPlan> findFirstByUserIdAndSlotIdOrderByCreatedAtDesc(Long userId, Long slotId);
    void deleteByUserId(Long userId);
}
