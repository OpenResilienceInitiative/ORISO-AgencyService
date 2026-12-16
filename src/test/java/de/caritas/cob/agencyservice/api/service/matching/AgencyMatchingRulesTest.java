package de.caritas.cob.agencyservice.api.service.matching;

import static org.assertj.core.api.Assertions.assertThat;

import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO.KindEnum;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class AgencyMatchingRulesTest {

  private static final AgencyMatchingRuleDTO RELATIVES = answerRule("q-reason", "o-relatives");
  private static final AgencyMatchingRuleDTO GAMBLING = topicsRule(5L);

  @Test
  void holds_Should_BeTrue_When_NoCriteriaOrNoRules() {
    assertThat(AgencyMatchingRules.holds(null, Map.of(), List.of())).isTrue();
    assertThat(AgencyMatchingRules.holds(criteria(MatchEnum.ALL), Map.of(), List.of())).isTrue();
    assertThat(AgencyMatchingRules.holds(criteria(MatchEnum.ANY), null, null)).isTrue();
  }

  @Test
  void holds_Should_RequireEveryRule_When_MatchAll() {
    var criteria = criteria(MatchEnum.ALL, RELATIVES, GAMBLING);

    assertThat(AgencyMatchingRules.holds(criteria,
        Map.of("q-reason", List.of("o-relatives")), List.of(5L, 7L))).isTrue();
    assertThat(AgencyMatchingRules.holds(criteria,
        Map.of("q-reason", List.of("o-relatives")), List.of(7L))).isFalse();
    assertThat(AgencyMatchingRules.holds(criteria,
        Map.of("q-reason", List.of("o-self")), List.of(5L))).isFalse();
  }

  @Test
  void holds_Should_RequireOneRule_When_MatchAny() {
    var criteria = criteria(MatchEnum.ANY, RELATIVES, GAMBLING);

    assertThat(AgencyMatchingRules.holds(criteria, Map.of(), List.of(5L))).isTrue();
    assertThat(AgencyMatchingRules.holds(criteria,
        Map.of("q-reason", List.of("o-relatives")), List.of())).isTrue();
    assertThat(AgencyMatchingRules.holds(criteria,
        Map.of("q-reason", List.of("o-self")), List.of(7L))).isFalse();
  }

  @Test
  void answerRule_Should_NotHold_When_QuestionIsMissingFromAnswers() {
    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, Map.of("q-other", List.of("o-relatives")),
        List.of())).isFalse();
    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, null, List.of())).isFalse();
  }

  @Test
  void answerRule_Should_Hold_When_AnyChosenOptionIsListed() {
    var rule = answerRule("q-problems", "o-gambling", "o-alcohol");

    assertThat(AgencyMatchingRules.ruleHolds(rule,
        Map.of("q-problems", List.of("o-media", "o-alcohol")), List.of())).isTrue();
    assertThat(AgencyMatchingRules.ruleHolds(rule,
        Map.of("q-problems", List.of()), List.of())).isFalse();
  }

  @Test
  void answerRule_Should_NotHold_When_WrittenForAnotherQuestionVersion() {
    var answers = Map.of("q-reason", List.of("o-relatives"));

    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, answers, Map.of("q-reason", 2),
        List.of())).isFalse();
    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, answers, Map.of("q-other", 1),
        List.of())).isFalse();
  }

  @Test
  void answerRule_Should_Hold_When_WrittenForTheCurrentQuestionVersion() {
    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, Map.of("q-reason", List.of("o-relatives")),
        Map.of("q-reason", 1), List.of())).isTrue();
  }

  @Test
  void answerRule_Should_IgnoreVersions_When_NoneSentOrRuleHasNone() {
    var answers = Map.of("q-reason", List.of("o-relatives"));
    var unversioned = answerRule("q-reason", "o-relatives").questionVersion(null);

    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, answers, null, List.of())).isTrue();
    assertThat(AgencyMatchingRules.ruleHolds(RELATIVES, answers, Map.of(), List.of())).isTrue();
    assertThat(AgencyMatchingRules.ruleHolds(unversioned, answers, Map.of("q-reason", 4),
        List.of())).isTrue();
  }

  @Test
  void holds_Should_LeaveTopicsRulesUnaffected_When_AnswerRuleIsOutdated() {
    var criteria = criteria(MatchEnum.ANY, RELATIVES, GAMBLING);
    var answers = Map.of("q-reason", List.of("o-relatives"));

    assertThat(AgencyMatchingRules.holds(criteria, answers, Map.of("q-reason", 2), List.of()))
        .isFalse();
    assertThat(AgencyMatchingRules.holds(criteria, answers, Map.of("q-reason", 2), List.of(5L)))
        .isTrue();
  }

  @Test
  void topicsRule_Should_NotHold_When_NoTopicsTicked() {
    assertThat(AgencyMatchingRules.ruleHolds(GAMBLING, Map.of(), null)).isFalse();
    assertThat(AgencyMatchingRules.ruleHolds(GAMBLING, Map.of(), List.of())).isFalse();
  }

  @Test
  void ruleWithoutKind_Should_NotHold() {
    assertThat(AgencyMatchingRules.ruleHolds(new AgencyMatchingRuleDTO(), Map.of(), List.of()))
        .isFalse();
  }

  public static AgencyMatchingCriteriaDTO criteria(MatchEnum match, AgencyMatchingRuleDTO... rules) {
    return new AgencyMatchingCriteriaDTO(match, new ArrayList<>(List.of(rules)));
  }

  public static AgencyMatchingRuleDTO answerRule(String questionId, String... optionIds) {
    return new AgencyMatchingRuleDTO(KindEnum.ANSWER).stepId("s-1").questionId(questionId)
        .questionVersion(1).optionIds(new ArrayList<>(List.of(optionIds)));
  }

  public static AgencyMatchingRuleDTO topicsRule(Long... topicIds) {
    return new AgencyMatchingRuleDTO(KindEnum.TOPICS).topicIds(new ArrayList<>(List.of(topicIds)));
  }
}
