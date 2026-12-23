package de.caritas.cob.agencyservice.api.service.legal;

import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Whether a counselling centre may be offered to help-seekers (ORISO-Frontend#3068, product
 * decision of 22 Dec 2026): privacy policy, imprint and consent sentence must all be published by
 * the centre itself.
 *
 * <p>Only the Fachbereich and the Beratungsstelle level count. The Träger and platform rungs of the
 * ADR-021 ladder never release a centre: nobody at the centre published those texts. Computed on
 * read, so a centre is hidden the moment a text is missing and returns once all three are there;
 * the stored offline flag stays untouched.
 *
 * <p>The answer is per department, because each one may replace the agency-wide texts. A centre is
 * released when at least one of its departments is.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AgencyLegalPublicationGate {

  /** The restriction name the admin API reports for a blocked centre. */
  public static final String RESTRICTION = "legal_texts_missing";

  /** The texts a centre has to publish itself. */
  public enum CentreLegalText { PRIVACY, IMPRINT, CONSENT }

  /** True when help-seekers may start counselling in at least one department of the centre. */
  public static boolean isReleased(Agency agency) {
    return departmentsOf(agency).stream().anyMatch(AgencyLegalPublicationGate::isReleased);
  }

  /** True when the department has all three texts. */
  public static boolean isReleased(AgencyTopic department) {
    return missingTexts(department).isEmpty();
  }

  /** True when the centre carries the topic and that department has all three texts. */
  public static boolean isReleasedForTopic(Agency agency, Long topicId) {
    return departmentsOf(agency).stream()
        .filter(department -> department.getTopicId() != null
            && department.getTopicId().equals(topicId))
        .anyMatch(AgencyLegalPublicationGate::isReleased);
  }

  /** The topics of the centre that are hidden because a text is missing. */
  public static List<Long> blockedTopicIds(Agency agency) {
    return departmentsOf(agency).stream()
        .filter(department -> !isReleased(department))
        .map(AgencyTopic::getTopicId)
        .filter(Objects::nonNull)
        .toList();
  }

  /** Every text that at least one department of the centre still lacks. */
  public static List<CentreLegalText> missingTexts(Agency agency) {
    Set<CentreLegalText> missing = EnumSet.noneOf(CentreLegalText.class);
    departmentsOf(agency).forEach(department -> missing.addAll(missingTexts(department)));
    return List.copyOf(missing);
  }

  private static Set<CentreLegalText> missingTexts(AgencyTopic department) {
    Set<CentreLegalText> missing = EnumSet.noneOf(CentreLegalText.class);
    var policy = LegalTextInheritanceResolver.selectCentreText(department, LegalTextKind.DPP);
    if (policy == null) {
      missing.add(CentreLegalText.PRIVACY);
    }
    // The sentence is a field of the policy in force, never of another level's policy.
    if (policy == null || LegalTextInheritanceResolver.hasNoWording(policy.consentText())) {
      missing.add(CentreLegalText.CONSENT);
    }
    if (LegalTextInheritanceResolver.selectCentreText(department, LegalTextKind.IMPRINT) == null) {
      missing.add(CentreLegalText.IMPRINT);
    }
    return missing;
  }

  /** A centre without topics is judged by its agency-wide texts alone. */
  private static List<AgencyTopic> departmentsOf(Agency agency) {
    var departments = agency.getAgencyTopics();
    return departments == null || departments.isEmpty()
        ? List.of(AgencyTopic.builder().agency(agency).build())
        : departments;
  }
}
