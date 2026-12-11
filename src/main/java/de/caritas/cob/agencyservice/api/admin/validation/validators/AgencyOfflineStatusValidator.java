package de.caritas.cob.agencyservice.api.admin.validation.validators;

import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_CONTAINS_NO_CONSULTANTS;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_CONTAINS_NO_TOPICS;
import static java.util.Objects.nonNull;
import static org.apache.commons.lang3.BooleanUtils.isFalse;

import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.admin.validation.validators.annotation.UpdateAgencyValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.model.ValidateAgencyDTO;
import de.caritas.cob.agencyservice.api.exception.MissingConsultingTypeException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InvalidOfflineStatusException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.manager.consultingtype.ConsultingTypeManager;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencypostcoderange.AgencyPostcodeRangeRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.ExtendedConsultingTypeResponseDTO;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/*
 * Offline status validator for an {@link ValidateAgencyDto}.
 */
@Component
@RequiredArgsConstructor
@UpdateAgencyValidator
@Slf4j
public class AgencyOfflineStatusValidator implements ConcreteAgencyValidator {

  private final @NonNull AgencyRepository agencyRepository;
  private final @NonNull AgencyPostcodeRangeRepository agencyPostCodeRangeRepository;
  private final @NonNull UserAdminService userAdminService;
  private final @NonNull ConsultingTypeManager consultingTypeManager;
  private final @NonNull AgencyTopicRepository agencyTopicRepository;

  /**
   * Validates the offline status of an {@link ValidateAgencyDTO}.
   *
   * @param validateAgencyDto (required)
   */
  @Override
  public void validate(ValidateAgencyDTO validateAgencyDto) {

    if (isFalse(validateAgencyDto.getOffline())) {

      if (!isWhiteSpotAgency(validateAgencyDto) && !hasPostCodeRanges(validateAgencyDto)) {
        throw new InvalidOfflineStatusException();
      }
    }

    topicRuleViolation(validateAgencyDto).ifPresent(field -> {
      throw new InvalidOfflineStatusException(AGENCY_CONTAINS_NO_TOPICS, field);
    });

    if (isFalse(validateAgencyDto.getOffline()) && hasNoConsultant(validateAgencyDto)) {
      throw new InvalidOfflineStatusException(AGENCY_CONTAINS_NO_CONSULTANTS);
    }
  }

  private Optional<String> topicRuleViolation(ValidateAgencyDTO validateAgencyDto) {
    if (validateAgencyDto.getId() == null) {
      return Optional.empty();
    }
    Agency stored = agencyRepository.findById(validateAgencyDto.getId())
        .orElseThrow(NotFoundException::new);
    boolean resultingOffline = nonNull(validateAgencyDto.getOffline())
        ? validateAgencyDto.getOffline() : stored.isOffline();
    if (resultingOffline) {
      return Optional.empty();
    }
    return topicRuleViolation(stored.isOffline(), false,
        storedTopicIdsOf(stored.getId()), validateAgencyDto.getTopicIds());
  }

  /**
   * Topics are always on (decision of 11 Dec 2026, ORISO-Frontend#2926): an agency may only go
   * online with at least one topic, and an online agency may not lose its last topic. The topic
   * ids of the request win when it carries any ({@code null} keeps the stored ones). Agencies that
   * were already online without a topic stay online while their topics do not change.
   *
   * @return the request field to point at ({@code topicIds} when the request changed the topics,
   *     else {@code offline}), or empty when the rule holds
   */
  public static Optional<String> topicRuleViolation(boolean storedOffline,
      boolean resultingOffline, Collection<Long> storedTopicIds, List<Long> requestedTopicIds) {
    if (resultingOffline) {
      return Optional.empty();
    }
    Set<Long> stored = new HashSet<>(storedTopicIds);
    stored.remove(null);
    boolean topicsChange = nonNull(requestedTopicIds)
        && !stored.equals(new HashSet<>(requestedTopicIds));
    if (!storedOffline && !topicsChange) {
      return Optional.empty();
    }
    boolean noTopic = nonNull(requestedTopicIds)
        ? requestedTopicIds.stream().noneMatch(Objects::nonNull)
        : stored.isEmpty();
    if (!noTopic) {
      return Optional.empty();
    }
    return Optional.of(topicsChange ? "topicIds" : "offline");
  }

  private Set<Long> storedTopicIdsOf(Long agencyId) {
    Set<Long> topicIds = new HashSet<>();
    agencyTopicRepository.findAllByAgencyId(agencyId).stream()
        .map(AgencyTopic::getTopicId).filter(Objects::nonNull).forEach(topicIds::add);
    return topicIds;
  }

  private boolean isWhiteSpotAgency(ValidateAgencyDTO validateAgencyDto) {
    int consultingTypeId = obtainConsultingTypeOfAgency(validateAgencyDto);
    var whiteSpotAgencyIdForConsultingType = getWhiteSpotAgencyIdForConsultingType(
        consultingTypeId);
    return nonNull(whiteSpotAgencyIdForConsultingType) && whiteSpotAgencyIdForConsultingType
        .equals(validateAgencyDto.getId());
  }

  private int obtainConsultingTypeOfAgency(ValidateAgencyDTO validateAgencyDto) {
    return agencyRepository.findById(validateAgencyDto.getId())
        .orElseThrow(NotFoundException::new).getConsultingTypeId();
  }

  private Long getWhiteSpotAgencyIdForConsultingType(int consultingTypeId) {
    try {
      var consultingTypeSettings = consultingTypeManager
          .getConsultingTypeSettings(consultingTypeId);
      return obtainCheckedWhiteSpotAgencyId(consultingTypeSettings);
    } catch (MissingConsultingTypeException e) {
      throw new NotFoundException();
    }
  }

  private Long obtainCheckedWhiteSpotAgencyId(
      ExtendedConsultingTypeResponseDTO consultingTypeResponseDTO) {
    return nonNull(consultingTypeResponseDTO.getWhiteSpot()) && nonNull(
        consultingTypeResponseDTO.getWhiteSpot().getWhiteSpotAgencyId())
        ? consultingTypeResponseDTO.getWhiteSpot().getWhiteSpotAgencyId().longValue() : null;
  }

  private boolean hasPostCodeRanges(ValidateAgencyDTO validateAgencyDto) {
    return agencyPostCodeRangeRepository.countAllByAgencyId(validateAgencyDto.getId()) > 0;
  }

  private boolean hasNoConsultant(ValidateAgencyDTO validateAgencyDto) {
    try {
      return this.userAdminService.getConsultantsOfAgency(validateAgencyDto.getId(), 1, 1)
          .isEmpty();
    } catch (Exception e) {
      throw new InternalServerErrorException(
          "Agency activation requires a successful consultant availability check", e);
    }
  }
}
