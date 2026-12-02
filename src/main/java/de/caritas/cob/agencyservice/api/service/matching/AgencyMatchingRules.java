package de.caritas.cob.agencyservice.api.service.matching;

import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO.KindEnum;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Evaluates a centre's matching criteria against the answers of a check-in (ADR-040). */
public final class AgencyMatchingRules {

  private AgencyMatchingRules() {
  }

  public static boolean holds(AgencyMatchingCriteriaDTO criteria,
      Map<String, List<String>> answers, Collection<Long> tickedTopicIds) {
    if (criteria == null || criteria.getRules() == null || criteria.getRules().isEmpty()) {
      return true;
    }
    var results = criteria.getRules().stream()
        .map(rule -> ruleHolds(rule, answers, tickedTopicIds));
    return criteria.getMatch() == MatchEnum.ANY
        ? results.anyMatch(Boolean::booleanValue)
        : results.allMatch(Boolean::booleanValue);
  }

  static boolean ruleHolds(AgencyMatchingRuleDTO rule, Map<String, List<String>> answers,
      Collection<Long> tickedTopicIds) {
    if (rule == null || rule.getKind() == null) {
      return false;
    }
    if (rule.getKind() == KindEnum.TOPICS) {
      return intersects(rule.getTopicIds(), tickedTopicIds);
    }
    if (answers == null || rule.getQuestionId() == null) {
      return false;
    }
    return intersects(rule.getOptionIds(), answers.get(rule.getQuestionId()));
  }

  private static <T> boolean intersects(Collection<T> wanted, Collection<T> given) {
    if (wanted == null || given == null) {
      return false;
    }
    return given.stream().filter(Objects::nonNull).anyMatch(wanted::contains);
  }
}
