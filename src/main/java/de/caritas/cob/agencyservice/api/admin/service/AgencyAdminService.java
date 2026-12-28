package de.caritas.cob.agencyservice.api.admin.service;

import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_CONTAINS_NO_TOPICS;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_LEGAL_TEXTS_MISSING;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_IS_ALREADY_DEFAULT_AGENCY;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_IS_ALREADY_TEAM_AGENCY;
import static de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO.AgencyTypeEnum.TEAM_AGENCY;
import static de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO.AgencyTypeEnum.DEFAULT_AGENCY;
import static java.util.Objects.nonNull;
import static org.apache.commons.lang3.Validate.notNull;

import com.google.common.base.Joiner;
import de.caritas.cob.agencyservice.api.admin.validation.validators.AgencyOfflineStatusValidator;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InvalidOfflineStatusException;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyAdminFullResponseDTOBuilder;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.admin.service.allocation.AgencyIdAllocationService;
import de.caritas.cob.agencyservice.api.admin.service.agencyadmincontrol.AgencyAdminControlsService;
import de.caritas.cob.agencyservice.api.admin.service.casesharing.AgencyCaseSharingChangeRecorder;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyTopicEnrichmentService;
import de.caritas.cob.agencyservice.api.admin.service.agency.DataProtectionConverter;
import de.caritas.cob.agencyservice.api.admin.service.agency.DemographicsConverter;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ConflictException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.model.AgencyAdminFullResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyDTO;
import de.caritas.cob.agencyservice.api.model.AgencyDeletionResultDTO;
import de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO;
import de.caritas.cob.agencyservice.api.admin.service.legal.ConsentTextService;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalContentSanitizer;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextVersionService;
import de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate;
import de.caritas.cob.agencyservice.api.model.AgencyLegalContentDTO;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextLevel;
import de.caritas.cob.agencyservice.api.model.UpdateAgencyDTO;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyTenantUnawareRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource;
import de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode;
import de.caritas.cob.agencyservice.api.service.AppointmentService;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Service class to handle agency admin requests.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgencyAdminService {
  @org.springframework.beans.factory.annotation.Autowired
  private de.caritas.cob.agencyservice.config.security.TaskServiceIdentity taskIdentity;


  @Autowired(required = false)
  private AgencyAvailabilityService availabilityService;

  @jakarta.persistence.PersistenceContext
  private jakarta.persistence.EntityManager entityManager;

  private final @NonNull AgencyRepository agencyRepository;

  private final @NonNull AgencyTenantUnawareRepository agencyTenantUnawareRepository;

  private final @NonNull UserAdminService userAdminService;
  private final @NonNull AgencyDeletionMarker agencyDeletionMarker;
  private final @NonNull DeletionAuditReporter deletionAuditReporter;
  private final @NonNull AgencyTopicMergeService agencyTopicMergeService;
  private final @NonNull AgencyTopicRepository agencyTopicRepository;
  private final @NonNull AppointmentService appointmentService;
  private final @NonNull AgencyService agencyService;
  private final @NonNull AuthenticatedUser authenticatedUser;
  private final @NonNull DataProtectionConverter dataProtectionConverter;
  private final @NonNull AgencyAdminControlsService agencyAdminControlsService;
  private final @NonNull AgencySettingsService agencySettingsService;
  private final @NonNull AgencyIdAllocationService agencyIdAllocationService;
  private final @NonNull TransactionOperations agencyCreationTransaction;
  private final @NonNull LegalContentSanitizer legalContentSanitizer;
  private final @NonNull LegalTextVersionService legalTextVersionService;
  private final @NonNull ConsentTextService consentTextService;
  private final @NonNull OneTopicPerAgencyPolicy oneTopicPerAgencyPolicy;
  private final @NonNull AgencyCaseSharingChangeRecorder caseSharingChangeRecorder;

  @Autowired
  private AgencyTopicEnrichmentService agencyTopicEnrichmentService;

  @Autowired(required = false)
  private DemographicsConverter demographicsConverter;


  @Value("${feature.demographics.enabled}")
  private boolean featureDemographicsEnabled;

  /**
   * Returns the {@link AgencyAdminFullResponseDTO} for the provided agency ID.
   *
   * @param agencyId the agency id
   * @return the created {@link AgencyAdminFullResponseDTO}
   */
  public AgencyAdminFullResponseDTO findAgency(Long agencyId) {
    var agency = findAgencyById(agencyId);
    agencyTopicEnrichmentService.enrichAgencyWithTopics(agency);
    return buildAgencyAdminFullResponse(agency);
  }

  private AgencyAdminFullResponseDTO buildAgencyAdminFullResponse(Agency agency) {
    var response = new AgencyAdminFullResponseDTOBuilder(agency).fromAgency();
    enrichWithSettings(response, agency);
    if (response.getEmbedded() != null) {
      // Standalone callers without authority have an explicit unknown status, never a fake active.
      var availability = availabilityService != null
          ? availabilityService.getAvailability(agency)
          : AgencyAvailabilityService.snapshot(agency, null);
      AgencyAvailabilityService.enrich(response.getEmbedded(), availability);
    }
    return response;
  }

  private void enrichWithSettings(AgencyAdminFullResponseDTO response, Agency agency) {
    if (response.getEmbedded() != null) {
      var settings = agencySettingsService.toSettings(agency.getSettings());
      response.getEmbedded().setSettings(
          agencyAdminControlsService.enrichSettingsWithAgencyAdminControls(
              settings, agency.getTenantId(), agency.isTeamAgency()));
    }
  }

  /**
   * Returns the {@link Agency} for the provided agency ID.
   *
   * <p>Platform-admin contexts (no bound tenant, or the technical tenant sentinel {@code 0L})
   * bypass the tenant-aware repository so that the detail lookup matches what the admin search
   * already exposes. Without this the two paths disagree — the search widens for the same
   * "sees all tenants" signal used here, but the tenant-aware {@code findById} still runs
   * through the Hibernate {@code tenantFilter}, so a Platform Admin can be shown an agency
   * they cannot open (#265).
   *
   * @param agencyId the agency ID
   * @return {@link Agency}
   */
  public Agency findAgencyById(Long agencyId) {
    if (isCrossTenantAdminContext()) {
      return agencyTenantUnawareRepository.findById(agencyId)
          .orElseThrow(NotFoundException::new);
    }
    return agencyRepository.findById(agencyId).orElseThrow(NotFoundException::new);
  }

  private boolean isCrossTenantAdminContext() {
    Long tenantId = authenticatedUser.getTenantId();
    if (tenantId == null) {
      tenantId = TenantContext.getCurrentTenant();
    }
    return tenantId == null || tenantId.equals(0L);
  }

  /**
   * Saves an agency to the database.
   *
   * @param agencyDTO (required)
   * @return an {@link AgencyAdminFullResponseDTO} instance
   */
  public AgencyAdminFullResponseDTO createAgency(AgencyDTO agencyDTO) {
    setDefaultCounsellingRelationsIfEmpty(agencyDTO);
    Agency agency = fromAgencyDTO(agencyDTO);
    setTenantIdOnCreate(agencyDTO, agency);

    var savedAgency = agencyDTO.getReservedAgencyId() == null
        ? saveWithReservationGuard(agency)
        : saveWithReservedId(agency, agencyDTO.getReservedAgencyId(), agencyDTO.getReservationToken());
    agencyService.provisionMatrixCredentials(savedAgency);
    agencyTopicEnrichmentService.enrichAgencyWithTopics(savedAgency);
    this.appointmentService.syncAgencyDataToAppointmentService(savedAgency);
    return new AgencyAdminFullResponseDTOBuilder(savedAgency)
        .fromAgency();
  }

  /**
   * TEN-INV-U2 allocation contract: an agency ID reserved by an open invite must never be handed
   * out to another agency. The ID sequence knows nothing about reservations, so the agency
   * insert and the reservation guard share one transaction: the guard inserts (and removes
   * again) a reservation row for the generated ID, letting the primary key of
   * {@code agency_id_reservation} arbitrate creation-vs-reservation races at the database level
   * instead of relying on a check-then-act sequence. A conflict rolls the agency row back —
   * no compensation logic involved. Invite consumption flows release/consume their reservation
   * before creating the agency, so they pass this guard.
   */
  private Agency saveWithReservationGuard(Agency agency) {
    return agencyCreationTransaction.execute(status -> {
      var savedAgency = agencyRepository.save(agency);
      agencyIdAllocationService.guardAssignmentAgainstOpenReservations(savedAgency.getId());
      recordCaseSharingAtCreation(savedAgency);
      return savedAgency;
    });
  }

  /**
   * Creation with a pre-reserved ID (counsellor onboarding, ORISO-Admin#998): the invitee's
   * Beratungsstelle must come into existence under exactly the ID the inviting admin reserved,
   * because that ID is already stored on the invite and on every routing decision made with it.
   *
   * <p>One transaction, three steps: the reservation is consumed and the skeleton row written
   * under the reserved ID ({@link AgencyIdAllocationService#claimReservedId}), then the ordinary
   * {@code save()} fills that row — as an UPDATE, since the row now exists — so topics, tenant
   * scoping and every other field follow the same code as a sequence-created agency. A conflict
   * (no open reservation, or the ID assigned concurrently) rolls the whole thing back before any
   * Matrix credential or appointment side effect runs.
   *
   * <p>No {@link AgencyIdAllocationService#guardAssignmentAgainstOpenReservations} here: that
   * guard exists to arbitrate a <em>generated</em> ID against open reservations. On this path the
   * reservation is the thing being consumed, and re-inserting it would collide with itself.
   */
  private Agency saveWithReservedId(Agency agency, Long reservedAgencyId, String proof) {
    return agencyCreationTransaction.execute(status -> {
      if (taskIdentity != null && taskIdentity.current("CONFIG_WIZARD")) {
        agencyIdAllocationService.claimReservedId(reservedAgencyId, agency.getTenantId(), agency.getName(), proof, true);
      } else {
        agencyIdAllocationService.claimReservedId(reservedAgencyId, agency.getTenantId(), agency.getName());
      }
      agency.setId(reservedAgencyId);
      var savedAgency = agencyRepository.save(agency);
      recordCaseSharingAtCreation(savedAgency);
      return savedAgency;
    });
  }

  /** ORISO-Frontend#2494: the log starts with the model a centre is created under. */
  private void recordCaseSharingAtCreation(Agency savedAgency) {
    caseSharingChangeRecorder.recordCreation(
        savedAgency.getId(), savedAgency.getTenantId(),
        ownCaseSharingMode(savedAgency.getSettings()), savedAgency.isTeamAgency());
  }

  private void setTenantIdOnCreate(AgencyDTO agencyDTO, Agency agency) {
    Long effectiveTenantId = authenticatedUser.getTenantId();
    if (effectiveTenantId == null) {
      effectiveTenantId = TenantContext.getCurrentTenant();
    }

    if (effectiveTenantId == null) {
      // A platform admin without a tenant claim keeps the tenant selected in the request.
      agency.setTenantId(agencyDTO.getTenantId());
    } else if (effectiveTenantId.equals(0L)) {
      notNull(agencyDTO.getTenantId());
      agency.setTenantId(agencyDTO.getTenantId());
    } else {
      agency.setTenantId(effectiveTenantId);
    }
  }

  private void setDefaultCounsellingRelationsIfEmpty(AgencyDTO agencyDTO) {
    if (agencyDTO.getCounsellingRelations() == null || agencyDTO.getCounsellingRelations().isEmpty()) {
      agencyDTO.setCounsellingRelations(getAllPossibleCounsellingRelations());
    }
  }

  private List<AgencyDTO.CounsellingRelationsEnum> getAllPossibleCounsellingRelations() {
    return Arrays.stream(AgencyDTO.CounsellingRelationsEnum.values()).toList();

  }

  /**
   * Converts a {@link AgencyDTO} to an {@link Agency}. The attribute "offline" is always set to
   * true, because a newly created agency still has no assigned postcode ranges.
   *
   * @param agencyDTO (required)
   * @return an {@link Agency} instance
   */
  private Agency fromAgencyDTO(AgencyDTO agencyDTO) {

    var agencyBuilder = Agency.builder()
        .name(agencyDTO.getName())
        .description(agencyDTO.getDescription())
        .postCode(agencyDTO.getPostcode())
        .city(agencyDTO.getCity())
        .street(agencyDTO.getStreet())
        .houseNumber(agencyDTO.getHouseNumber())
        .floorBuilding(agencyDTO.getFloorBuilding())
        .country(agencyDTO.getCountry())
        .phone(agencyDTO.getPhone())
        .phoneSecondary(agencyDTO.getPhoneSecondary())
        .email(agencyDTO.getEmail())
        .openingHours(agencyDTO.getOpeningHours())
        .lat(agencyDTO.getLat())
        .lng(agencyDTO.getLng())
        .offline(true)
        .teamAgency(agencyDTO.getTeamAgency())
        .consultingTypeId(agencyDTO.getConsultingType())
        .url(agencyDTO.getUrl())
        .isExternal(agencyDTO.getExternal())
        .counsellingRelations(Joiner.on(",").join(agencyDTO.getCounsellingRelations()))
        .agencyLogo(agencyDTO.getAgencyLogo())
        .createDate(LocalDateTime.now(ZoneOffset.UTC))
        .updateDate(LocalDateTime.now(ZoneOffset.UTC));

    if (featureDemographicsEnabled && agencyDTO.getDemographics() != null) {
      demographicsConverter.convertToEntity(agencyDTO.getDemographics(), agencyBuilder);
    }
    dataProtectionConverter.convertToEntity(agencyDTO.getDataProtection(), agencyBuilder);
    var agencyToCreate = agencyBuilder.build();
    // Counsellors of a new agency start with the strict topic permission.
    agencyToCreate.setSettings(
        agencySettingsService.withNewAgencyDefaults(agencyToCreate.getSettings()));

    List<AgencyTopic> agencyTopics = agencyTopicMergeService.getMergedTopics(agencyToCreate,
        agencyDTO.getTopicIds());
    oneTopicPerAgencyPolicy.check(List.of(), topicIdsOf(agencyTopics));
    agencyToCreate.setAgencyTopics(agencyTopics);

    convertCounsellingRelations(agencyDTO, agencyToCreate);
    return agencyToCreate;
  }

  private static List<Long> topicIdsOf(List<AgencyTopic> agencyTopics) {
    return agencyTopics == null ? List.of()
        : agencyTopics.stream().map(AgencyTopic::getTopicId).toList();
  }

  private void convertCounsellingRelations(AgencyDTO agencyDTO, Agency agencyToCreate) {
    if (agencyDTO.getCounsellingRelations() != null && !agencyDTO.getCounsellingRelations().isEmpty()) {
      agencyToCreate.setCounsellingRelations(joinToCommaSeparatedValues(agencyDTO.getCounsellingRelations()));
    }
  }

  private void convertCounsellingRelations(UpdateAgencyDTO agencyDTO, Agency agencyToUpdate) {
    if (agencyDTO.getCounsellingRelations() != null && !agencyDTO.getCounsellingRelations().isEmpty()) {
      agencyToUpdate.setCounsellingRelations(joinToCommaSeparatedValues(agencyDTO.getCounsellingRelations()));
    }
  }

  private <T> String  joinToCommaSeparatedValues(List<T> counsellingRelationsEnums) {
    return Joiner.on(",").skipNulls().join(counsellingRelationsEnums);
  }

  /**
   * Updates an agency in the database.
   *
   * <p>Transactional because the agency row and its ADR-021 publication history have to move
   * together. Without a transaction spanning both, {@link LegalTextVersionService#recordPublication}
   * opens its own after the agency save has already committed, so a failure writing the snapshot
   * rolls back only the snapshot: the caller sees a 500 for an update that actually succeeded, and
   * the agency is left carrying new legal wording with no history row to say when it came into
   * force — the one thing this history exists to answer. Every sibling publish path
   * ({@code DepartmentImprintService}, {@code DepartmentDataProtectionService},
   * {@code LegalTextAdminService}) is transactional for the same reason.
   *
   * @param agencyId        the id of the agency to update
   * @param updateAgencyDTO {@link UpdateAgencyDTO}
   * @return an {@link AgencyAdminFullResponseDTO} instance
   */
  @Transactional
  public AgencyAdminFullResponseDTO updateAgency(Long agencyId, UpdateAgencyDTO updateAgencyDTO) {
    var agency = agencyRepository.findLockedById(agencyId).orElseThrow(NotFoundException::new);
    // Validation/OSIV may have loaded this entity before another request changed its status.
    // Acquire a fresh snapshot before merging metadata; a lock alone leaves managed fields stale.
    entityManager.refresh(agency, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    assertActiveAgencyKeepsATopic(agency, updateAgencyDTO);
    agencyAdminControlsService.assertSettingsUpdateAllowed(
        agencySettingsService.toSettings(agency.getSettings()), updateAgencyDTO.getSettings(), agency.getTenantId());
    // Read the stored wording before the merge overwrites it: what makes an agency-level save a
    // publish is that the wording CHANGED, and afterwards there is nothing left to compare against.
    final var storedDpp = agency.getContentDpp();
    final var storedConsent = agency.getConsentText();
    final var storedImprint = agency.getContentImprint();
    // ORISO-Frontend#2494: the own case sharing mode before the merge overwrites the stored settings.
    final var storedCaseSharingMode = ownCaseSharingMode(agency.getSettings());
    final var storedTeamAgency = agency.isTeamAgency();
    final var wasOffline = agency.isOffline();
    var updatedAgency = agencyRepository.save(mergeAgencies(agency, updateAgencyDTO));
    // Judged on the merged state, so the request may bring the missing texts itself; the exception
    // rolls the save back. Only going online is refused: an online centre must stay able to save
    // its missing texts.
    if (wasOffline && !updatedAgency.isOffline()
        && !AgencyLegalPublicationGate.isReleased(updatedAgency)) {
      throw new InvalidOfflineStatusException(AGENCY_LEGAL_TEXTS_MISSING);
    }
    alignTeamAgencyWithOwnCaseSharingMode(updatedAgency, storedCaseSharingMode);
    agencyTopicEnrichmentService.enrichAgencyWithTopics(updatedAgency);
    this.appointmentService.syncAgencyDataToAppointmentService(updatedAgency);
    agencyRepository.flush();
    recordAgencyLegalTextVersions(updatedAgency, storedDpp, storedConsent, storedImprint);
    caseSharingChangeRecorder.recordIfEffectiveModelChanged(
        updatedAgency.getId(), updatedAgency.getTenantId(),
        storedCaseSharingMode, storedTeamAgency,
        ownCaseSharingMode(updatedAgency.getSettings()), updatedAgency.isTeamAgency(),
        AgencyCaseSharingChangeSource.AGENCY_SETTINGS);
    return buildAgencyAdminFullResponse(updatedAgency);
  }

  /**
   * The validator ran before the row lock, so a status change committed in between could make
   * its verdict stale (e.g. topicIds=[] racing an activation). Re-check the topic rule against the
   * refreshed status and the current topics while the lock is held.
   */
  private void assertActiveAgencyKeepsATopic(Agency lockedAgency,
      UpdateAgencyDTO updateAgencyDTO) {
    var storedTopicIds = agencyTopicRepository.findAllByAgencyId(lockedAgency.getId()).stream()
        .map(AgencyTopic::getTopicId).toList();
    AgencyOfflineStatusValidator.topicRuleViolation(lockedAgency.isOffline(),
            resolveOfflineForUpdate(lockedAgency, updateAgencyDTO), storedTopicIds,
            updateAgencyDTO.getTopicIds())
        .ifPresent(field -> {
          throw new InvalidOfflineStatusException(AGENCY_CONTAINS_NO_TOPICS, field);
        });
  }

  /**
   * ADR-021 decision 3 on the Beratungsstelle level (level 3).
   *
   * <p>That level deliberately carries <b>no publication status</b> — CONTEXT-legal-documents puts
   * it as "what is stored, applies", and every Fachbereich inherits it until it publishes one of
   * its own. There is consequently no publish button to hang a snapshot on, so <em>a save is a
   * publish here</em>: whatever an agency update leaves stored is the wording in force from that
   * moment, and that is precisely what the history has to record.
   *
   * <p><b>Only an actual change is a publish.</b> Comparing against the previously stored wording
   * is what makes that true, and {@link LegalTextVersionService#recordPublication} deduplicating
   * against the open version is not enough on its own: changeset 0031 deliberately backfills no
   * history, so for every agency that already had legal texts there IS no open version to
   * deduplicate against. The first unrelated update — a phone number, the opening hours — would
   * otherwise snapshot the untouched old wording stamped with the current time and assert that the
   * policy came into force at that moment. A date invented for a document nobody edited is exactly
   * the false evidence #212 refuses to backfill.
   */
  private void recordAgencyLegalTextVersions(
      Agency agency, String storedDpp, String storedConsent, String storedImprint) {
    if (!Objects.equals(storedDpp, agency.getContentDpp())
        || !Objects.equals(storedConsent, agency.getConsentText())) {
      legalTextVersionService.recordPublication(
          LegalTextLevel.AGENCY,
          agency.getId(),
          LegalTextKind.DPP,
          agency.getTenantId(),
          agency.getContentDpp(),
          agency.getConsentText());
    }
    if (!Objects.equals(storedImprint, agency.getContentImprint())) {
      legalTextVersionService.recordPublication(
          LegalTextLevel.AGENCY,
          agency.getId(),
          LegalTextKind.IMPRINT,
          agency.getTenantId(),
          agency.getContentImprint(),
          null);
    }
  }

  private Map<String, String> legalContent(
      UpdateAgencyDTO updateAgencyDTO,
      Function<AgencyLegalContentDTO, Map<String, String>> kind) {
    var content = updateAgencyDTO.getContent();
    return content == null ? null : kind.apply(content);
  }

  /**
   * Absent means untouched — the same rule {@link AgencyTopicMergeService} applies to topics, and
   * for the same reason: an update about a phone number must not be able to wipe a legally
   * required document.
   *
   * <p>An <em>empty</em> map counts as absent, not as "clear it". The generated request model
   * initialises both maps to empty ones, so a client that sends only the imprint is
   * indistinguishable from one that sends an empty privacy policy — treating empty as a deletion
   * would hand exactly the silent-wipe defect this epic removes back to every partial update.
   * Emptying a text is therefore expressed by sending the language key with empty content
   * ({@code {"de": ""}}), which is what an emptied editor produces anyway.
   */
  private String resolveLegalTextForUpdate(String storedContent, Map<String, String> sentContent) {
    return sentContent == null || sentContent.isEmpty()
        ? storedContent
        : legalContentSanitizer.sanitizeToJson(sentContent);
  }

  /**
   * ADR-021 decision 4: the agency-wide consent sentence is a field of the agency-wide DPP, and
   * follows the same "absent keeps, empty clears" rule as the policy itself.
   *
   * <p>The mandatory-token validator always runs on a submitted sentence, because this level has no
   * publication status: what is stored is in force (ADR-021 decision 2 / CONTEXT-legal-documents).
   * There is no draft state in which an incomplete sentence could safely rest here.
   */
  private String resolveConsentTextForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    return consentTextService.resolveForUpdate(
        agency.getConsentText(),
        legalContent(updateAgencyDTO, AgencyLegalContentDTO::getConsentText),
        true);
  }

  private String resolveSettingsForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    if (updateAgencyDTO.getSettings() != null) {
      var settings = agencySettingsService.keepStoredCaseSharingMode(
          agencySettingsService.keepStoredCounsellorTopicPermission(
              updateAgencyDTO.getSettings(), agency.getSettings()),
          agency.getSettings());
      return agencySettingsService.toSettingsJson(
          agencySettingsService.keepStoredLiveChatFurtherCounselling(
              settings, agency.getSettings(),
              authenticatedUser.isTenantSuperAdmin()));
    }
    return agency.getSettings();
  }

  /**
   * Null {@code offline} on update means "leave the stored value", same as other optional
   * update fields. Treating it as required would reject partial payloads with a {@code @NotNull}
   * violation.
   */
  private boolean resolveOfflineForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    return updateAgencyDTO.getOffline() != null
        ? updateAgencyDTO.getOffline()
        : agency.isOffline();
  }

  /**
   * Null {@code openingHours} on update means "leave the stored value", same as {@code offline}
   * and {@code dataProtection}: a partial payload that never mentions the field must not silently
   * wipe it. Clearing the opening hours is expressed by sending an empty string — the same
   * "absent keeps, empty deletes" split {@link #resolveLegalTextForUpdate} documents.
   */
  private String resolveOpeningHoursForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    return updateAgencyDTO.getOpeningHours() != null
        ? updateAgencyDTO.getOpeningHours()
        : agency.getOpeningHours();
  }

  /**
   * Null coordinates on update keep the stored values, same as {@code openingHours}: a partial
   * payload that never mentions {@code lat}/{@code lng} must not silently drop an agency off the
   * map (#278). There is no "clear" form yet — coordinates are corrected by sending new ones.
   */
  private Double resolveLatForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    return updateAgencyDTO.getLat() != null ? updateAgencyDTO.getLat() : agency.getLat();
  }

  private Double resolveLngForUpdate(Agency agency, UpdateAgencyDTO updateAgencyDTO) {
    return updateAgencyDTO.getLng() != null ? updateAgencyDTO.getLng() : agency.getLng();
  }

  /**
   * Null {@code dataProtection} on update keeps the stored contacts. Calling
   * {@link DataProtectionConverter#convertToEntity} with null would nullify them.
   */
  private void applyDataProtectionUpdate(
      Agency agency, UpdateAgencyDTO updateAgencyDTO, Agency.AgencyBuilder agencyBuilder) {
    if (updateAgencyDTO.getDataProtection() != null) {
      dataProtectionConverter.convertToEntity(updateAgencyDTO.getDataProtection(), agencyBuilder);
      return;
    }
    agencyBuilder
        .dataProtectionResponsibleEntity(agency.getDataProtectionResponsibleEntity())
        .dataProtectionOfficerContactData(agency.getDataProtectionOfficerContactData())
        .dataProtectionAlternativeContactData(agency.getDataProtectionAlternativeContactData())
        .dataProtectionAgencyResponsibleContactData(
            agency.getDataProtectionAgencyResponsibleContactData());
  }

  private Agency mergeAgencies(Agency agency, UpdateAgencyDTO updateAgencyDTO) {

    var agencyBuilder = Agency.builder()
        .id(agency.getId())
        .name(updateAgencyDTO.getName())
        .description(updateAgencyDTO.getDescription())
        .postCode(updateAgencyDTO.getPostcode())
        .city(updateAgencyDTO.getCity())
        .street(updateAgencyDTO.getStreet())
        .houseNumber(updateAgencyDTO.getHouseNumber())
        .floorBuilding(updateAgencyDTO.getFloorBuilding())
        .country(updateAgencyDTO.getCountry())
        .phone(updateAgencyDTO.getPhone())
        .phoneSecondary(updateAgencyDTO.getPhoneSecondary())
        .email(updateAgencyDTO.getEmail())
        .openingHours(resolveOpeningHoursForUpdate(agency, updateAgencyDTO))
        .lat(resolveLatForUpdate(agency, updateAgencyDTO))
        .lng(resolveLngForUpdate(agency, updateAgencyDTO))
        .offline(resolveOfflineForUpdate(agency, updateAgencyDTO))
        .teamAgency(agency.isTeamAgency())
        .url(updateAgencyDTO.getUrl())
        .isExternal(updateAgencyDTO.getExternal())
        .createDate(agency.getCreateDate())
        .updateDate(LocalDateTime.now(ZoneOffset.UTC))
        .counsellingRelations(agency.getCounsellingRelations())
        .deleteDate(agency.getDeleteDate())
        .agencyLogo(updateAgencyDTO.getAgencyLogo())
        .matrixUserId(agency.getMatrixUserId())
        .matrixPassword(agency.getMatrixPassword())
        .matrixAccountProvisioned(agency.isMatrixAccountProvisioned())
        .settings(resolveSettingsForUpdate(agency, updateAgencyDTO))
        .contentDpp(
            resolveLegalTextForUpdate(
                agency.getContentDpp(), legalContent(updateAgencyDTO, AgencyLegalContentDTO::getPrivacy)))
        .contentImprint(
            resolveLegalTextForUpdate(
                agency.getContentImprint(),
                legalContent(updateAgencyDTO, AgencyLegalContentDTO::getImpressum)))
        .consentText(resolveConsentTextForUpdate(agency, updateAgencyDTO));

    applyDataProtectionUpdate(agency, updateAgencyDTO, agencyBuilder);

    if (nonNull(updateAgencyDTO.getConsultingType())) {
      agencyBuilder.consultingTypeId(updateAgencyDTO.getConsultingType());
    } else {
      agencyBuilder.consultingTypeId(agency.getConsultingTypeId());
    }

    if (featureDemographicsEnabled && updateAgencyDTO.getDemographics() != null) {
      demographicsConverter.convertToEntity(updateAgencyDTO.getDemographics(), agencyBuilder);
    }

    var agencyToUpdate = agencyBuilder.build();
    convertCounsellingRelations(updateAgencyDTO, agencyToUpdate);

    // Use getMergedTopicsForUpdate so that an update which does not carry topicIds (null) keeps
    // the existing links instead of wiping them; an explicitly empty list still clears them.
    var existingAgencyTopics = agencyTopicRepository.findAllByAgencyId(agency.getId());
    List<AgencyTopic> agencyTopics = agencyTopicMergeService.getMergedTopicsForUpdate(
        agencyToUpdate, existingAgencyTopics, updateAgencyDTO.getTopicIds());
    oneTopicPerAgencyPolicy.check(topicIdsOf(existingAgencyTopics), topicIdsOf(agencyTopics));
    agencyToUpdate.setAgencyTopics(agencyTopics);

    agencyToUpdate.setTenantId(agency.getTenantId());
    return agencyToUpdate;
  }




  /**
   * Changes the type of the agency.
   *
   * @param agencyId      the agency id
   * @param agencyTypeDTO the request dto containing the agency type
   */
  @Transactional
  public void changeAgencyType(Long agencyId, AgencyTypeRequestDTO agencyTypeDTO) {
    var agency = findAgencyById(agencyId);
    entityManager.refresh(agency, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    boolean isTeamAgency = TEAM_AGENCY.equals(agencyTypeDTO.getAgencyType());
    if (isTeamAgency == agency.isTeamAgency()) {
      throw new ConflictException(
          isTeamAgency ? AGENCY_IS_ALREADY_TEAM_AGENCY : AGENCY_IS_ALREADY_DEFAULT_AGENCY);
    }
    this.userAdminService
        .adaptRelatedConsultantsForChange(agencyId, agencyTypeDTO.getAgencyType().getValue());
    boolean storedTeamAgency = agency.isTeamAgency();
    agency.setTeamAgency(isTeamAgency);
    this.agencyRepository.save(agency);
    var ownMode = ownCaseSharingMode(agency.getSettings());
    caseSharingChangeRecorder.recordIfEffectiveModelChanged(
        agency.getId(), agency.getTenantId(), ownMode, storedTeamAgency, ownMode, isTeamAgency,
        AgencyCaseSharingChangeSource.AGENCY_TYPE);
  }

  /**
   * ORISO-Frontend#2494: "Teamberatung" under Funktionszugriff is the only switch the admin offers
   * for team counselling, but UserService decides a team case by the centre's type ({@code
   * teamAgency}), and only the type change marks the counsellors and stamps the running cases. So
   * choosing Teamberatung makes the centre a team centre, and leaving Teamberatung makes it a
   * default centre again, through the same UserService call as {@link #changeAgencyType}. Any other
   * change leaves the type alone: a legacy centre with both on keeps its type. It still has
   * UserService stamp the cases without a model first (ORISO-UserService#1797), so running cases
   * keep the setting they were created under. If UserService refuses, the whole update rolls back.
   */
  private void alignTeamAgencyWithOwnCaseSharingMode(
      Agency agency, AgencyCaseSharingMode storedMode) {
    var ownMode = ownCaseSharingMode(agency.getSettings());
    if (ownMode == storedMode) {
      return;
    }
    boolean team = agency.isTeamAgency();
    if (ownMode == AgencyCaseSharingMode.TEAM_COUNSELLING) {
      team = true;
    } else if (storedMode == AgencyCaseSharingMode.TEAM_COUNSELLING) {
      team = false;
    }
    if (team == agency.isTeamAgency()) {
      userAdminService.stampCaseSharingBeforeSettingChange(agency.getId());
      return;
    }
    // UserService stamps the running cases with the pre-switch mode, which it still reads: this
    // transaction has not committed the new one yet
    userAdminService.adaptRelatedConsultantsForChange(
        agency.getId(), (team ? TEAM_AGENCY : DEFAULT_AGENCY).getValue());
    agency.setTeamAgency(team);
    agencyRepository.save(agency);
  }

  /** The centre's own mode for the case sharing log; unreadable settings never fail a save. */
  private AgencyCaseSharingMode ownCaseSharingMode(String settingsJson) {
    try {
      var settings = agencySettingsService.toSettings(settingsJson);
      return settings == null ? null : settings.getCaseSharingMode();
    } catch (RuntimeException e) {
      log.warn("Stored settings unreadable; case sharing log treats the own mode as unset", e);
      return null;
    }
  }

  /**
   * Deletes an agency with everything that belongs to it (ORISO-Admin#1524, rule 4 of the deletion
   * epic ORISO-Admin#1520: cascade instead of blocking). The agency is taken offline and marked in
   * its own transaction first; then UserService marks its accounts, closes its enquiries, revokes
   * its invitations and stops its group chats, with the deleting admin's token. The nightly jobs
   * remove the rest. Deleting an agency already in deletion repeats only the UserService part,
   * which picks up what was not done before.
   *
   * @param agencyId agency ID
   * @return what UserService did, and what it could not
   */
  public AgencyDeletionResultDTO deleteAgency(Long agencyId) {
    // Existence and the caller's tenant are checked here, before anything is changed.
    findAgencyById(agencyId);
    assertUserServiceWillCascade(agencyId);
    agencyDeletionMarker.mark(agencyId);
    try {
      return AgencyDeletionResults.from(userAdminService.markAgencyContentsForDeletion(agencyId));
    } catch (RestClientException e) {
      log.error("Agency {} is marked, but what belongs to it could not be marked yet", agencyId, e);
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "The agency is offline and marked for deletion; its accounts could not be marked yet",
          e);
    }
  }

  /**
   * Asks UserService for the deletion preview with the caller's token before anything is marked.
   * UserService checks the same role and reach as the cascade, so an admin it would refuse, or a
   * UserService that cannot be reached, leaves the agency untouched instead of offline and marked
   * with nothing else deleted.
   */
  private void assertUserServiceWillCascade(Long agencyId) {
    try {
      userAdminService.getAgencyDeletionPreview(agencyId);
    } catch (HttpClientErrorException.Forbidden | HttpClientErrorException.Unauthorized e) {
      throw new AccessDeniedException("UserService refuses to delete what belongs to this agency");
    } catch (RestClientException e) {
      log.error("Could not ask UserService about deleting agency {}; not deleting it", agencyId, e);
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "Could not check what belongs to the agency", e);
    }
  }

  /**
   * Returns all agencies for the provided tenant ID.
   *
   * <p>The lookup runs through the tenant-unaware repository, so the tenant in the URL is the
   * only filter. A Träger admin may therefore only ask for their own tenant; only the platform
   * admin (tenant {@code 0}) and single-tenant mode (no tenant known) may name any tenant.
   * Without this check a Träger admin of tenant A could list every agency of tenant B.
   *
   * @param tenantId the provided tenantId
   */
  public List<Agency> getAgenciesByTenantId(Long tenantId) {
    assertCallerMayReadTenant(tenantId);
    return this.agencyTenantUnawareRepository.findByTenantId(tenantId);
  }

  private void assertCallerMayReadTenant(Long requestedTenantId) {
    Long callerTenantId = authenticatedUser.getTenantId();
    if (callerTenantId == null) {
      callerTenantId = TenantContext.getCurrentTenant();
    }
    if (callerTenantId == null || callerTenantId.equals(0L)) {
      return;
    }
    if (!callerTenantId.equals(requestedTenantId)) {
      log.warn(
          "Admin user {} (tenant {}) may not list the agencies of tenant {}",
          authenticatedUser.getUserId(),
          callerTenantId,
          requestedTenantId);
      throw new AccessDeniedException(
          "Access denied. Requested tenant does not match the caller's tenant.");
    }
  }
}
