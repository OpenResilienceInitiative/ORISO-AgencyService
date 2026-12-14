package de.caritas.cob.agencyservice.api.controller;

import static java.util.Optional.ofNullable;

import de.caritas.cob.agencyservice.api.model.AgencyResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyContactDetailsDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatrixCredentialsDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatchResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyTopicsDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentLegalContentDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentLegalDTO;
import de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.service.DepartmentLegalService;
import de.caritas.cob.agencyservice.api.service.legal.ResolvedLegalText;
import de.caritas.cob.agencyservice.api.service.TopicEnrichmentService;
import de.caritas.cob.agencyservice.api.service.matching.AgencyMatchService;
import de.caritas.cob.agencyservice.generated.api.controller.AgenciesApi;
import io.swagger.annotations.Api;
import de.caritas.cob.agencyservice.api.statistics.AgencyStatisticsNameDTO;
import de.caritas.cob.agencyservice.api.statistics.AgencyStatisticsNamesService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for agency API requests
 */
@RestController
@Api(tags = "agency-controller")
@RequiredArgsConstructor
public class AgencyController implements AgenciesApi {

  private final @NonNull AgencyService agencyService;
  private final @NonNull TopicEnrichmentService topicEnrichmentService;
  private final @NonNull DepartmentLegalService departmentLegalService;
  private final @NonNull AgencyStatisticsNamesService agencyStatisticsNamesService;
  private final @NonNull AgencyMatchService agencyMatchService;

  /**
   * Beratungsstelle names for the platform statistics panel (ORISO-UserService#1666); exposed as
   * {@code /service/agencies/statistics/names} through the agency rewrite ingress.
   */
  @GetMapping("/agencies/statistics/names")
  @PreAuthorize("@statisticsNamesAuthorization.mayReadNames()")
  public ResponseEntity<List<AgencyStatisticsNameDTO>> getAgencyStatisticsNames() {
    return ResponseEntity.ok(agencyStatisticsNamesService.findNames());
  }

  @Override
  public ResponseEntity<AgencyMatchResponseDTO> matchAgencies(
      AgencyMatchRequestDTO agencyMatchRequestDTO) {
    return ResponseEntity.ok(agencyMatchService.match(agencyMatchRequestDTO));
  }

  /** The UserService re-check at registration (ADR-040 decision 10), as the technical user. */
  @PostMapping("/internal/agencies/match")
  public ResponseEntity<AgencyMatchResponseDTO> matchAgenciesInternal(
      @Valid @RequestBody AgencyMatchRequestDTO agencyMatchRequestDTO,
      @RequestParam(required = false) Long tenantId) {
    return ResponseEntity.ok(agencyMatchService.matchForTenant(agencyMatchRequestDTO, tenantId));
  }

  @GetMapping("/internal/agencies/{agencyId}/matrix-service-account")
  public ResponseEntity<AgencyMatrixCredentialsDTO> getAgencyMatrixCredentials(
      @PathVariable Long agencyId) {
    return agencyService
        .getMatrixCredentials(agencyId)
        .map(credentials -> new ResponseEntity<>(credentials, HttpStatus.OK))
        .orElseGet(() -> new ResponseEntity<>(HttpStatus.NOT_FOUND));
  }

  @GetMapping("/internal/agencies/{agencyId}/contact-details")
  public ResponseEntity<AgencyContactDetailsDTO> getAgencyContactDetails(
      @PathVariable Long agencyId, @RequestParam Long tenantId) {
    return agencyService
        .getContactDetails(agencyId, tenantId)
        .map(details -> new ResponseEntity<>(details, HttpStatus.OK))
        .orElseGet(() -> new ResponseEntity<>(HttpStatus.NOT_FOUND));
  }

  @PostMapping("/internal/agencies/{agencyId}/matrix-service-account")
  public ResponseEntity<AgencyMatrixCredentialsDTO> provisionAgencyMatrixCredentials(
      @PathVariable Long agencyId) {
    return agencyService
        .provisionMatrixCredentials(agencyId)
        .map(credentials -> new ResponseEntity<>(credentials, HttpStatus.OK))
        .orElseGet(() -> new ResponseEntity<>(HttpStatus.ACCEPTED));
  }

  /**
   * Gets a randomly sorted list of AgencyResponseDTOs (from database) and returns the list and a
   * 200 OK on success depending on the post code that is given via query parameter.
   *
   * @param postcode       the postcode for regarding agencies
   * @param consultingType the type used to filter the agencies
   * @param topicId        the (optional) main topicId to filter the agencies
   * @return the List of agencies with information
   */
  @Override
  public ResponseEntity<List<FullAgencyResponseDTO>> getAgencies(
      @RequestParam Integer consultingType, @RequestParam(required = false) String postcode,
      @RequestParam(value = "topicId", required = false) Integer topicId,
      @RequestParam(value = "age", required = false) Integer age,
      @RequestParam(value = "gender", required = false) String gender,
      @RequestParam(value = "counsellingRelation", required = false) String counsellingRelation
  ) {

    var agencies = agencyService.getAgencies(Optional.ofNullable(postcode), consultingType,
        ofNullable(topicId), ofNullable(age), ofNullable(gender), ofNullable(counsellingRelation));

    // Return an empty array instead of 204 to keep frontend flow stable on topics without matches.
    return new ResponseEntity<>(agencies, HttpStatus.OK);
  }

  @Override
  public ResponseEntity<List<FullAgencyResponseDTO>> getTenantAgencies(String postcode,
      Integer topicId) {

    var agencies = agencyService.getAgencies(postcode, topicId);

    // Return an empty array instead of 204 to keep frontend flow stable on topics without matches.
    return new ResponseEntity<>(agencies, HttpStatus.OK);
  }

  /**
   * Returns information of the provided agencies.
   *
   * @param agencyIds the List of agency IDs
   * @return the List of agencies with information
   */
  @Override
  public ResponseEntity<List<AgencyResponseDTO>> getAgenciesByIds(
      @PathVariable("agencyIds") List<Long> agencyIds) {

    var agencies = agencyService.getAgencies(agencyIds);

    return new ResponseEntity<>(agencies, HttpStatus.OK);
  }

  /**
   * Returns all agencies by given consulting type id.
   *
   * @param consultingTypeId the consulting type id (required)
   * @return the list of agencies
   */
  @Override
  public ResponseEntity<List<AgencyResponseDTO>> getAgenciesByConsultingType(
      Integer consultingTypeId) {

    var agencies = this.agencyService.getAgencies(consultingTypeId);

    return new ResponseEntity<>(agencies, HttpStatus.OK);
  }

  /**
   * Returns the published legal texts (data privacy policy + imprint) of a department (agency ×
   * topic) for end users. Draft or never-authored texts come back as {@code null} content — drafts
   * are never exposed here.
   *
   * @param agencyId the agency id
   * @param topicId  the topic id
   * @return the department's published legal texts
   */
  @Override
  public ResponseEntity<DepartmentLegalDTO> getDepartmentLegal(Long agencyId, Long topicId) {
    var view = departmentLegalService.getPublishedDepartmentLegal(agencyId, topicId);
    var response =
        new DepartmentLegalDTO()
            .dpp(toContentDto(view.dpp()))
            .imprint(toContentDto(view.imprint()));
    return new ResponseEntity<>(response, HttpStatus.OK);
  }

  /**
   * Maps one resolved text onto the public response. The level and the version id travel with the
   * wording: the level because a legal document without one is not a statement anyone can act on
   * (ADR-021 decision 1), and the version id because it is what ORISO-UserService pins a recorded
   * consent to ({@code session.consented_legal_version_id}, ADR-022 decision 2).
   */
  private DepartmentLegalContentDTO toContentDto(ResolvedLegalText resolved) {
    if (resolved == null) {
      return new DepartmentLegalContentDTO();
    }
    return new DepartmentLegalContentDTO()
        .content(resolved.content())
        .consentText(resolved.consentText())
        .sourceLevel(
            resolved.sourceLevel() == null
                ? null
                : DepartmentLegalContentDTO.SourceLevelEnum.fromValue(
                    resolved.sourceLevel().name()))
        .versionId(resolved.versionId());
  }

  /**
   * Public: the ids of the topics with at least one online, non-deleted agency of an active
   * Träger, so registration offers only topics that can be served. Not enriched, because the
   * topic names come from the public topic endpoint.
   *
   * @return the topic ids, empty when none is available
   */
  @Override
  public ResponseEntity<List<Integer>> getAvailableAgencyTopicIds() {
    return ResponseEntity.ok(agencyService.getAvailableTopicIdsForRegistration());
  }

  /**
   * Returns all the topics from all the agencies of a specific tenant
   *
   * @return lest of topics
   */
  @Override
  public ResponseEntity<List<AgencyTopicsDTO>> getAgenciesTopics() {

    var topics = this.agencyService.getAgenciesTopics();
    var enrichedTopics = topicEnrichmentService.enrichTopicIdsWithTopicData(topics);

    return enrichedTopics.isEmpty() ? new ResponseEntity<>(HttpStatus.NO_CONTENT)
        : new ResponseEntity<>(enrichedTopics, HttpStatus.OK);
  }
}
