package de.caritas.cob.agencyservice.api.admin.service.matching;

import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.answerRule;
import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.criteria;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.admin.service.legal.LegalAdminAccessGuard;
import de.caritas.cob.agencyservice.api.exception.httpresponses.AgencyAccessDeniedException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteria;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteriaRepository;
import de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingCriteriaCodec;
import java.util.ArrayList;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AgencyMatchingCriteriaAdminServiceTest {

  private static final Long AGENCY_ID = 12L;

  @InjectMocks
  private AgencyMatchingCriteriaAdminService service;

  @Mock
  private AgencyRepository agencyRepository;

  @Mock
  private AgencyMatchingCriteriaRepository criteriaRepository;

  @Mock
  private LegalAdminAccessGuard accessGuard;

  private final Agency agency = agencyOfTenant(4L);

  @Test
  void getCriteria_Should_ReturnEmptyAllRules_When_NoneStored() {
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(criteriaRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    var result = service.getCriteria(AGENCY_ID);

    assertThat(result.getMatch()).isEqualTo(MatchEnum.ALL);
    assertThat(result.getRules()).isEmpty();
    verify(accessGuard).assertCallerTenantMatches(agency);
  }

  @Test
  void getCriteria_Should_ReturnStoredCriteria() {
    var stored = criteria(MatchEnum.ANY, answerRule("q-reason", "o-relatives"));
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(criteriaRepository.findById(AGENCY_ID)).thenReturn(Optional.of(
        new AgencyMatchingCriteria(AGENCY_ID, AgencyMatchingCriteriaCodec.toJson(stored), null)));

    var result = service.getCriteria(AGENCY_ID);

    assertThat(result.getMatch()).isEqualTo(MatchEnum.ANY);
    assertThat(result.getRules()).hasSize(1);
    assertThat(result.getRules().get(0).getOptionIds()).containsExactly("o-relatives");
    assertThat(result.getRules().get(0).getQuestionVersion()).isEqualTo(1);
  }

  @Test
  void getCriteria_Should_Throw_When_AgencyDoesNotExist() {
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getCriteria(AGENCY_ID)).isInstanceOf(NotFoundException.class);
  }

  @Test
  void updateCriteria_Should_Refuse_When_AgencyBelongsToAnotherTenant() {
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.of(agency));
    doThrow(new AgencyAccessDeniedException()).when(accessGuard).assertCallerTenantMatches(agency);

    assertThatThrownBy(() -> service.updateCriteria(AGENCY_ID, criteria(MatchEnum.ALL)))
        .isInstanceOf(AgencyAccessDeniedException.class);
    verify(criteriaRepository, never()).save(any());
  }

  @Test
  void updateCriteria_Should_Refuse_When_RestrictedAdminDoesNotOwnAgency() {
    doThrow(new AgencyAccessDeniedException()).when(accessGuard)
        .assertRestrictedAdminOwnsAgency(AGENCY_ID);

    assertThatThrownBy(() -> service.updateCriteria(AGENCY_ID, criteria(MatchEnum.ALL)))
        .isInstanceOf(AgencyAccessDeniedException.class);
    verify(criteriaRepository, never()).save(any());
  }

  @Test
  void updateCriteria_Should_Refuse_InvalidCriteria() {
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.of(agency));

    assertThatThrownBy(() -> service.updateCriteria(AGENCY_ID,
        criteria(MatchEnum.ALL, answerRule("q-reason"))))
        .isInstanceOf(BadRequestException.class);
    verify(criteriaRepository, never()).save(any());
  }

  @Test
  void updateCriteria_Should_StoreNormalisedCriteria() {
    when(agencyRepository.findByIdAndDeleteDateNull(AGENCY_ID)).thenReturn(Optional.of(agency));
    var sent = criteria(MatchEnum.ALL, answerRule("q-reason", "o-relatives")
        .topicIds(new ArrayList<>(java.util.List.of(9L))));

    var result = service.updateCriteria(AGENCY_ID, sent);

    var captor = ArgumentCaptor.forClass(AgencyMatchingCriteria.class);
    verify(criteriaRepository).save(captor.capture());
    assertThat(captor.getValue().getAgencyId()).isEqualTo(AGENCY_ID);
    assertThat(captor.getValue().getUpdateDate()).isNotNull();
    assertThat(captor.getValue().getCriteria())
        .contains("\"match\":\"all\"", "\"questionId\":\"q-reason\"", "\"questionVersion\":1")
        .doesNotContain("topicIds");
    assertThat(result.getRules().get(0).getTopicIds()).isNull();
  }

  private static Agency agencyOfTenant(Long tenantId) {
    var agency = new Agency();
    agency.setId(AGENCY_ID);
    agency.setTenantId(tenantId);
    return agency;
  }

  @Test
  void noCriteria_Should_BeAnEmptyAllRuleSet() {
    AgencyMatchingCriteriaDTO empty = AgencyMatchingCriteriaAdminService.noCriteria();
    assertThat(empty.getMatch()).isEqualTo(MatchEnum.ALL);
    assertThat(empty.getRules()).isEmpty();
  }
}
