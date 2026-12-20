package com.dossier.api.service.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SkillOverlapTest {

    @Test
    void comparesTrimmedSkillsWithoutChangingJobSpellingOrOrder() {
        SkillOverlap overlap = SkillOverlap.of(List.of(" Java ", "AWS", "REST APIs", ""), List.of("java", " spring ", "aws"));

        assertThat(overlap.required()).containsExactly(" Java ", "AWS", "REST APIs");
        assertThat(overlap.matched()).containsExactly(" Java ", "AWS");
        assertThat(overlap.missing()).containsExactly("REST APIs");
        assertThat(overlap.pct()).isEqualTo(67);
    }

    @Test
    void emptyRequirementsHaveNoPercentageAndMembershipUsesTheSameNormalization() {
        assertThat(SkillOverlap.of(List.of(), List.of("Java")).pct()).isNull();
        assertThat(SkillOverlap.contains(List.of(" Java "), "java")).isTrue();
        assertThat(SkillOverlap.contains(List.of("Java"), "AWS")).isFalse();
    }
}
