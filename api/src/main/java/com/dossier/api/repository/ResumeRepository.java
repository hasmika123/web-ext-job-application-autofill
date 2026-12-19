package com.dossier.api.repository;

import com.dossier.api.domain.Resume;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for the Resume entity.
 */
@Repository
public interface ResumeRepository extends JpaRepository<Resume, Long> {
    @Query("select resume from Resume resume where resume.user.login = ?#{authentication.name}")
    List<Resume> findByUserIsCurrentUser();

    Optional<Resume> findByIdAndUserId(Long id, Long userId);

    /** Admin-scoped lookup of a specific user's resumes (Phase 9.A1.4 account erase). */
    List<Resume> findByUserId(Long userId);

    default Optional<Resume> findOneWithEagerRelationships(Long id) {
        return this.findOneWithToOneRelationships(id);
    }

    default List<Resume> findAllWithEagerRelationships() {
        return this.findAllWithToOneRelationships();
    }

    default Page<Resume> findAllWithEagerRelationships(Pageable pageable) {
        return this.findAllWithToOneRelationships(pageable);
    }

    @Query(value = "select resume from Resume resume left join fetch resume.user", countQuery = "select count(resume) from Resume resume")
    Page<Resume> findAllWithToOneRelationships(Pageable pageable);

    @Query("select resume from Resume resume left join fetch resume.user")
    List<Resume> findAllWithToOneRelationships();

    @Query("select resume from Resume resume left join fetch resume.user where resume.id =:id")
    Optional<Resume> findOneWithToOneRelationships(@Param("id") Long id);

    /**
     * Points a resume at its new stored file (the async PDF pipeline, R3.7) without loading or
     * re-writing the rest of the row, so it cannot clobber a concurrent edit of another column.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Resume r set r.r2ObjectKey = :key where r.id = :id")
    int updateObjectKey(@Param("id") Long id, @Param("key") String key);
}
