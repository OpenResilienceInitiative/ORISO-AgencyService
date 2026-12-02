package de.caritas.cob.agencyservice.api.service.matching;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingRuleDTO.KindEnum;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.commons.lang3.StringUtils;

/**
 * Checks the shape of criteria sent by the Admin and returns them normalised: each rule keeps
 * only the fields of its kind, ids are trimmed and deduplicated.
 */
public final class AgencyMatchingCriteriaValidator {

  static final int MAX_RULES = 100;
  static final int MAX_IDS_PER_RULE = 200;
  static final int MAX_ID_LENGTH = 255;

  private AgencyMatchingCriteriaValidator() {
  }

  public static AgencyMatchingCriteriaDTO validated(AgencyMatchingCriteriaDTO criteria) {
    if (criteria == null || criteria.getMatch() == null) {
      throw new BadRequestException("Matching criteria need match 'all' or 'any'.");
    }
    var rules = criteria.getRules() == null ? List.<AgencyMatchingRuleDTO>of() : criteria.getRules();
    if (rules.size() > MAX_RULES) {
      throw new BadRequestException("Too many matching rules.");
    }
    List<AgencyMatchingRuleDTO> normalised = new ArrayList<>();
    for (int index = 0; index < rules.size(); index++) {
      normalised.add(validatedRule(rules.get(index), index));
    }
    return new AgencyMatchingCriteriaDTO(criteria.getMatch(), normalised);
  }

  private static AgencyMatchingRuleDTO validatedRule(AgencyMatchingRuleDTO rule, int index) {
    if (rule == null || rule.getKind() == null) {
      throw invalid(index, "kind must be 'answer' or 'topics'");
    }
    return rule.getKind() == KindEnum.ANSWER ? answerRule(rule, index) : topicsRule(rule, index);
  }

  private static AgencyMatchingRuleDTO answerRule(AgencyMatchingRuleDTO rule, int index) {
    var stepId = requiredId(rule.getStepId(), index, "stepId");
    var questionId = requiredId(rule.getQuestionId(), index, "questionId");
    if (rule.getQuestionVersion() != null && rule.getQuestionVersion() < 0) {
      throw invalid(index, "questionVersion must not be negative");
    }
    var optionIds = rule.getOptionIds() == null ? List.<String>of() : rule.getOptionIds();
    if (optionIds.isEmpty() || optionIds.size() > MAX_IDS_PER_RULE) {
      throw invalid(index, "optionIds must not be empty");
    }
    var cleanOptionIds = optionIds.stream()
        .map(optionId -> requiredId(optionId, index, "optionIds"))
        .distinct()
        .toList();
    return new AgencyMatchingRuleDTO(KindEnum.ANSWER)
        .stepId(stepId)
        .questionId(questionId)
        .questionVersion(rule.getQuestionVersion())
        .optionIds(new ArrayList<>(cleanOptionIds))
        .topicIds(null);
  }

  private static AgencyMatchingRuleDTO topicsRule(AgencyMatchingRuleDTO rule, int index) {
    var topicIds = rule.getTopicIds() == null ? List.<Long>of() : rule.getTopicIds();
    if (topicIds.isEmpty() || topicIds.size() > MAX_IDS_PER_RULE) {
      throw invalid(index, "topicIds must not be empty");
    }
    if (topicIds.stream().anyMatch(topicId -> Objects.isNull(topicId) || topicId <= 0)) {
      throw invalid(index, "topicIds must be positive");
    }
    return new AgencyMatchingRuleDTO(KindEnum.TOPICS)
        .optionIds(null)
        .topicIds(new ArrayList<>(topicIds.stream().distinct().toList()));
  }

  private static String requiredId(String value, int index, String field) {
    if (StringUtils.isBlank(value) || value.trim().length() > MAX_ID_LENGTH) {
      throw invalid(index, field + " must not be empty");
    }
    return value.trim();
  }

  private static BadRequestException invalid(int index, String reason) {
    return new BadRequestException("Matching rule " + (index + 1) + ": " + reason + ".");
  }
}
