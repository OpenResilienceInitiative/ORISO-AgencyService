package de.caritas.cob.agencyservice.api.service.matching;

import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.answerRule;
import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.criteria;
import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.topicsRule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO.KindEnum;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AgencyMatchingCriteriaValidatorTest {

  @Test
  void validated_Should_AcceptEmptyRules() {
    var result = AgencyMatchingCriteriaValidator.validated(criteria(MatchEnum.ANY));

    assertThat(result.getMatch()).isEqualTo(MatchEnum.ANY);
    assertThat(result.getRules()).isEmpty();
  }

  @Test
  void validated_Should_TreatMissingRulesAsEmpty() {
    var result = AgencyMatchingCriteriaValidator.validated(
        new AgencyMatchingCriteriaDTO(MatchEnum.ALL, null));

    assertThat(result.getRules()).isEmpty();
  }

  @Test
  void validated_Should_Reject_When_MatchIsMissing() {
    assertThatThrownBy(() -> AgencyMatchingCriteriaValidator.validated(
        new AgencyMatchingCriteriaDTO(null, new ArrayList<>())))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> AgencyMatchingCriteriaValidator.validated(null))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void validated_Should_Reject_When_KindIsMissing() {
    assertInvalid(new AgencyMatchingRuleDTO());
  }

  @Test
  void validated_Should_Reject_AnswerRuleWithoutIds() {
    assertInvalid(answerRule("q-1"));
    assertInvalid(answerRule(" ", "o-1"));
    assertInvalid(answerRule("q-1", "o-1").stepId(null));
    assertInvalid(answerRule("q-1", "o-1", " "));
    assertInvalid(answerRule("q-1", "o-1").optionIds(null));
    assertInvalid(answerRule("q-1", "o-1").questionVersion(-1));
  }

  @Test
  void validated_Should_Reject_TopicsRuleWithoutValidTopics() {
    assertInvalid(topicsRule());
    assertInvalid(topicsRule(0L));
    assertInvalid(new AgencyMatchingRuleDTO(KindEnum.TOPICS)
        .topicIds(new ArrayList<>(Arrays.asList(5L, null))));
    assertInvalid(new AgencyMatchingRuleDTO(KindEnum.TOPICS).topicIds(null));
  }

  @Test
  void validated_Should_Reject_TooManyRules() {
    var rules = new AgencyMatchingRuleDTO[AgencyMatchingCriteriaValidator.MAX_RULES + 1];
    Arrays.fill(rules, topicsRule(1L));

    assertThatThrownBy(() -> AgencyMatchingCriteriaValidator.validated(
        criteria(MatchEnum.ALL, rules))).isInstanceOf(BadRequestException.class);
  }

  @Test
  void validated_Should_KeepOnlyTheFieldsOfEachKind() {
    var answer = answerRule(" q-1 ", "o-1", "o-1", "o-2").topicIds(new ArrayList<>(List.of(3L)));
    var topics = topicsRule(5L, 5L, 6L).questionId("q-x").optionIds(new ArrayList<>(List.of("o")));

    var result = AgencyMatchingCriteriaValidator.validated(criteria(MatchEnum.ALL, answer, topics));

    var cleanAnswer = result.getRules().get(0);
    assertThat(cleanAnswer.getKind()).isEqualTo(KindEnum.ANSWER);
    assertThat(cleanAnswer.getQuestionId()).isEqualTo("q-1");
    assertThat(cleanAnswer.getStepId()).isEqualTo("s-1");
    assertThat(cleanAnswer.getQuestionVersion()).isEqualTo(1);
    assertThat(cleanAnswer.getOptionIds()).containsExactly("o-1", "o-2");
    assertThat(cleanAnswer.getTopicIds()).isNull();
    var cleanTopics = result.getRules().get(1);
    assertThat(cleanTopics.getTopicIds()).containsExactly(5L, 6L);
    assertThat(cleanTopics.getQuestionId()).isNull();
    assertThat(cleanTopics.getOptionIds()).isNull();
  }

  private static void assertInvalid(AgencyMatchingRuleDTO rule) {
    assertThatThrownBy(() -> AgencyMatchingCriteriaValidator.validated(
        criteria(MatchEnum.ALL, rule))).isInstanceOf(BadRequestException.class);
  }
}
