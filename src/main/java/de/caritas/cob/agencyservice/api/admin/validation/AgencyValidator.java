package de.caritas.cob.agencyservice.api.admin.validation;

import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.ConcreteAgencyValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.annotation.CreateAgencyValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.annotation.UpdateAgencyValidator;
import de.caritas.cob.agencyservice.api.admin.validation.validators.model.ValidateAgencyDTO;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.model.AgencyDTO;
import de.caritas.cob.agencyservice.api.model.UpdateAgencyDTO;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

/**
 * Validator registry for an agency.
 */
@Service
@RequiredArgsConstructor
public class AgencyValidator {

  private final @NonNull ApplicationContext applicationContext;

  private final @NonNull AgencyRepository agencyRepository;

  /**
   * Validates an {@link AgencyDTO}.
   *
   * @param agencyDto (required)
   */
  public void validate(AgencyDTO agencyDto) {
    this.applicationContext
        .getBeansOfType(ConcreteAgencyValidator.class)
        .values()
        .stream()
        .sorted(AnnotationAwareOrderComparator.INSTANCE)
        .filter(c -> c.getClass().isAnnotationPresent(CreateAgencyValidator.class))
        .forEach(validator -> validator.validate(fromAgencyDto(agencyDto)));
  }

  /**
   * Validates an {@link UpdateAgencyDTO}.
   *
   * @param updateAgencyDTO (required)
   */
  public void validate(Long agencyId, UpdateAgencyDTO updateAgencyDTO) {
    this.applicationContext
        .getBeansOfType(ConcreteAgencyValidator.class)
        .values()
        .stream()
        // @Order: access checks first, so a foreign admin gets 403, not a hint about the agency
        .sorted(AnnotationAwareOrderComparator.INSTANCE)
        .filter(c -> c.getClass().isAnnotationPresent(UpdateAgencyValidator.class))
        .forEach(validator -> validator.validate(fromUpdateAgencyDto(agencyId, updateAgencyDTO)));
  }

  private ValidateAgencyDTO fromAgencyDto(AgencyDTO agencyDto) {
    return ValidateAgencyDTO.builder()
        .postcode(agencyDto.getPostcode())
        .consultingType(agencyDto.getConsultingType())
        .demographicsDTO(agencyDto.getDemographics())
        .tenantId(agencyDto.getTenantId())
        // Without this the create path silently dropped the data protection block: the
        // registry ran with dataProtectionDTO == null, so AgencyDataProtectionValidator had
        // nothing to check and the very same payload that an update rejects stored fine as a
        // create.
        .dataProtectionDTO(agencyDto.getDataProtection())
        .build();
  }

  private ValidateAgencyDTO fromUpdateAgencyDto(Long agencyId, UpdateAgencyDTO updateAgencyDTO) {
    var existingAgency = agencyRepository.findById(agencyId)
        .orElseThrow(() -> new BadRequestException("Agency with id " + agencyId + " not found!"));
    return ValidateAgencyDTO.builder()
        .id(agencyId)
        .postcode(updateAgencyDTO.getPostcode())
        .offline(updateAgencyDTO.getOffline())
        .tenantId(existingAgency.getTenantId())
        .demographicsDTO(updateAgencyDTO.getDemographics())
        .dataProtectionDTO(updateAgencyDTO.getDataProtection())
        .topicIds(updateAgencyDTO.getTopicIds())
        .build();
  }
}
