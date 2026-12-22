package de.caritas.cob.agencyservice.api.admin.controller;

import de.caritas.cob.agencyservice.api.admin.service.matching.AgencyMatchingCriteriaAdminService;
import de.caritas.cob.agencyservice.api.model.AgencyMatchingCriteriaDTO;
import de.caritas.cob.agencyservice.api.admin.hallink.RootDTOBuilder;
import de.caritas.cob.agencyservice.api.admin.service.AgencyAdminService;
import de.caritas.cob.agencyservice.api.admin.service.agencyadmincontrol.AgencyAdminControlsFacade;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyAdminFullResponseDTOBuilder;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyAdminSearchService;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySearchFilter;
import de.caritas.cob.agencyservice.api.admin.service.agencypostcoderange.AgencyPostcodeRangeAdminService;
import de.caritas.cob.agencyservice.api.admin.service.casesharing.AgencyCaseSharingChangeFilter;
import de.caritas.cob.agencyservice.api.admin.service.casesharing.AgencyCaseSharingChangeQueryService;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingChangeListDTO;
import de.caritas.cob.agencyservice.api.admin.service.allocation.AgencyIdAllocationService;
import de.caritas.cob.agencyservice.api.admin.service.allocation.AgencyIdStepDirection;
import de.caritas.cob.agencyservice.api.admin.service.department.DepartmentDetailsService;
import de.caritas.cob.agencyservice.api.admin.service.legal.DepartmentDataProtectionService;
import de.caritas.cob.agencyservice.api.admin.service.legal.DepartmentImprintService;
import de.caritas.cob.agencyservice.api.admin.service.legal.AgencyLegalDraftPublicationService;
import de.caritas.cob.agencyservice.api.admin.service.legal.AgencyLegalDraftService;
import de.caritas.cob.agencyservice.api.admin.service.legal.AgencyLegalDraftView;
import de.caritas.cob.agencyservice.api.admin.service.legal.AgencyLegalProposalFacade;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalAdminAccessGuard;
import de.caritas.cob.agencyservice.api.model.AgencyDeletionResultDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalDraftArchiveDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalAdoptRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalAdoptionDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalDismissRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalDistributionDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalProposalDistributionRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalTemplateVersionDTO;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextAdminService;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextVersionAdminService;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.admin.validation.AgencyValidator;
import de.caritas.cob.agencyservice.api.authorization.Authority.AuthorityValue;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.model.AgencyAdminControls;
import de.caritas.cob.agencyservice.api.model.AgencyIdAvailabilityResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyIdReservationRequestDTO;
import de.caritas.cob.agencyservice.api.model.AgencyIdResponseDTO;
import de.caritas.cob.agencyservice.api.model.CreateLegalTextDTO;
import de.caritas.cob.agencyservice.api.model.LegalTextAdminDTO;
import de.caritas.cob.agencyservice.api.model.LegalTextAssignmentDTO;
import de.caritas.cob.agencyservice.api.model.LegalTextVersionDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalDraftDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalDraftPublicationDTO;
import de.caritas.cob.agencyservice.api.model.PublishAgencyLegalDraftDTO;
import de.caritas.cob.agencyservice.api.model.SaveAgencyLegalDraftDTO;
import de.caritas.cob.agencyservice.api.model.UpdateLegalTextDTO;
import de.caritas.cob.agencyservice.api.model.AgencyAdminFullResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyAdminSearchResultDTO;
import de.caritas.cob.agencyservice.api.model.AgencyDTO;
import de.caritas.cob.agencyservice.api.model.AgencyPostcodeRangeResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentDataProtectionContentDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentDetailsDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentDataProtectionDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentDataProtectionResponseDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentImprintContentDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentImprintDTO;
import de.caritas.cob.agencyservice.api.model.DepartmentImprintResponseDTO;
import de.caritas.cob.agencyservice.api.model.PostcodeRangeDTO;
import de.caritas.cob.agencyservice.api.model.RootDTO;
import de.caritas.cob.agencyservice.api.model.Sort;
import de.caritas.cob.agencyservice.api.model.UpdateAgencyDTO;
import de.caritas.cob.agencyservice.generated.api.admin.controller.AgencyadminApi;
import io.opentelemetry.api.trace.Span;
import io.swagger.annotations.Api;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import de.caritas.cob.agencyservice.api.admin.service.AgencyStatusService;
import de.caritas.cob.agencyservice.api.model.AgencyStatusResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyStatusUpdateDTO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller to handle all agency admin requests.
 */
@RestController
@Validated
@Api(tags = "admin-agency-controller")
@RequiredArgsConstructor
@Slf4j
public class AgencyAdminController implements AgencyadminApi {
  private static final int MAX_SEARCH_PAGE_SIZE = 10_000;

  @org.springframework.beans.factory.annotation.Autowired
  private de.caritas.cob.agencyservice.config.security.TaskServiceIdentity taskIdentity;


  /** Fixed wire shape for the ADR-021 version timestamps; see {@code formatVersionTimestamp}. */
  private static final DateTimeFormatter LEGAL_TEXT_VERSION_TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

  private final @NonNull AgencyAdminSearchService agencyAdminSearchService;
  private final @NonNull AgencyPostcodeRangeAdminService agencyPostcodeRangeAdminService;
  private final @NonNull AgencyAdminService agencyAdminService;
  private final @NonNull AgencyValidator agencyValidator;
  private final @NonNull AgencyStatusService agencyStatusService;
  private final @NonNull AgencyAdminControlsFacade agencyAdminControlsFacade;
  private final @NonNull DepartmentDataProtectionService departmentDataProtectionService;
  private final @NonNull DepartmentDetailsService departmentDetailsService;
  private final @NonNull DepartmentImprintService departmentImprintService;
  private final @NonNull LegalTextAdminService legalTextAdminService;
  private final @NonNull LegalTextVersionAdminService legalTextVersionAdminService;
  private final @NonNull AgencyLegalDraftService agencyLegalDraftService;
  private final @NonNull AgencyLegalDraftPublicationService agencyLegalDraftPublicationService;
  private final @NonNull AgencyLegalProposalFacade agencyLegalProposalFacade;
  private final @NonNull LegalAdminAccessGuard legalAdminAccessGuard;
  private final @NonNull AgencyIdAllocationService agencyIdAllocationService;
  private final @NonNull AgencyCaseSharingChangeQueryService agencyCaseSharingChangeQueryService;
  private final @NonNull AgencyMatchingCriteriaAdminService agencyMatchingCriteriaAdminService;

  /**
   * Creates the root hal based navigation entity.
   *
   * @return a entity containing the available navigation hal links
   */
  @Override
  public ResponseEntity<RootDTO> getRoot() {
    var rootDTO = new RootDTOBuilder().buildRootDTO();
    return new ResponseEntity<>(rootDTO, HttpStatus.OK);
  }

  /**
   * Entry point to return one agency.
   *
   * @param agencyId Agency ID (required)
   * @return {@link AgencyAdminFullResponseDTO}
   */
  @Override
  public ResponseEntity<AgencyAdminFullResponseDTO> getAgency(@PathVariable Long agencyId) {
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    return ResponseEntity.ok(this.agencyAdminService.findAgency(agencyId));
  }

  /**
   * Entry point to search for agencies.
   *
   * @param page    Number of page where to start in the query (1 = first page) (required)
   * @param perPage Number of items which are being returned per page (required)
   * @param q       The query parameter to search for: agency name, postcode, city or topic name
   *                (optional)
   * @param excludeDeleted leave soft-deleted agencies out (optional, default false)
   * @param tenantId only agencies of this tenant, within the caller's scope (optional)
   * @return an entity containing the search result
   */
  @Override
  public ResponseEntity<AgencyAdminSearchResultDTO> searchAgencies(
      Integer page, Integer perPage, String q, Boolean excludeDeleted, Long tenantId, Sort sort) {

    if (perPage != null && perPage > MAX_SEARCH_PAGE_SIZE) {
      return ResponseEntity.badRequest().build();
    }

    var agencyAdminSearchResultDTO =
        this.agencyAdminSearchService.searchAgencies(
            q, page, perPage, sort,
            new AgencySearchFilter(Boolean.TRUE.equals(excludeDeleted), tenantId));

    logCompletedSearch();
    return new ResponseEntity<>(agencyAdminSearchResultDTO, HttpStatus.OK);
  }

  /**
   * Log of changes of the centres' effective case sharing model (ORISO-Frontend#2494), newest first.
   * Authority and scope mirror {@link #searchAgencies}: {@code AUTHORIZATION_SEARCH_AGENCIES} in
   * the security config, and the search's tenant and restricted-admin predicate in the query.
   *
   * <p>Every filter only narrows that scope; the filter rules are those of the UserService admin
   * logs, see {@link AgencyCaseSharingChangeFilter} (ORISO-Admin#1368).
   *
   * @param agencyId only changes of this agency (optional)
   * @param tenantId only changes of this tenant (optional)
   * @param from Von: ISO date (Europe/Berlin day) or ISO instant with offset (optional)
   * @param to Bis: ISO date (whole day, inclusive) or ISO instant, inclusive to the second
   * @param type sources, repeatable and/or comma-separated, case-insensitive (optional)
   * @param page 0-based page
   * @param perPage entries per page, at most 100
   * @return one page of changes
   */
  @Override
  public ResponseEntity<AgencyCaseSharingChangeListDTO> getAgencyCaseSharingChanges(
      Long agencyId, Long tenantId, String from, String to, List<String> type, Integer page,
      Integer perPage) {
    var filter = AgencyCaseSharingChangeFilter.of(from, to, tenantId, agencyId, type);
    return ResponseEntity.ok(
        agencyCaseSharingChangeQueryService.findChanges(filter, page, perPage));
  }

  private static void logCompletedSearch() {
    var span = Span.current().getSpanContext();
    if (!span.isValid() || !span.isSampled()) {
      return;
    }

    var requestContext = MDC.getCopyOfContextMap();
    try {
      // The request MDC can include a caller-supplied correlation header.
      MDC.setContextMap(
          Map.of("traceId", span.getTraceId(), "spanId", span.getSpanId()));
      log.info("Agency admin search completed");
    } finally {
      MDC.setContextMap(requestContext);
    }
  }

  /**
   * Entry point for creating an agency.
   *
   * <p>The Keycloak technical user may create an agency <em>only</em> with a pre-reserved ID. That
   * is the counsellor onboarding path (ORISO-Admin#998): the invitee has no account while the
   * wizard runs, so UserService creates the Beratungsstelle server-to-server as the technical
   * user. The reservation carries the authorisation — an agency admin reserved that exact ID when
   * they wrote the invite — so the technical user can only complete a creation an admin already
   * authorised, never start an arbitrary one.
   *
   * @param agencyDTO (required)
   * @return {@link AgencyAdminSearchService}
   */
  @Override
  @PreAuthorize(
      "hasAuthority('AUTHORIZATION_AGENCY_ADMIN')"
          + " or (hasAuthority('AUTHORIZATION_TECHNICAL_USER')"
          + " and #agencyDTO.reservedAgencyId != null)"
          + " or (@taskServiceIdentity.allows(authentication, 'CONFIG_WIZARD') and #agencyDTO.reservedAgencyId != null and #agencyDTO.reservationToken != null)")
  public ResponseEntity<AgencyAdminFullResponseDTO> createAgency(AgencyDTO agencyDTO) {


    agencyValidator.validate(agencyDTO);
    var agencyAdminFullResponseDTO = agencyAdminService
        .createAgency(agencyDTO);

    return new ResponseEntity<>(agencyAdminFullResponseDTO, HttpStatus.CREATED);
  }

  /**
   * Entry point to check the allocation state of one agency ID (TEN-INV-U2).
   *
   * @param agencyId agency ID to check (required)
   * @return the authoritative {@link AgencyIdAvailabilityResponseDTO}
   */
  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_AGENCY_ADMIN') or @taskServiceIdentity.allows(authentication, 'INVITE_RESERVATIONS')")
  public ResponseEntity<AgencyIdAvailabilityResponseDTO> getAgencyIdAvailability(
      @PathVariable Long agencyId) {
    var status = agencyIdAllocationService.checkAvailability(agencyId);
    var response = new AgencyIdAvailabilityResponseDTO()
        .agencyId(agencyId)
        .status(AgencyIdAvailabilityResponseDTO.StatusEnum.valueOf(status.name()));
    return ResponseEntity.ok(response);
  }

  /**
   * Entry point for free-ID navigation backing the Admin stepper (TEN-INV-U2). Skips assigned
   * and reserved agency IDs.
   *
   * @param fromId the agency ID to step from, exclusive (required)
   * @param direction UP or DOWN (required)
   * @return the next free agency ID, or 404 when none exists in that direction
   */
  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_AGENCY_ADMIN')")
  public ResponseEntity<AgencyIdResponseDTO> getNextFreeAgencyId(Long fromId, String direction) {
    var nextFreeId = agencyIdAllocationService
        .nextFreeId(fromId, parseDirection(direction))
        .orElseThrow(NotFoundException::new);
    return ResponseEntity.ok(new AgencyIdResponseDTO().agencyId(nextFreeId));
  }

  private AgencyIdStepDirection parseDirection(String direction) {
    try {
      return AgencyIdStepDirection.valueOf(direction);
    } catch (IllegalArgumentException e) {
      throw new BadRequestException("direction must be UP or DOWN");
    }
  }

  /**
   * Entry point to reserve an agency ID for an open invite (TEN-INV-U2). AUTO mode (no agencyId
   * in the body) reserves the smallest currently free ID atomically; manual mode reserves exactly
   * the requested ID or answers 409. Reserves agency IDs only — a supplied tenant ID is validated
   * against TenantService, never reserved here (tenant IDs live in TenantService, U1).
   *
   * @param agencyIdReservationRequestDTO (required)
   * @return the reserved agency ID
   */
  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_AGENCY_ADMIN') or @taskServiceIdentity.allows(authentication, 'INVITE_RESERVATIONS')")
  public ResponseEntity<AgencyIdResponseDTO> reserveAgencyId(
      AgencyIdReservationRequestDTO agencyIdReservationRequestDTO) {
    var reservedId = agencyIdAllocationService.reserve(
        agencyIdReservationRequestDTO.getAgencyId(),
        agencyIdReservationRequestDTO.getTenantId());
    return new ResponseEntity<>(new AgencyIdResponseDTO().agencyId(reservedId).token(agencyIdAllocationService.newlyReservedProof(reservedId)),
        HttpStatus.CREATED);
  }

  /**
   * Entry point to release an open agency ID reservation, e.g. when an unconsumed invite is
   * revoked (TEN-INV-U2).
   *
   * <p>The Keycloak technical user (UserService invite cleanup, ORISO-Helm#367) may release only a
   * reservation that was never consumed; agency admins keep the unchanged release.
   *
   * @param agencyId the reserved agency ID (required)
   */
  @Override
  @PreAuthorize(
      "hasAuthority('AUTHORIZATION_AGENCY_ADMIN') or hasAuthority('AUTHORIZATION_TECHNICAL_USER') or @taskServiceIdentity.allows(authentication, 'INVITE_RESERVATIONS')")
  public ResponseEntity<Void> releaseAgencyIdReservation(@PathVariable Long agencyId, String reservationToken) {
    if (taskIdentity.current("INVITE_RESERVATIONS")) {
      agencyIdAllocationService.releaseUnconsumedWithProof(agencyId, reservationToken);
    } else if (authenticatedUserHasAuthority(AuthorityValue.AGENCY_ADMIN)) {
      agencyIdAllocationService.release(agencyId);
    } else {
      agencyIdAllocationService.releaseUnconsumed(agencyId);
    }
    return ResponseEntity.noContent().build();
  }

  private static boolean authenticatedUserHasAuthority(String authority) {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(granted -> authority.equals(granted.getAuthority()));
  }

  @Override
  public ResponseEntity<AgencyMatchingCriteriaDTO> getAgencyMatchingCriteria(Long agencyId) {
    return ResponseEntity.ok(agencyMatchingCriteriaAdminService.getCriteria(agencyId));
  }

  @Override
  public ResponseEntity<AgencyMatchingCriteriaDTO> updateAgencyMatchingCriteria(Long agencyId,
      AgencyMatchingCriteriaDTO agencyMatchingCriteriaDTO) {
    return ResponseEntity.ok(
        agencyMatchingCriteriaAdminService.updateCriteria(agencyId, agencyMatchingCriteriaDTO));
  }

  @Override
  public ResponseEntity<AgencyStatusResponseDTO> getAgencyStatus(@PathVariable Long agencyId) {
    return ResponseEntity.ok(agencyStatusService.getStatus(agencyId));
  }

  @Override
  public ResponseEntity<AgencyStatusResponseDTO> changeAgencyStatus(
      @PathVariable Long agencyId, AgencyStatusUpdateDTO request) {
    return ResponseEntity.ok(agencyStatusService.changeStatus(agencyId, request.getActive()));
  }

  /**
   * Entry point to update a specific agency.
   *
   * @param agencyId        Agency Id (required)
   * @param updateAgencyDTO (required)
   * @return a {@link AgencyAdminFullResponseDTO} entity
   */
  @Override
  public ResponseEntity<AgencyAdminFullResponseDTO> updateAgency(
      @PathVariable Long agencyId, UpdateAgencyDTO updateAgencyDTO) {

    agencyValidator.validate(agencyId, updateAgencyDTO);
    var agencyAdminFullResponseDTO = agencyAdminService
        .updateAgency(agencyId, updateAgencyDTO);

    return ResponseEntity.ok(agencyAdminFullResponseDTO);
  }

  /**
   * Entry point to mark an agency as deleted.
   *
   * @param agencyId Agency Id (required)
   * @return a {@link ResponseEntity} with the status code.
   */
  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_AGENCY_ADMIN')")
  public ResponseEntity<AgencyDeletionResultDTO> deleteAgency(@PathVariable Long agencyId) {
    return ResponseEntity.ok(this.agencyAdminService.deleteAgency(agencyId));
  }

  /**
   * Entry point to get the postcode ranges for a specific agency.
   *
   * @param agencyId Agency Id (required)
   * @return an entity containing the search result
   */
  @Override
  public ResponseEntity<AgencyPostcodeRangeResponseDTO> getAgencyPostcodeRanges(
      @PathVariable Long agencyId) {
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    var postcodeRangesForAgency = this.agencyPostcodeRangeAdminService
        .findPostcodeRangesForAgency(agencyId);
    return ResponseEntity.ok(postcodeRangesForAgency);
  }

  /**
   * Entry point to create a new postcode range for the given agency.
   *
   * @param agencyId         Agency Id (required)
   * @param postcodeRangeDTO {@link PostcodeRangeDTO} (required)
   * @return an entity containing the created postcode range
   */
  @Override
  public ResponseEntity<AgencyPostcodeRangeResponseDTO> createAgencyPostcodeRange(
      @PathVariable Long agencyId, PostcodeRangeDTO postcodeRangeDTO) {
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    return new ResponseEntity<>(
        agencyPostcodeRangeAdminService.createPostcodeRanges(agencyId, postcodeRangeDTO),
        HttpStatus.CREATED);
  }

  /**
   * Entry point to update a postcode range for the given postcode range Id.
   *
   * @param agencyId         Postcode range Id (required)
   * @param postcodeRangeDTO {@link PostcodeRangeDTO} (required)
   * @return an entity containing the updated postcode range
   */
  @Override
  public ResponseEntity<AgencyPostcodeRangeResponseDTO> updateAgencyPostcodeRange(
      @PathVariable Long agencyId, PostcodeRangeDTO postcodeRangeDTO) {
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    var rangeResponseDTO = agencyPostcodeRangeAdminService
        .updatePostcodeRange(agencyId, postcodeRangeDTO);

    return ResponseEntity.ok(rangeResponseDTO);
  }

  /**
   * Entry point to delete an agency postcode range.
   *
   * @param agencyId Postcode range id (required)
   * @return a {@link ResponseEntity} with the status code.
   */
  @Override
  public ResponseEntity<Void> deleteAgencyPostcodeRange(Long agencyId) {
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    this.agencyPostcodeRangeAdminService.deleteAgencyPostcodeRange(agencyId);
    return new ResponseEntity<>(HttpStatus.OK);
  }

  /**
   * Entry point to change the tpe of an agency.
   *
   * @param agencyId             Agency Id (required)
   * @param agencyTypeRequestDTO the dto containing the flag for type change
   * @return a {@link ResponseEntity} with the status code.
   */
  @Override
  public ResponseEntity<Void> changeAgencyType(
      Long agencyId, AgencyTypeRequestDTO agencyTypeRequestDTO) {
    // Like every other change to one agency: a restricted admin only for agencies they administer.
    legalAdminAccessGuard.assertRestrictedAdminOwnsAgency(agencyId);
    this.agencyAdminService.changeAgencyType(agencyId, agencyTypeRequestDTO);
    return new ResponseEntity<>(HttpStatus.OK);
  }

  @Override
  public ResponseEntity<List<AgencyAdminFullResponseDTO>> getAgenciesByTenantId(Long tenantId) {

    var agencies = this.agencyAdminService.getAgenciesByTenantId(tenantId);
    var agenciesResponse = agencies.stream()
        .map(agency -> new AgencyAdminFullResponseDTOBuilder(agency)
            .fromAgency()).toList();

    return new ResponseEntity<>(agenciesResponse, HttpStatus.OK);
  }

  /**
   * Entry point to publish (or draft-save) a department's (Fachbereich = agency × topic) own data
   * privacy policy. Authorisation is scoped to the caller's agencies inside the service (IDOR
   * guard) so a restricted agency admin can only edit its own Fachbereiche.
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @param departmentDataProtectionDTO multilingual content + publish flag
   * @return the resulting {@link DepartmentDataProtectionResponseDTO} publication status
   */
  /**
   * Entry point to read a department's (Fachbereich = agency × topic) own data privacy policy, used
   * to prefill the admin editor. Same agency/tenant scoping as the publish endpoint.
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @return the stored {@link DepartmentDataProtectionContentDTO} content + publication status
   */
  @Override
  public ResponseEntity<DepartmentDataProtectionContentDTO> getDepartmentDataProtection(
      Long agencyId, Long topicId) {
    var view = departmentDataProtectionService.getDepartmentDataPrivacy(agencyId, topicId);
    var response =
        new DepartmentDataProtectionContentDTO()
            .content(view.content())
            .consentText(view.consentText())
            .publicationStatus(
                DepartmentDataProtectionContentDTO.PublicationStatusEnum.fromValue(
                    view.publicationStatus().name()))
            .hasDraft(view.hasDraft())
            .draftSavedAt(formatVersionTimestamp(view.draftSavedAt()));
    return ResponseEntity.ok(response);
  }

  /**
   * Discards a department's pending data privacy policy draft (ORISO-Admin#1724). The published
   * text and its history are untouched; same agency/tenant scoping as the publish endpoint.
   */
  @Override
  public ResponseEntity<Void> discardDepartmentDataProtectionDraft(Long agencyId, Long topicId) {
    departmentDataProtectionService.discardDepartmentDataPrivacyDraft(agencyId, topicId);
    return ResponseEntity.noContent().build();
  }

  @Override
  public ResponseEntity<DepartmentDataProtectionResponseDTO> publishDepartmentDataProtection(
      Long agencyId, Long topicId, DepartmentDataProtectionDTO departmentDataProtectionDTO) {
    var status =
        departmentDataProtectionService.publishDepartmentDataPrivacy(
            agencyId,
            topicId,
            departmentDataProtectionDTO.getContent(),
            departmentDataProtectionDTO.getConsentText(),
            Boolean.TRUE.equals(departmentDataProtectionDTO.getPublish()));
    var response =
        new DepartmentDataProtectionResponseDTO()
            .publicationStatus(
                DepartmentDataProtectionResponseDTO.PublicationStatusEnum.fromValue(status.name()));
    return ResponseEntity.ok(response);
  }

  /**
   * Entry point to read a department's (Fachbereich = agency × topic) own imprint, used to
   * prefill the admin editor. Same agency/tenant scoping as the DPP endpoints (IDOR guard inside
   * the service).
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @return the stored {@link DepartmentImprintContentDTO} content + publication status
   */
  @Override
  public ResponseEntity<DepartmentImprintContentDTO> getDepartmentImprint(
      Long agencyId, Long topicId) {
    var view = departmentImprintService.getDepartmentImprint(agencyId, topicId);
    var response =
        new DepartmentImprintContentDTO()
            .content(view.content())
            .publicationStatus(
                DepartmentImprintContentDTO.PublicationStatusEnum.fromValue(
                    view.publicationStatus().name()))
            .hasDraft(view.hasDraft())
            .draftSavedAt(formatVersionTimestamp(view.draftSavedAt()));
    return ResponseEntity.ok(response);
  }

  /**
   * Discards a department's pending imprint draft (ORISO-Admin#1724). The published imprint and its
   * history are untouched; same agency/tenant scoping as the publish endpoint.
   */
  @Override
  public ResponseEntity<Void> discardDepartmentImprintDraft(Long agencyId, Long topicId) {
    departmentImprintService.discardDepartmentImprintDraft(agencyId, topicId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Entry point to publish (or draft-save) a department's (Fachbereich = agency × topic) own
   * imprint. Authorisation is scoped to the caller's agencies inside the service (IDOR guard) so a
   * restricted agency admin can only edit its own Fachbereiche.
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @param departmentImprintDTO multilingual content + publish flag
   * @return the resulting {@link DepartmentImprintResponseDTO} publication status
   */
  @Override
  public ResponseEntity<DepartmentImprintResponseDTO> publishDepartmentImprint(
      Long agencyId, Long topicId, DepartmentImprintDTO departmentImprintDTO) {
    var status =
        departmentImprintService.publishDepartmentImprint(
            agencyId,
            topicId,
            departmentImprintDTO.getContent(),
            Boolean.TRUE.equals(departmentImprintDTO.getPublish()));
    var response =
        new DepartmentImprintResponseDTO()
            .publicationStatus(
                DepartmentImprintResponseDTO.PublicationStatusEnum.fromValue(status.name()));
    return ResponseEntity.ok(response);
  }

  /**
   * Entry point to read a department's (Fachbereich = agency × topic) contact detail overrides
   * (opening hours, phone extension, floor/location) to prefill the admin form. A {@code null}
   * member means "inherits from the Beratungsstelle". Same agency/tenant scoping as the
   * department legal-text endpoints (IDOR guard inside the service).
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @return the stored {@link DepartmentDetailsDTO} overrides
   */
  @Override
  public ResponseEntity<DepartmentDetailsDTO> getDepartmentDetails(Long agencyId, Long topicId) {
    var view = departmentDetailsService.getDepartmentDetails(agencyId, topicId);
    return ResponseEntity.ok(toDepartmentDetailsDTO(view));
  }

  /**
   * Entry point to store a department's (Fachbereich = agency × topic) contact detail overrides
   * (ORISO-Admin#197). Only overrides are persisted — a null/blank member clears the override so
   * the department inherits the Beratungsstelle value again.
   *
   * @param agencyId Agency Id (Beratungszentrum)
   * @param topicId  Topic Id (Fachbereich)
   * @param departmentDetailsDTO the overrides to store (bean-validated — the generated {@code
   *     AgencyadminApi} interface declares {@code @Valid @RequestBody}, which Spring honours on
   *     this override; re-declaring {@code @Valid} here would be an illegal parameter-constraint
   *     redefinition, HV000151)
   * @return the stored {@link DepartmentDetailsDTO} overrides after the update
   */
  @Override
  public ResponseEntity<DepartmentDetailsDTO> updateDepartmentDetails(
      Long agencyId, Long topicId, DepartmentDetailsDTO departmentDetailsDTO) {
    var view =
        departmentDetailsService.updateDepartmentDetails(
            agencyId,
            topicId,
            departmentDetailsDTO.getOpeningHours(),
            departmentDetailsDTO.getPhoneExtension(),
            departmentDetailsDTO.getFloorLocation());
    return ResponseEntity.ok(toDepartmentDetailsDTO(view));
  }

  private DepartmentDetailsDTO toDepartmentDetailsDTO(
      de.caritas.cob.agencyservice.api.admin.service.department.DepartmentDetailsView view) {
    return new DepartmentDetailsDTO()
        .openingHours(view.openingHours())
        .phoneExtension(view.phoneExtension())
        .floorLocation(view.floorLocation());
  }

  /**
   * Lists the caller tenant's shared legal texts of one kind, each with its "used by N
   * departments" count (ADR-014 legal-text library).
   */
  @Override
  public ResponseEntity<List<LegalTextAdminDTO>> getLegalTexts(String kind) {
    var views = legalTextAdminService.listLegalTexts(LegalTextKind.valueOf(kind));
    return ResponseEntity.ok(views.stream().map(this::toLegalTextAdminDto).toList());
  }

  /** Creates a shared legal text owned by the caller's tenant (ADR-014). */
  @Override
  public ResponseEntity<LegalTextAdminDTO> createLegalText(
      CreateLegalTextDTO createLegalTextDTO) {
    var view =
        legalTextAdminService.createLegalText(
            LegalTextKind.valueOf(createLegalTextDTO.getKind().getValue()),
            createLegalTextDTO.getLabel(),
            createLegalTextDTO.getContent(),
            createLegalTextDTO.getConsentText(),
            Boolean.TRUE.equals(createLegalTextDTO.getPublish()));
    return ResponseEntity.ok(toLegalTextAdminDto(view));
  }

  /** Updates a shared legal text; the change applies to every department referencing it. */
  @Override
  public ResponseEntity<LegalTextAdminDTO> updateLegalText(
      Long legalTextId, UpdateLegalTextDTO updateLegalTextDTO) {
    var view =
        legalTextAdminService.updateLegalText(
            legalTextId,
            updateLegalTextDTO.getLabel(),
            updateLegalTextDTO.getContent(),
            updateLegalTextDTO.getConsentText(),
            // null = preserve the current publication status (see service javadoc)
            updateLegalTextDTO.getPublish());
    return ResponseEntity.ok(toLegalTextAdminDto(view));
  }

  /**
   * Assigns a shared legal text to a department's DPP or imprint slot, or clears the slot (the
   * department falls back to its own inline content_dpp/content_imprint; tenant-level fallback is
   * future work, ADR-014 / #136). IDOR/tenant guards live in the service.
   */
  @Override
  public ResponseEntity<Void> assignDepartmentLegalText(
      Long agencyId, Long topicId, LegalTextAssignmentDTO legalTextAssignmentDTO) {
    legalTextAdminService.assignDepartmentLegalText(
        agencyId,
        topicId,
        LegalTextKind.valueOf(legalTextAssignmentDTO.getKind().getValue()),
        legalTextAssignmentDTO.getLegalTextId());
    return ResponseEntity.noContent().build();
  }

  /**
   * ADR-021 decision 3: the publication history of one department's DPP or imprint, newest first.
   * IDOR/tenant guards live in the service.
   */
  @Override
  public ResponseEntity<List<LegalTextVersionDTO>> getDepartmentLegalTextVersions(
      Long agencyId, Long topicId, String kind) {
    var views =
        legalTextVersionAdminService.listDepartmentVersions(
            agencyId, topicId, parseLegalTextKind(kind));
    return ResponseEntity.ok(views.stream().map(this::toLegalTextVersionDto).toList());
  }

  /**
   * ADR-021 decision 3 on the Beratungsstelle level, which has no publication status: every agency
   * update that changes the stored wording is a publish there.
   */
  @Override
  public ResponseEntity<List<LegalTextVersionDTO>> getAgencyLegalTextVersions(
      Long agencyId, String kind) {
    var views =
        legalTextVersionAdminService.listAgencyVersions(agencyId, parseLegalTextKind(kind));
    return ResponseEntity.ok(views.stream().map(this::toLegalTextVersionDto).toList());
  }

  /**
   * The OpenAPI document constrains {@code kind} to an enum, but the generator emits it as a plain
   * {@code String}, so nothing rejects a bad value before it reaches us. Left to
   * {@code LegalTextKind.valueOf}, a typo raises {@link IllegalArgumentException}, which
   * {@code ApiResponseEntityExceptionHandler} maps to 500 — blaming the server for the caller's
   * mistake and burying it in the error budget. It is a 400, and the message names what is
   * accepted so the caller can fix it without reading the spec.
   */
  private LegalTextKind parseLegalTextKind(String kind) {
    try {
      return LegalTextKind.valueOf(kind);
    } catch (IllegalArgumentException e) {
      throw new BadRequestException("kind must be one of DPP, IMPRINT");
    }
  }

  @Override
  public ResponseEntity<AgencyLegalDraftDTO> getAgencyLegalDraft(Long agencyId, String kind) {
    return ResponseEntity.ok(
        toAgencyLegalDraftDto(
            agencyLegalDraftService.get(agencyId, parseLegalTextKind(kind))));
  }

  @Override
  public ResponseEntity<AgencyLegalDraftDTO> saveAgencyLegalDraft(
      Long agencyId, String kind, SaveAgencyLegalDraftDTO request) {
    return ResponseEntity.ok(
        toAgencyLegalDraftDto(
            agencyLegalDraftService.save(
                agencyId,
                parseLegalTextKind(kind),
                request.getContent(),
                request.getConsentText(),
                request.getRevision())));
  }

  @Override
  public ResponseEntity<Void> deleteAgencyLegalDraft(
      Long agencyId, String kind, String revision) {
    agencyLegalDraftService.delete(agencyId, parseLegalTextKind(kind), revision);
    return ResponseEntity.noContent().build();
  }

  /** ORISO-Admin#1724: one transaction from saved agency-wide draft to the text in force. */
  @Override
  public ResponseEntity<AgencyLegalDraftPublicationDTO> publishAgencyLegalDraft(
      Long agencyId, String kind, PublishAgencyLegalDraftDTO request) {
    var result =
        agencyLegalDraftPublicationService.publish(
            agencyId, parseLegalTextKind(kind), request == null ? null : request.getRevision());
    return ResponseEntity.ok(
        new AgencyLegalDraftPublicationDTO()
            .releasedTopicIds(new java.util.ArrayList<>(result.releasedTopicIds())));
  }

  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_TENANT_ADMIN')")
  public ResponseEntity<AgencyLegalProposalDistributionDTO> distributeAgencyLegalProposal(
      AgencyLegalProposalDistributionRequestDTO request) {
    var outcome = agencyLegalProposalFacade.distribute(request);
    return ResponseEntity.status(outcome.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(outcome.body());
  }

  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_TENANT_ADMIN')")
  public ResponseEntity<List<AgencyLegalTemplateVersionDTO>> getAgencyLegalTemplateHistory(
      String kind, Long tenantId) {
    return ResponseEntity.ok(agencyLegalProposalFacade.templateHistory(kind, tenantId));
  }

  @Override
  public ResponseEntity<List<AgencyLegalProposalDTO>> getAgencyLegalProposals(
      Long agencyId, String kind) {
    return ResponseEntity.ok(agencyLegalProposalFacade.list(agencyId, kind));
  }

  @Override
  public ResponseEntity<AgencyLegalProposalDTO> getAgencyLegalProposal(
      Long agencyId, Long proposalId) {
    return ResponseEntity.ok(agencyLegalProposalFacade.get(agencyId, proposalId));
  }

  @Override
  public ResponseEntity<AgencyLegalProposalDTO> dismissAgencyLegalProposal(
      Long agencyId, Long proposalId, AgencyLegalProposalDismissRequestDTO request) {
    return ResponseEntity.ok(agencyLegalProposalFacade.dismiss(agencyId, proposalId, request));
  }

  @Override
  public ResponseEntity<AgencyLegalProposalAdoptionDTO> adoptAgencyLegalProposal(
      Long agencyId, Long proposalId, AgencyLegalProposalAdoptRequestDTO request) {
    return ResponseEntity.ok(agencyLegalProposalFacade.adopt(agencyId, proposalId, request));
  }

  @Override
  public ResponseEntity<List<AgencyLegalDraftArchiveDTO>> getAgencyLegalDraftArchives(
      Long agencyId, String kind) {
    return ResponseEntity.ok(agencyLegalProposalFacade.archives(agencyId, kind));
  }

  @Override
  public ResponseEntity<AgencyLegalDraftArchiveDTO> getAgencyLegalDraftArchive(
      Long agencyId, Long archiveId) {
    return ResponseEntity.ok(agencyLegalProposalFacade.archive(agencyId, archiveId));
  }

  private AgencyLegalDraftDTO toAgencyLegalDraftDto(AgencyLegalDraftView view) {
    return new AgencyLegalDraftDTO()
        .kind(AgencyLegalDraftDTO.KindEnum.fromValue(view.kind().name()))
        .content(view.content())
        .consentText(view.consentText())
        .revision(view.revision())
        .savedAt(formatVersionTimestamp(view.savedAt()))
        .originProposalId(view.originProposalId())
        .replaceTopicIds(new java.util.ArrayList<>(view.replaceTopicIds()));
  }

  /** One archived version, verbatim; authorised against the version's stored owner. */
  @Override
  public ResponseEntity<LegalTextVersionDTO> getLegalTextVersion(Long versionId) {
    return ResponseEntity.ok(
        toLegalTextVersionDto(legalTextVersionAdminService.getVersion(versionId)));
  }

  private LegalTextVersionDTO toLegalTextVersionDto(
      de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextVersionView view) {
    return new LegalTextVersionDTO()
        .id(view.id())
        .kind(LegalTextVersionDTO.KindEnum.fromValue(view.kind().name()))
        .ownerLevel(LegalTextVersionDTO.OwnerLevelEnum.fromValue(view.ownerLevel().name()))
        .ownerId(view.ownerId())
        .content(view.content())
        .consentText(view.consentText())
        .publishedAt(formatVersionTimestamp(view.publishedAt()))
        .publishedBy(view.publishedBy())
        .supersededAt(formatVersionTimestamp(view.supersededAt()));
  }

  /**
   * The version timestamps go on the wire in one fixed shape, always 19 characters.
   *
   * <p>{@code LocalDateTime.toString()} drops the seconds when they are zero and appends fractional
   * seconds when they are not, so the same field arrived as {@code 2026-05-01T09:00} or
   * {@code 2026-08-16T13:12:08} depending on the value — enough to break a strict parser or any
   * consumer comparing the strings. {@code published_at}/{@code superseded_at} are MariaDB
   * {@code datetime} columns with no sub-second precision, so pinning the pattern to whole seconds
   * discards nothing that survives a round-trip.
   *
   * <p>Deliberately a formatted {@code String} and not an OpenAPI {@code format: date-time} field:
   * these are offset-less {@link LocalDateTime}s, and declaring them as date-time is what broke
   * ORISO-UserService #872/#874 under the Jackson 3 tightening.
   */
  private String formatVersionTimestamp(LocalDateTime timestamp) {
    return timestamp == null ? null : LEGAL_TEXT_VERSION_TIMESTAMP.format(timestamp);
  }

  private LegalTextAdminDTO toLegalTextAdminDto(
      de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextAdminView view) {
    return new LegalTextAdminDTO()
        .id(view.id())
        .kind(LegalTextAdminDTO.KindEnum.fromValue(view.kind().name()))
        .label(view.label())
        .content(view.content())
        .consentText(view.consentText())
        .publicationStatus(
            LegalTextAdminDTO.PublicationStatusEnum.fromValue(view.publicationStatus().name()))
        .usageCount(view.usageCount());
  }

  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_GET_ALL_AGENCIES')")
  public ResponseEntity<AgencyAdminControls> getAgencyAdminControls() {
    return new ResponseEntity<>(agencyAdminControlsFacade.getAgencyAdminControls(), HttpStatus.OK);
  }

  @Override
  @PreAuthorize("hasAuthority('AUTHORIZATION_GET_ALL_AGENCIES')")
  public ResponseEntity<AgencyAdminControls> updateAgencyAdminControls(
      AgencyAdminControls agencyAdminControls) {
    return new ResponseEntity<>(
        agencyAdminControlsFacade.updateAgencyAdminControls(agencyAdminControls), HttpStatus.OK);
  }

}
