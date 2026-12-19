package com.dossier.api.service.ent.consultantws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dossier.api.service.ai.AiTask;
import com.dossier.api.service.entitlement.AiTaskFeatures;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InterviewPrepPlanParserTest {

    private InterviewPrepPlanParser parser;

    @BeforeEach
    void setUp() {
        parser = new InterviewPrepPlanParser(new ObjectMapper());
    }

    @Test
    void acceptsTheClosedPlanSchemaAndIgnoresProviderFencing() {
        var plan = parser.parse("```json\n" + validJson() + "\n```");

        assertThat(plan.focus()).containsExactly("Spring transaction boundaries");
        assertThat(plan.questions()).singleElement().satisfies(q -> {
            assertThat(q.q()).isEqualTo("Tell me about a transaction failure.");
            assertThat(q.why()).isEqualTo("Tests incident ownership.");
            assertThat(q.starHint()).isEqualTo("Name the result.");
        });
        assertThat(plan.storiesToPrepare()).containsExactly("A production recovery");
        assertThat(plan.redFlagsToAvoid()).containsExactly("Blaming another team");
    }

    @Test
    void rejectsUnknownFieldsAndOverlongListsBeforePersistence() {
        assertThatThrownBy(() -> parser.parse(validJson().replace("\"focus\"", "\"unexpected\"")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("unknown field");

        String tooManyFocus = "{\"focus\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\",\"h\",\"i\"],\"questions\":[],\"stories_to_prepare\":[],\"red_flags_to_avoid\":[]}";
        assertThatThrownBy(() -> parser.parse(tooManyFocus))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("focus has too many items");
    }

    @Test
    void prepIsASeparateEntitledTaskAndIsNotReachableThroughGenericWireRouting() {
        assertThat(AiTaskFeatures.featureOf(AiTask.PREP)).isEqualTo("interview.ai_prep");
        assertThat(AiTask.fromWire("prep")).isEqualTo(AiTask.DRAFT);
    }

    private static String validJson() {
        return "{\"focus\":[\"Spring transaction boundaries\"],\"questions\":[{\"q\":\"Tell me about a transaction failure.\",\"why\":\"Tests incident ownership.\",\"star_hint\":\"Name the result.\"}],\"stories_to_prepare\":[\"A production recovery\"],\"red_flags_to_avoid\":[\"Blaming another team\"]}";
    }
}
