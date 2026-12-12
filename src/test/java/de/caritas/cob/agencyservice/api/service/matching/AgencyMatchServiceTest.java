package de.caritas.cob.agencyservice.api.service.matching;

import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.answerRule;
import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.criteria;
import static de.caritas.cob.agencyservice.api.service.matching.AgencyMatchingRulesTest.topicsRule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO.MatchEnum;
import de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteria;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteriaRepository;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AgencyMatchServiceTest {

  @InjectMocks
  private AgencyMatchService agencyMatchService;

  @Mock
  private AgencyService agencyService;

  @Mock
  private AgencyMatchingCriteriaRepository criteriaRepository;

  @AfterEach
  void clearTenant() {
    TenantContext.clear();
  }

  @Test
  void match_Should_KeepAgenciesWithoutCriteriaAndThoseWhoseCriteriaHold() {
    givenCandidates(1L, 2L, 3L);
    when(criteriaRepository.findAllById(List.of(1L, 2L, 3L))).thenReturn(List.of(
        stored(2L, criteria(MatchEnum.ALL, answerRule("q-reason", "o-relatives"))),
        stored(3L, criteria(MatchEnum.ALL, topicsRule(5L)))));

    var response = agencyMatchService.match(request(Map.of("q-reason", List.of("o-relatives")),
        List.of(7L)));

    assertThat(ids(response.getAgencies())).containsExactly(1L, 2L);
    assertThat(response.getFallback()).isFalse();
  }

  @Test
  void match_Should_ReturnAllCandidatesWithFallback_When_NoCriteriaHold() {
    givenCandidates(1L, 2L);
    when(criteriaRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(
        stored(1L, criteria(MatchEnum.ALL, topicsRule(5L))),
        stored(2L, criteria(MatchEnum.ANY, answerRule("q-reason", "o-relatives")))));

    var response = agencyMatchService.match(request(Map.of(), List.of()));

    assertThat(ids(response.getAgencies())).containsExactly(1L, 2L);
    assertThat(response.getFallback()).isTrue();
  }

  @Test
  void match_Should_DropOutdatedAnswerRules_When_QuestionVersionsAreSent() {
    givenCandidates(1L, 2L);
    when(criteriaRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(
        stored(1L, criteria(MatchEnum.ALL, answerRule("q-reason", "o-relatives"))),
        stored(2L, criteria(MatchEnum.ALL,
            answerRule("q-reason", "o-relatives").questionVersion(2)))));
    var answers = Map.of("q-reason", List.of("o-relatives"));

    var current = agencyMatchService.match(
        request(answers, List.of()).questionVersions(Map.of("q-reason", 2)));
    var unversioned = agencyMatchService.match(request(answers, List.of()));

    assertThat(ids(current.getAgencies())).containsExactly(2L);
    assertThat(current.getFallback()).isFalse();
    assertThat(ids(unversioned.getAgencies())).containsExactly(1L, 2L);
    assertThat(unversioned.getFallback()).isFalse();
  }

  @Test
  void match_Should_ReturnEmptyWithoutFallback_When_TopicHasNoAgencies() {
    when(agencyService.getAgenciesForMatching(Optional.empty(), 3)).thenReturn(List.of());

    var response = agencyMatchService.match(request(Map.of(), List.of()));

    assertThat(response.getAgencies()).isEmpty();
    assertThat(response.getFallback()).isFalse();
    verifyNoInteractions(criteriaRepository);
  }

  @Test
  void match_Should_NotHold_When_StoredCriteriaAreUnreadable() {
    givenCandidates(1L, 2L);
    when(criteriaRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(
        new AgencyMatchingCriteria(1L, "{not json", null)));

    var response = agencyMatchService.match(request(Map.of(), List.of()));

    assertThat(ids(response.getAgencies())).containsExactly(2L);
    assertThat(response.getFallback()).isFalse();
  }

  @Test
  void match_Should_SearchWithPostcode_When_Given() {
    when(agencyService.getAgenciesForMatching(Optional.of("12345"), 3)).thenReturn(List.of());

    agencyMatchService.match(request(Map.of(), List.of()).postcode(" 12345 "));

    verify(agencyService).getAgenciesForMatching(Optional.of("12345"), 3);
  }

  @Test
  void match_Should_SearchWithoutPostcode_When_Blank() {
    when(agencyService.getAgenciesForMatching(Optional.empty(), 3)).thenReturn(List.of());

    agencyMatchService.match(request(Map.of(), List.of()).postcode(""));

    verify(agencyService).getAgenciesForMatching(Optional.empty(), 3);
  }

  @Test
  void match_Should_Reject_InvalidPostcodeOrMissingTopic() {
    assertThatThrownBy(() -> agencyMatchService.match(
        request(Map.of(), List.of()).postcode("12a45"))).isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> agencyMatchService.match(
        request(Map.of(), List.of()).topicId(null))).isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> agencyMatchService.match(null))
        .isInstanceOf(BadRequestException.class);
    verifyNoInteractions(agencyService);
  }

  @Test
  void matchForTenant_Should_SearchInTheGivenTenantAndRestoreTheCaller() {
    ReflectionTestUtils.setField(agencyMatchService, "multitenancy", true);
    TenantContext.setCurrentTenant(0L);
    var tenantDuringSearch = new AtomicReference<Long>();
    when(agencyService.getAgenciesForMatching(any(), anyInt())).thenAnswer(invocation -> {
      tenantDuringSearch.set(TenantContext.getCurrentTenant());
      return List.of();
    });

    agencyMatchService.matchForTenant(request(Map.of(), List.of()), 12L);

    assertThat(tenantDuringSearch.get()).isEqualTo(12L);
    assertThat(TenantContext.getCurrentTenant()).isZero();
  }

  @Test
  void matchForTenant_Should_KeepTheContext_When_SingleTenant() {
    TenantContext.setCurrentTenant(0L);
    var tenantDuringSearch = new AtomicReference<Long>();
    when(agencyService.getAgenciesForMatching(eq(Optional.empty()), anyInt()))
        .thenAnswer(invocation -> {
          tenantDuringSearch.set(TenantContext.getCurrentTenant());
          return List.of();
        });

    agencyMatchService.matchForTenant(request(Map.of(), List.of()), 12L);

    assertThat(tenantDuringSearch.get()).isZero();
  }

  private void givenCandidates(Long... agencyIds) {
    var candidates = new ArrayList<FullAgencyResponseDTO>();
    for (Long agencyId : agencyIds) {
      candidates.add(new FullAgencyResponseDTO().id(agencyId));
    }
    when(agencyService.getAgenciesForMatching(Optional.empty(), 3)).thenReturn(candidates);
  }

  private static AgencyMatchRequestDTO request(Map<String, List<String>> answers,
      List<Long> topicIds) {
    return new AgencyMatchRequestDTO(3).answers(answers).topicIds(topicIds);
  }

  private static AgencyMatchingCriteria stored(Long agencyId,
      de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO criteria) {
    return new AgencyMatchingCriteria(agencyId, AgencyMatchingCriteriaCodec.toJson(criteria), null);
  }

  private static List<Long> ids(List<FullAgencyResponseDTO> agencies) {
    return agencies.stream().map(FullAgencyResponseDTO::getId).toList();
  }
}
