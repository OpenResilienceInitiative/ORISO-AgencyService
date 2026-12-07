package de.caritas.cob.agencyservice.api.service.matching;

import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.model.AgencyMatchRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchResponseDTO;
import de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteria;
import de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteriaRepository;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * "Beratungsstelle waehlen" (ADR-040 decisions 9 to 12): the agencies of the topic, and of the
 * postcode when given, whose own criteria hold. The request carries answers that may never be
 * stored, so nothing of it is persisted or logged here.
 */
@Service
@RequiredArgsConstructor
public class AgencyMatchService {

  private static final Pattern POSTCODE = Pattern.compile("\\d{5}");

  private final @NonNull AgencyService agencyService;
  private final @NonNull AgencyMatchingCriteriaRepository criteriaRepository;

  @Value("${multitenancy.enabled}")
  private boolean multitenancy;

  @Value("${feature.multitenancy.with.single.domain.enabled}")
  private boolean multitenancyWithSingleDomain;

  public AgencyMatchResponseDTO match(AgencyMatchRequestDTO request) {
    if (request == null || request.getTopicId() == null || request.getTopicId() <= 0) {
      throw new BadRequestException("Matching needs a topic.");
    }
    var candidates = agencyService.getAgenciesForMatching(postcodeOf(request),
        request.getTopicId());
    var matching = matchingCandidates(candidates, request);
    if (matching.isEmpty() && !candidates.isEmpty()) {
      return new AgencyMatchResponseDTO(new ArrayList<>(candidates), true);
    }
    return new AgencyMatchResponseDTO(new ArrayList<>(matching), false);
  }

  /** UserService calls as the technical user (tenant 0) and names the Traeger it registers for. */
  public AgencyMatchResponseDTO matchForTenant(AgencyMatchRequestDTO request, Long tenantId) {
    if (tenantId == null || !multitenancy || multitenancyWithSingleDomain) {
      return match(request);
    }
    var callerTenant = TenantContext.getCurrentTenant();
    TenantContext.setCurrentTenant(tenantId);
    try {
      return match(request);
    } finally {
      TenantContext.setCurrentTenant(callerTenant);
    }
  }

  private List<FullAgencyResponseDTO> matchingCandidates(List<FullAgencyResponseDTO> candidates,
      AgencyMatchRequestDTO request) {
    if (candidates.isEmpty()) {
      return List.of();
    }
    var ids = candidates.stream().map(FullAgencyResponseDTO::getId).filter(Objects::nonNull)
        .toList();
    Map<Long, AgencyMatchingCriteria> criteriaByAgency = criteriaRepository.findAllById(ids)
        .stream()
        .collect(Collectors.toMap(AgencyMatchingCriteria::getAgencyId, Function.identity()));
    var tickedTopics = request.getTopicIds() == null ? List.<Long>of() : request.getTopicIds();
    return candidates.stream()
        .filter(candidate -> holds(criteriaByAgency.get(candidate.getId()), request.getAnswers(),
            request.getQuestionVersions(), tickedTopics))
        .toList();
  }

  private static boolean holds(AgencyMatchingCriteria stored, Map<String, List<String>> answers,
      Map<String, Integer> questionVersions, List<Long> tickedTopics) {
    if (stored == null) {
      return true;
    }
    return AgencyMatchingCriteriaCodec.fromJson(stored.getAgencyId(), stored.getCriteria())
        .map(criteria -> AgencyMatchingRules.holds(criteria, answers, questionVersions,
            tickedTopics))
        .orElse(false);
  }

  private static Optional<String> postcodeOf(AgencyMatchRequestDTO request) {
    var postcode = request.getPostcode();
    if (postcode == null || postcode.isBlank()) {
      return Optional.empty();
    }
    if (!POSTCODE.matcher(postcode.trim()).matches()) {
      throw new BadRequestException("The postcode must have five digits.");
    }
    return Optional.of(postcode.trim());
  }
}
