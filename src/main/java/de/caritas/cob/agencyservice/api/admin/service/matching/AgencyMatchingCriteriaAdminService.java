package de.caritas.cob.agencyservice.api.admin.service.matching;

import de.caritas.cob.agencyservice.api.admin.service.legal.LegalAdminAccessGuard;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteria;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteriaRepository;
import de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingCriteriaCodec;
import de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingCriteriaValidator;
import java.time.LocalDateTime;
import java.util.ArrayList;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A centre's matching criteria (ADR-040 decision 11), guarded like editing the centre. */
@Service
@RequiredArgsConstructor
public class AgencyMatchingCriteriaAdminService {

  private final @NonNull AgencyRepository agencyRepository;
  private final @NonNull AgencyMatchingCriteriaRepository criteriaRepository;
  private final @NonNull LegalAdminAccessGuard accessGuard;

  @Transactional(readOnly = true)
  public AgencyMatchingCriteriaDTO getCriteria(Long agencyId) {
    assertMayEdit(agencyId);
    return criteriaRepository.findById(agencyId)
        .flatMap(stored -> AgencyMatchingCriteriaCodec.fromJson(agencyId, stored.getCriteria()))
        .orElseGet(AgencyMatchingCriteriaAdminService::noCriteria);
  }

  @Transactional
  public AgencyMatchingCriteriaDTO updateCriteria(Long agencyId,
      AgencyMatchingCriteriaDTO criteria) {
    assertMayEdit(agencyId);
    var validated = AgencyMatchingCriteriaValidator.validated(criteria);
    criteriaRepository.save(AgencyMatchingCriteria.builder()
        .agencyId(agencyId)
        .criteria(AgencyMatchingCriteriaCodec.toJson(validated))
        .updateDate(LocalDateTime.now())
        .build());
    return validated;
  }

  private void assertMayEdit(Long agencyId) {
    accessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    var agency = agencyRepository.findByIdAndDeleteDateNull(agencyId)
        .orElseThrow(NotFoundException::new);
    accessGuard.assertCallerTenantMatches(agency);
  }

  static AgencyMatchingCriteriaDTO noCriteria() {
    return new AgencyMatchingCriteriaDTO(MatchEnum.ALL, new ArrayList<>());
  }
}
