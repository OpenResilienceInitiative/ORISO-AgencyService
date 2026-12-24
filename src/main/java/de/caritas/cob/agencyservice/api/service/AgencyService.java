package de.caritas.cob.agencyservice.api.service;

import static java.util.Objects.nonNull;
import static org.apache.commons.lang3.BooleanUtils.isTrue;

import com.google.common.collect.Lists;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.admin.service.agency.DemographicsConverter;
import de.caritas.cob.agencyservice.api.converter.AgencyCaseSharingResolver;
import de.caritas.cob.agencyservice.api.converter.EffectiveAgencySettingsResolver;
import de.caritas.cob.agencyservice.api.exception.MissingConsultingTypeException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ServiceUnavailableException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.manager.consultingtype.ConsultingTypeManager;
import de.caritas.cob.agencyservice.api.model.AgencyDepartmentDTO;
import de.caritas.cob.agencyservice.api.model.AgencyContactDetailsDTO;
import de.caritas.cob.agencyservice.api.model.AgencyMatrixCredentialsDTO;
import de.caritas.cob.agencyservice.api.model.AgencyResponseDTO;
import de.caritas.cob.agencyservice.api.model.DemographicsDTO;
import de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.ExtendedConsultingTypeResponseDTO;
import de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate;
import de.caritas.cob.agencyservice.api.service.legal.LegalTextInheritanceResolver;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import de.caritas.cob.agencyservice.api.service.legal.DepartmentLegalPublicationState;
import de.caritas.cob.agencyservice.api.service.matrix.MatrixProvisioningService;
import de.caritas.cob.agencyservice.api.service.matrix.AgencyMatrixPasswordCipher;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.ArrayList;

import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.NonNull;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for agencies.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgencyService {

  /** Most centres whose full legal texts are loaded at once for a topic list. */
  private static final int LEGAL_CHECK_BATCH = 100;

  @Qualifier("agencyTenantUnawareRepository")
  @Autowired
  AgencyRepository agencyTenantUnawareRepository;

  private final @NonNull ConsultingTypeManager consultingTypeManager;
  private final @NonNull AgencyRepository agencyRepository;
  private final @NonNull MatrixProvisioningService matrixProvisioningService;

  private final @NonNull AgencyMatrixPasswordCipher matrixPasswordCipher;

  private final @NonNull TenantService tenantService;
  private final @NonNull DemographicsConverter demographicsConverter;

  private final @NonNull CentralDataProtectionTemplateService centralDataProtectionTemplateService;

  private final @NonNull ApplicationSettingsService applicationSettingsService;

  private final @NonNull AgencySettingsService agencySettingsService;

  private final @NonNull LegalTextInheritanceResolver legalTextInheritanceResolver;


  // Enable only after every running and rollback reader understands the completion marker.
  @Value("${service.encryption.agency-matrix-identity-only:false}")
  private boolean matrixIdentityOnly;

  @Value("${feature.demographics.enabled}")
  private boolean demographicsFeatureEnabled;

  @Value("${multitenancy.enabled}")
  private boolean multitenancy;

  @Value("${feature.multitenancy.with.single.domain.enabled}")
  private boolean multitenancyWithSingleDomain;

  private static final String DB_POSTCODES_ERROR = "Database error while getting postcodes";

  /**
   * Returns a list of {@link AgencyResponseDTO} which match the provided
   * agencyIds.
   *
   * @param agencyIds the ids of requested agencies
   * @return a list containing regarding agencies
   */
  public List<AgencyResponseDTO> getAgencies(List<Long> agencyIds) {
    return convertToAgencyResponses(getAgencyRepositoryForSearch().findByIdIn(agencyIds));
  }

  /**
   * Returns a list of {@link AgencyResponseDTO} which match the provided
   * consulting type.
   *
   * @param consultingTypeId the id of the request
   * @return a list containing regarding agencies
   */
  public List<AgencyResponseDTO> getAgencies(int consultingTypeId) {
    try {
      verifyConsultingTypeExists(consultingTypeId);

      return convertToAgencyResponses(agencyRepository.findByConsultingTypeId(consultingTypeId));

    } catch (MissingConsultingTypeException ex) {
      throw new BadRequestException(
          String.format("Consulting type with id %s does not exist", consultingTypeId));
    }
  }

  public List<FullAgencyResponseDTO> getAgencies(Optional<String> postCode, int consultingTypeId,
      Optional<Integer> topicId) {
    return getAgencies(postCode, consultingTypeId, topicId, Optional.empty(), Optional.empty(), Optional.empty());
  }

  /**
   * Returns a randomly sorted list of {@link AgencyResponseDTO} which match to
   * the provided
   * postCode. If no agency is found, returns the atm hard coded white spot agency
   * id.
   *
   * @param postCode         the postcode for regarding agencies
   * @param consultingTypeId the consulting type used for filtering agencies
   * @return a list containing regarding agencies
   */
  public List<FullAgencyResponseDTO> getAgencies(Optional<String> postCode,
      Integer consultingTypeId,
      Optional<Integer> topicId,
      Optional<Integer> age, Optional<String> gender, Optional<String> counsellingRelation) {

    var consultingTypeSettings = retrieveConsultingTypeSettings(
        consultingTypeId);
    if (postCode.isPresent() && doesPostCodeNotMatchMinSize(postCode.get(),
        consultingTypeSettings)) {
      return Collections.emptyList();
    }

    var agencies = findAgencies(postCode, getConsultingTypeIdForSearch(consultingTypeId), topicId,
        age, gender, counsellingRelation);
    Collections.shuffle(agencies);
    var ownTenant = requestTenantLookup(preloadPublicAgencyTenants(
        agencies.stream().filter(agency -> !agency.isOffline())));
    var mainTenant = requestMainTenantLookup();
    var agencyResponseDTOs = convertToFullAgencyResponses(
        operationalAgencies(agencies, ownTenant, topicId), ownTenant, mainTenant);

    var mutableResponseDTO = Lists.newArrayList(agencyResponseDTOs);

    if (agencyResponseDTOs.isEmpty()) {
      addWhiteSpotAgency(consultingTypeSettings, topicId, mutableResponseDTO, ownTenant,
          mainTenant);
    }

    return mutableResponseDTO;
  }

  /**
   * Centres an advice seeker can send a further request to. In single-domain mode that is every
   * Träger, exactly like the registration search (ORISO-Frontend#3066); otherwise only the Träger
   * of the request.
   */
  public List<FullAgencyResponseDTO> getAgencies(String postCode, Integer topicId) {

    var agencies = findAgenciesForFurtherRequest(postCode, topicId);
    var ownTenant = requestTenantLookup();
    var mainTenant = requestMainTenantLookup();
    return convertToFullAgencyResponses(
        operationalAgencies(agencies, ownTenant, Optional.of(topicId)), ownTenant, mainTenant);
  }

  /**
   * Topic ids with at least one online, non-deleted agency of an available Träger, read from the
   * same repository as the public search (every Träger in single-domain mode), so registration
   * offers exactly the topics the search can serve. A Träger whose data cannot be read is skipped
   * instead of failing the whole list. A topic counts only where the centre published its own
   * three legal texts for it (ORISO-Frontend#3068), exactly like the search.
   */
  public List<Integer> getAvailableTopicIdsForRegistration() {
    var repository = getAgencyRepositoryForSearch();
    var topics = repository.findAvailableAgencyTopics();
    var available = availableTenants(topics.stream().map(AgencyRepository.AvailableTopic::getTenantId)
        .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new)));
    return legallyReleasedTopicIds(repository, topics.stream()
        .filter(topic -> topic.getTenantId() == null || available.contains(topic.getTenantId()))
        .toList());
  }

  /**
   * The topics that at least one candidate centre may offer, by the same gate and the same full
   * texts as the search (ORISO-Frontend#3068). The documents are large, so centres are loaded in
   * growing batches and only while a topic is still open.
   */
  private static List<Integer> legallyReleasedTopicIds(
      AgencyRepository repository, List<AgencyRepository.AvailableTopic> candidates) {
    Map<Long, Deque<Long>> openTopics = new TreeMap<>();
    candidates.forEach(candidate -> openTopics
        .computeIfAbsent(candidate.getTopicId(), id -> new ArrayDeque<>())
        .add(candidate.getAgencyId()));
    Set<Long> released = new TreeSet<>();
    Set<Long> checked = new HashSet<>();
    for (int perTopic = 1; !openTopics.isEmpty();
        perTopic = Math.min(perTopic * 2, LEGAL_CHECK_BATCH)) {
      Set<Long> batch = new LinkedHashSet<>();
      for (var centres : openTopics.values()) {
        for (int i = 0; i < perTopic && !centres.isEmpty() && batch.size() < LEGAL_CHECK_BATCH; i++) {
          var centre = centres.poll();
          if (checked.add(centre)) {
            batch.add(centre);
          }
        }
      }
      if (!batch.isEmpty()) {
        repository.findForLegalCheck(batch).stream()
            .flatMap(agency -> agency.getAgencyTopics().stream())
            .filter(AgencyLegalPublicationGate::isReleased)
            .forEach(topic -> released.add(topic.getTopicId()));
      }
      openTopics.entrySet().removeIf(
          topic -> released.contains(topic.getKey()) || topic.getValue().isEmpty());
    }
    return released.stream().map(Math::toIntExact).toList();
  }

  private Set<Long> availableTenants(Set<Long> tenantIds) {
    Map<Long, RestrictedTenantDTO> tenants = new HashMap<>();
    if (!tenantIds.isEmpty()) {
      try {
        tenantService.getRestrictedTenantDataByTenantIds(tenantIds).stream()
            .filter(tenant -> tenant != null && tenantIds.contains(tenant.getId()))
            .forEach(tenant -> tenants.putIfAbsent(tenant.getId(), tenant));
      } catch (RuntimeException exception) {
        log.warn("Batch Träger lookup for available topics failed ({}); looking up one by one",
            exception.getClass().getSimpleName());
      }
    }
    Set<Long> available = new HashSet<>();
    for (Long tenantId : tenantIds) {
      var tenant = tenants.containsKey(tenantId) ? tenants.get(tenantId) : singleTenant(tenantId);
      if (tenant == null) {
        log.warn("Skipping the topics of Träger {}: its data cannot be read", tenantId);
      } else if (!TenantService.isUnavailable(tenant)) {
        available.add(tenantId);
      }
    }
    return available;
  }

  private RestrictedTenantDTO singleTenant(Long tenantId) {
    try {
      return tenantService.getRestrictedTenantDataByTenantId(tenantId);
    } catch (RuntimeException exception) {
      log.warn("Träger {} lookup for available topics failed ({})", tenantId,
          exception.getClass().getSimpleName());
      return null;
    }
  }

  /**
   * Candidates of "Beratungsstelle waehlen" (ADR-040): the public topic search without consulting
   * type, demographics or white spot; without a postcode it lists every agency of the topic.
   */
  public List<FullAgencyResponseDTO> getAgenciesForMatching(Optional<String> postCode,
      int topicId) {
    var agencySearch = buildAgencySearch(postCode, Optional.empty(), Optional.of(topicId),
        Optional.empty(), Optional.empty(), Optional.empty());
    var agencies = new ArrayList<>(findAgenciesWithTopic(agencySearch));
    Collections.shuffle(agencies);
    var ownTenant = requestTenantLookup(preloadPublicAgencyTenants(
        agencies.stream().filter(agency -> !agency.isOffline())));
    var mainTenant = requestMainTenantLookup();
    return convertToFullAgencyResponses(
        operationalAgencies(agencies, ownTenant, Optional.of(topicId)), ownTenant, mainTenant);
  }

  public List<Integer> getAgenciesTopics() {
    Map<Long, Boolean> tenantInactive = new HashMap<>();
    return legallyReleasedTopicIds(agencyRepository,
        agencyRepository.findAvailableAgencyTopics().stream()
            .filter(topic -> !tenantInactive.computeIfAbsent(
                topic.getTenantId(), tenantService::isTenantInactive))
            .toList());
  }

  @Transactional
  public Optional<AgencyMatrixCredentialsDTO> provisionMatrixCredentials(Long agencyId) {
    var agency = agencyRepository.findById(agencyId).orElseThrow(NotFoundException::new);
    return provisionMatrixCredentials(agency);
  }

  @Transactional
  public Optional<AgencyMatrixCredentialsDTO> provisionMatrixCredentials(Agency agency) {
    log.info("Attempting to provision Matrix credentials for agency {} (id={})", agency.getName(), agency.getId());

    var matrixUserId = agency.getMatrixUserId();
    boolean hasStoredPassword = nonNull(agency.getMatrixPassword());
    boolean provisioningRecorded = agency.isMatrixAccountProvisioned();
    // Older pods write the legacy pair without setting the new completion marker.
    if (matrixUserId != null && !matrixUserId.isBlank()
        && (provisioningRecorded || hasStoredPassword)) {
      log.info("Agency {} already has a provisioned Matrix account", agency.getId());
      return Optional.of(matrixCredentialsDto(agency));
    }

    if (matrixUserId != null || hasStoredPassword || provisioningRecorded) {
      log.warn("Agency {} has incomplete Matrix provisioning state; reconciliation is required",
          agency.getId());
      return Optional.empty();
    }

    log.info("No existing Matrix credentials found. Provisioning new account for agency {}", agency.getName());

    try {
      var optionalCredentials = matrixProvisioningService.ensureAgencyAccount(
          "agency-" + agency.getId(), agency.getName());

      if (optionalCredentials.isEmpty()) {
        log.warn("Matrix provisioning returned empty result for agency {} (id={})", agency.getName(), agency.getId());
        return Optional.empty();
      }

      var creds = optionalCredentials.get();
      var provisionedMatrixUserId = creds.getUserId();
      if (provisionedMatrixUserId == null || provisionedMatrixUserId.isBlank()
          || creds.getPassword() == null || creds.getPassword().isBlank()) {
        log.warn("Matrix provisioning returned incomplete credentials for agency {}", agency.getId());
        return Optional.empty();
      }
      String encryptedPassword = null;
      int updatedRows;
      if (matrixIdentityOnly) {
        updatedRows = agencyRepository.recordMatrixIdentity(agency.getId(), provisionedMatrixUserId);
      } else {
        encryptedPassword = matrixPasswordCipher.encrypt(creds.getPassword());
        updatedRows = agencyRepository.updateMatrixCredentials(
            agency.getId(), provisionedMatrixUserId, encryptedPassword);
      }
      if (updatedRows != 1) {
        log.warn("Matrix provisioning completed but no agency row was updated for agency {}",
            agency.getId());
        return Optional.empty();
      }
      log.info("Successfully provisioned and saved Matrix credentials for agency {} (id={}): {}",
          agency.getName(), agency.getId(), provisionedMatrixUserId);
      agency.setMatrixUserId(provisionedMatrixUserId);
      agency.setMatrixPassword(encryptedPassword);
      agency.setMatrixAccountProvisioned(true);

      return Optional.of(matrixCredentialsDto(agency));
    } catch (Exception ex) {
      log.warn(
          "Matrix provisioning failed for agency {} (id={}): {}",
          agency.getName(),
          agency.getId(),
          ex.getMessage(), ex);
      return Optional.empty();
    }
  }

  public Optional<AgencyMatrixCredentialsDTO> getMatrixCredentials(Long agencyId) {
    return agencyRepository
        .findById(agencyId)
        .map(this::matrixCredentialsDto);
  }

  public Optional<AgencyContactDetailsDTO> getContactDetails(Long agencyId, Long tenantId) {
    if (agencyId == null || agencyId <= 0 || tenantId == null || tenantId <= 0) {
      return Optional.empty();
    }
    return agencyRepository
        .findByIdAndDeleteDateNull(agencyId)
        .filter(agency -> tenantId.equals(agency.getTenantId()))
        .map(
            agency ->
                new AgencyContactDetailsDTO(
                    agency.getId(),
                    agency.getTenantId(),
                    agency.getName(),
                    agency.getPhone(),
                    agency.getEmail(),
                    agency.getOpeningHours()));
  }

  private AgencyMatrixCredentialsDTO matrixCredentialsDto(Agency agency) {
    return new AgencyMatrixCredentialsDTO(agency.getMatrixUserId());
  }

  private Optional<Integer> getConsultingTypeIdForSearch(int consultingTypeId) {
    if (multitenancyWithSingleDomain) {
      return Optional.empty();
    }
    return Optional.of(consultingTypeId);
  }

  private List<Agency> findAgencies(Optional<String> postCode, Optional<Integer> consultingTypeId,
      Optional<Integer> optionalTopicId, Optional<Integer> age,
      Optional<String> gender, Optional<String> counsellingRelation) {

    AgencySearch agencySearch = buildAgencySearch(postCode,
        consultingTypeId, optionalTopicId, age, gender, counsellingRelation);

    if (demographicsFeatureEnabled) {
      assertAgeAndGenderAreProvided(age, gender);
    }

    // Topics are always on (ORISO-Frontend#2926): a search with a topic filters by it; one
    // without (e.g. the profile's "add another agency" flow) is not refused.
    if (optionalTopicId.isPresent()) {
      return findAgenciesWithTopic(agencySearch);
    }
    return findAgencies(agencySearch);
  }

  private List<Agency> findAgencies(AgencySearch agencySearch) {
    return searchWithoutTopic(getAgencyRepositoryForSearch(), agencySearch);
  }

  private List<Agency> findAgenciesForFurtherRequest(String postCode, Integer topicId) {

    AgencySearch agencySearch = buildAgencySearch(Optional.of(postCode),
        Optional.empty(), Optional.of(topicId), Optional.empty(),
        Optional.empty(), Optional.empty());

    return findAgenciesWithTopic(agencySearch);
  }

  private static AgencySearch buildAgencySearch(Optional<String> postCode,
      Optional<Integer> consultingTypeId, Optional<Integer> optionalTopicId, Optional<Integer> age,
      Optional<String> gender, Optional<String> counsellingRelation) {
    return AgencySearch.builder()
        .postCode(postCode)
        .consultingTypeId(consultingTypeId)
        .topicId(optionalTopicId)
        .age(age)
        .gender(gender)
        .counsellingRelation(counsellingRelation)
        .build();
  }

  private void verifyConsultingTypeExists(int consultingTypeId)
      throws MissingConsultingTypeException {
    consultingTypeManager.getConsultingTypeSettings(consultingTypeId);
  }

  private boolean doesPostCodeNotMatchMinSize(String postCode,
      ExtendedConsultingTypeResponseDTO consultingTypeSettings) {
    var registration = consultingTypeSettings.getRegistration();
    return nonNull(registration) && nonNull(registration.getMinPostcodeSize())
        && postCode.length() < registration.getMinPostcodeSize();
  }

  public ExtendedConsultingTypeResponseDTO retrieveConsultingTypeSettings(int consultingTypeId) {
    try {
      return consultingTypeManager.getConsultingTypeSettings(consultingTypeId);
    } catch (MissingConsultingTypeException e) {
      throw new InternalServerErrorException(LogService::logInternalServerError, e.getMessage());
    }
  }

  private List<Agency> findAgenciesWithTopic(AgencySearch agencySearch) {
    return searchWithTopic(getAgencyRepositoryForSearch(), agencySearch);
  }

  private List<Agency> searchWithoutTopic(AgencyRepository repository, AgencySearch agencySearch) {
    return executeAgencySearch(() -> repository.searchWithoutTopic(
        agencySearch.getPostCode().orElse(null),
        agencySearch.getPostCode().orElse("").length(),
        agencySearch.getConsultingTypeId().orElse(null),
        agencySearch.getAge().orElse(null),
        agencySearch.getGender().orElse(null),
        agencySearch.getCounsellingRelation().orElse(null),
        TenantContext.getCurrentTenant()));
  }

  private List<Agency> searchWithTopic(AgencyRepository repository, AgencySearch agencySearch) {
    return executeAgencySearch(() -> repository.searchWithTopic(
        agencySearch.getPostCode().orElse(null),
        agencySearch.getPostCode().orElse("").length(),
        agencySearch.getConsultingTypeId().orElse(null),
        agencySearch.getTopicId().orElseThrow(),
        agencySearch.getAge().orElse(null),
        agencySearch.getGender().orElse(null),
        agencySearch.getCounsellingRelation().orElse(null),
        TenantContext.getCurrentTenant()));
  }

  private List<Agency> executeAgencySearch(Supplier<List<Agency>> search) {
    try {
      return search.get();
    } catch (DataAccessException ex) {
      throw new InternalServerErrorException(LogService::logDatabaseError,
          DB_POSTCODES_ERROR);
    }
  }

  private AgencyRepository getAgencyRepositoryForSearch() {
    if (multitenancyWithSingleDomain) {
      return agencyTenantUnawareRepository;
    }
    return agencyRepository;
  }

  private void assertAgeAndGenderAreProvided(Optional<Integer> age, Optional<String> gender) {
    if (!age.isPresent()) {
      throw new BadRequestException("Age not provided in the search");
    }
    if (!gender.isPresent()) {
      throw new BadRequestException("Age not provided in the search");
    }
  }

  /**
   * The white-spot fallback only stands in for a topic search when it serves that topic itself;
   * otherwise registration would route the asker to a centre that does not offer the topic.
   */
  private void addWhiteSpotAgency(ExtendedConsultingTypeResponseDTO consultingTypeSettings,
      Optional<Integer> topicId, List<FullAgencyResponseDTO> agencyResponseDTOs,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {

    var whiteSpot = consultingTypeSettings.getWhiteSpot();
    if (nonNull(whiteSpot) && nonNull(whiteSpot.getWhiteSpotAgencyId()) && isTrue(
        whiteSpot.getWhiteSpotAgencyAssigned())) {
      try {
        getAgencyRepositoryForSearch().findByIdAndDeleteDateNull(
            Long.valueOf(whiteSpot.getWhiteSpotAgencyId()))
            .filter(agency -> !agency.isOffline() && !isTenantInactive(agency, ownTenant))
            .filter(agency -> isLegallyReleased(agency, topicId))
            .ifPresent(agency -> agencyResponseDTOs.add(
                convertToFullAgencyResponseDTO(agency, ownTenant, mainTenant)));
      } catch (NumberFormatException nfEx) {
        throw new InternalServerErrorException(LogService::logNumberFormatException,
            "Invalid white spot agency id");
      }
    }
  }

  /**
   * ORISO-Frontend#3068: without its own three published legal texts a centre is not offered; a
   * topic search needs them for that very topic.
   */
  private static boolean isLegallyReleased(Agency agency, Optional<Integer> topicId) {
    return topicId
        .map(id -> AgencyLegalPublicationGate.isReleasedForTopic(agency, id.longValue()))
        .orElseGet(() -> AgencyLegalPublicationGate.isReleased(agency));
  }

  private List<Agency> operationalAgencies(List<Agency> agencies,
      Function<Agency, RestrictedTenantDTO> ownTenant, Optional<Integer> topicId) {
    return agencies.stream()
        .filter(agency -> !agency.isOffline())
        .filter(agency -> isLegallyReleased(agency, topicId))
        .filter(agency -> !isTenantInactive(agency, ownTenant))
        .toList();
  }

  /**
   * Träger operational status comes from the same fresh, per-request tenant read that supplies
   * feature and legal authority. Unknown status never implies active: a failed read surfaces as
   * the lookup's own failure, and a read without tenant data is missing authority.
   */
  private boolean isTenantInactive(Agency agency, Function<Agency, RestrictedTenantDTO> ownTenant) {
    if (agency.getTenantId() == null) {
      return false;
    }
    var tenant = ownTenant.apply(agency);
    if (tenant == null) {
      throw new TenantService.MissingOperationalTenantException();
    }
    return TenantService.isUnavailable(tenant);
  }

  private RestrictedTenantDTO getTenantDataRelevantForFeatureToggles(Agency agency) {
    if (agency.getTenantId() != null) {
      return tenantService.getRestrictedTenantDataByTenantId(agency.getTenantId());
    }
    return tenantService.getRestrictedTenantDataForPermissionPolicies(null);
  }

  /** A failed policy lookup must not expose unverified agency overrides as effective permissions. */
  private RestrictedTenantDTO findTenantDataRelevantForFeatureToggles(Agency agency) {
    try {
      return getTenantDataRelevantForFeatureToggles(agency);
    } catch (RestClientException exception) {
      log.warn("Permission policies unavailable for tenant {}: type={} status={}",
          agency.getTenantId(), exception.getClass().getSimpleName(),
          exception instanceof RestClientResponseException response
              ? response.getStatusCode().value() : "unavailable");
      throw new ServiceUnavailableException(HttpStatusExceptionReason.SETTINGS_UNAVAILABLE);
    }
  }

  private Function<Agency, RestrictedTenantDTO> requestTenantLookup() {
    return requestTenantLookup(Map.of());
  }

  /** Each request reuses successes, legitimate nulls and failures only within that request. */
  private Function<Agency, RestrictedTenantDTO> requestTenantLookup(
      Map<Long, RestrictedTenantDTO> initialTenants) {
    Map<Long, Optional<RestrictedTenantDTO>> tenants = new HashMap<>();
    initialTenants.forEach((id, tenant) -> tenants.put(id, Optional.of(tenant)));
    Map<Long, RuntimeException> failures = new HashMap<>();
    return agency -> {
      Long id = agency.getTenantId();
      if (failures.containsKey(id)) {
        throw failures.get(id);
      }
      try {
        return tenants.computeIfAbsent(id, ignored ->
            Optional.ofNullable(findTenantDataRelevantForFeatureToggles(agency))).orElse(null);
      } catch (RuntimeException exception) {
        failures.put(id, exception);
        throw exception;
      }
    };
  }

  /** MAIN is a separate legal source, never another tenant's feature-policy authority. */
  private Supplier<RestrictedTenantDTO> requestMainTenantLookup() {
    return new Supplier<>() {
      private boolean fetched;
      private RestrictedTenantDTO tenant;
      private RuntimeException failure;

      @Override
      public RestrictedTenantDTO get() {
        if (!fetched) {
          fetched = true;
          try {
            tenant = tenantService.getMainTenant();
          } catch (RuntimeException exception) {
            failure = exception;
          }
        }
        if (failure != null) {
          throw failure;
        }
        return tenant;
      }
    };
  }

  private Map<Long, RestrictedTenantDTO> preloadPublicAgencyTenants(Stream<Agency> agencies) {
    var tenantIds = agencies
        .map(Agency::getTenantId)
        .filter(id -> id != null && id > 0)
        .collect(Collectors.toCollection(LinkedHashSet::new));
    if (tenantIds.size() < 2) {
      return Map.of();
    }
    try {
      var byId = tenantService.getRestrictedTenantDataByTenantIds(tenantIds).stream()
          .filter(tenant -> tenantIds.contains(tenant.getId()))
          .collect(Collectors.groupingBy(RestrictedTenantDTO::getId));
      return byId.entrySet().stream()
          .filter(entry -> entry.getValue().size() == 1)
          .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getFirst()));
    } catch (RestClientException | IllegalStateException exception) {
      // The single lookup still determines which organisations are available.
      return Map.of();
    }
  }

  private List<AgencyResponseDTO> convertToAgencyResponses(List<Agency> agencies) {
    var eligible = agencies.stream().filter(this::hasPublicPolicyAuthority).toList();
    var ownTenant = requestTenantLookup(preloadPublicAgencyTenants(eligible.stream()));
    var mainTenant = requestMainTenantLookup();
    List<AgencyResponseDTO> available = new ArrayList<>();
    ServiceUnavailableException failedPolicy = null;
    for (Agency agency : eligible) {
      try {
        var tenantData = ownTenant.apply(agency);
        boolean offline = agency.isOffline() || isTenantInactive(agency, ownTenant);
        available.add(convertToAgencyResponseDTO(
            agency, offline, tenantData, ownTenant, mainTenant));
      } catch (ServiceUnavailableException exception) {
        failedPolicy = exception;
      }
    }
    if (available.isEmpty() && failedPolicy != null) {
      throw failedPolicy;
    }
    return List.copyOf(available);
  }

  private List<FullAgencyResponseDTO> convertToFullAgencyResponses(List<Agency> agencies,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    return agencies.stream().map(agency ->
        convertToFullAgencyResponseDTO(agency, ownTenant, mainTenant)).toList();
  }

  private boolean hasPublicPolicyAuthority(Agency agency) {
    return !multitenancy || (agency.getTenantId() != null && agency.getTenantId() > 0);
  }

  private AgencyResponseDTO convertToAgencyResponseDTO(Agency agency, boolean offline,
      RestrictedTenantDTO tenantData,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    String renderedAgencySpecificPrivacy =
        getRenderedAgencySpecificPrivacy(agency, tenantData, ownTenant, mainTenant);
    var settings = buildAgencySettings(agency, tenantData);
    return new AgencyResponseDTO()
        .id(agency.getId())
        .name(agency.getName())
        .postcode(agency.getPostCode())
        .city(agency.getCity())
        .description(agency.getDescription())
        // #374: new sessions and counsellor assignments follow the effective case sharing mode
        .teamAgency(AgencyCaseSharingResolver.isTeamCounselling(settings.getCaseSharing()))
        .offline(offline)
        .legalTextsMissing(!AgencyLegalPublicationGate.isReleased(agency))
        .legallyBlockedTopicIds(AgencyLegalPublicationGate.blockedTopicIds(agency))
        .tenantId(agency.getTenantId())
        .consultingType(agency.getConsultingTypeId())
        .agencySpecificPrivacy(renderedAgencySpecificPrivacy)
        .topicIds(agency.getAgencyTopics().stream().map(AgencyTopic::getTopicId).toList())
        .agencyLogo(agency.getAgencyLogo())
        .street(agency.getStreet())
        .houseNumber(agency.getHouseNumber())
        .phone(agency.getPhone())
        .openingHours(agency.getOpeningHours())
        .lat(agency.getLat())
        .lng(agency.getLng())
        .departments(
            agency.getAgencyTopics().stream()
                .map(topic -> convertToAgencyDepartmentDTO(topic, agency, ownTenant, mainTenant))
                .toList())
        .settings(settings);
  }

  /**
   * Public consumers receive effective typed policy values; Admin keeps raw leaf overrides and
   * the resolved policy map separate so a dormant override survives an inherited requirement.
   */
  private Settings buildAgencySettings(Agency agency, RestrictedTenantDTO tenantData) {
    var settings = agencySettingsService.toSettings(agency.getSettings());
    EffectiveAgencySettingsResolver.applyTo(
        settings, tenantData != null ? tenantData.getSettings() : null,
        tenantData != null ? tenantData.getPermissionPolicies() : null);
    if (settings == null) {
      settings = new Settings();
    }
    AgencyCaseSharingResolver.applyTo(settings, agency.isTeamAgency(), tenantData);
    return settings;
  }

  protected String getRenderedAgencySpecificPrivacy(
      Agency agency, RestrictedTenantDTO tenantDataHoldingFeatureToggles) {
    return getRenderedAgencySpecificPrivacy(agency, tenantDataHoldingFeatureToggles,
        ignored -> tenantDataHoldingFeatureToggles, tenantService::getMainTenant);
  }

  private String getRenderedAgencySpecificPrivacy(Agency agency,
      RestrictedTenantDTO tenantDataHoldingFeatureToggles,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings settings =
        tenantDataHoldingFeatureToggles != null ? tenantDataHoldingFeatureToggles.getSettings() : null;
    if (settings != null && settings.getFeatureCentralDataProtectionTemplateEnabled() != null
        && Boolean.TRUE.equals(settings.getFeatureCentralDataProtectionTemplateEnabled())) {
      return centralDataProtectionTemplateService.renderPrivacyTemplateWithRenderedPlaceholderValues(
          agency, ownTenant, mainTenant);
    } else {
      return null;
    }
  }

  private boolean effectiveTeamAgency(
      Agency agency, Function<Agency, RestrictedTenantDTO> ownTenant) {
    return AgencyCaseSharingResolver.isTeamCounselling(
        AgencyCaseSharingResolver.resolve(
            agencySettingsService.toSettings(agency.getSettings()),
            agency.isTeamAgency(),
            // like isTenantInactive: an agency without a tenant has no Traeger to inherit from
            agency.getTenantId() == null ? null : ownTenant.apply(agency)));
  }

  private FullAgencyResponseDTO convertToFullAgencyResponseDTO(Agency agency,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    // Only offered centres get here; a topic whose legal texts are missing is not on offer.
    var releasedTopics = agency.getAgencyTopics().stream()
        .filter(AgencyLegalPublicationGate::isReleased).toList();
    return new FullAgencyResponseDTO()
        .id(agency.getId())
        .name(agency.getName())
        .postcode(agency.getPostCode())
        .city(agency.getCity())
        .description(agency.getDescription())
        // #374: registration search shows the same effective team flag as GET /agencies/{ids}
        .teamAgency(effectiveTeamAgency(agency, ownTenant))
        .offline(agency.isOffline())
        .consultingType(agency.getConsultingTypeId())
        .url(agency.getUrl())
        .external(agency.isExternal())
        .legalTextsMissing(false)
        .demographics(getDemographics(agency))
        .tenantId(agency.getTenantId())
        .topicIds(releasedTopics.stream().map(AgencyTopic::getTopicId).toList())
        .departments(
            releasedTopics.stream()
                .map(topic -> convertToAgencyDepartmentDTO(topic, agency, ownTenant, mainTenant))
                .toList())
        .agencyLogo(agency.getAgencyLogo())
        .street(agency.getStreet())
        .houseNumber(agency.getHouseNumber())
        .phone(agency.getPhone())
        .openingHours(agency.getOpeningHours())
        .lat(agency.getLat())
        .lng(agency.getLng());

  }

  /**
   * Maps a department (Fachbereich = agency × topic) to its registration-search view: the topic id
   * and whether its effective legal texts are published. The flags use the same {@code agencyTopics}
   * association as {@code topicIds}. Publication version reads belong to the legal detail route.
   *
   * <p><b>Two flags, two questions — deliberately not the same predicate.</b> This public flag
   * answers "is a data protection policy in force for this department at all", resolved across the
   * whole ADR-021 ladder, because its consumer decides whether to offer the document to a
   * help-seeker. Reporting "of its own" here is the defect CONTEXT-legal-documents records: a
   * department returned {@code false} while {@code /legal} returned an inherited document, so the
   * client hid a text that existed.
   *
   * <p>The admin read (#259, ORISO-Admin#583) asks the opposite question — "who has <em>left</em>
   * the inherited text", i.e. who will not receive a correction to the agency-wide document — and
   * therefore keeps {@link DepartmentLegalPublicationState}. Resolvability there would mark every
   * department of an agency that has any agency-wide text, which is exactly the marker being
   * useless. Neither predicate is a bug to be "fixed" into the other; both descriptions in the
   * OpenAPI specs say which one they are.
   */
  private AgencyDepartmentDTO convertToAgencyDepartmentDTO(AgencyTopic agencyTopic,
      Agency agency, Function<Agency, RestrictedTenantDTO> ownTenant,
      Supplier<RestrictedTenantDTO> mainTenant) {
    return new AgencyDepartmentDTO()
        .topicId(agencyTopic.getTopicId())
        .hasPublishedDpp(hasPublishedDpp(agencyTopic, ownTenant, mainTenant))
        .hasPublishedImprint(hasPublishedImprint(agencyTopic, ownTenant, mainTenant))
        .legalTextsMissing(!AgencyLegalPublicationGate.isReleased(agencyTopic))
        .openingHours(resolve(agencyTopic.getOpeningHours(), agency.getOpeningHours()))
        .phoneExtension(agencyTopic.getPhoneExtension())
        .floorLocation(resolve(agencyTopic.getFloorLocation(), agency.getFloorBuilding()));
  }

  /**
   * ORISO-Admin#197 resolution chain for department contact details: the Fachbereich override
   * wins when set, otherwise the Beratungsstelle value applies. Blank overrides are normalised to
   * null on write, so a simple null check suffices here.
   */
  private String resolve(String departmentValue, String agencyValue) {
    return departmentValue != null ? departmentValue : agencyValue;
  }

  /**
   * Whether a data protection policy is in force for this department <b>at all</b>, wherever on the
   * ADR-021 ladder it comes from.
   *
   * <p>Measured defect, fixed here (CONTEXT-legal-documents, "known traps"): this used to be
   * computed from the department level only, while {@code DepartmentLegalService} already fell back
   * to the agency-wide text. A department could therefore report {@code hasPublishedDpp: false}
   * while {@code /legal} returned content, and a client trusting the flag hid a document that
   * existed. Both now ask the same resolver, so the public flag cannot disagree with the public
   * endpoint.
   *
   * <p>This is deliberately <b>not</b> {@link DepartmentLegalPublicationState}, which #259 uses for
   * the admin read. See {@link #convertToAgencyDepartmentDTO} for why the two differ.
   */
  private boolean hasPublishedDpp(AgencyTopic agencyTopic,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    return legalTextInheritanceResolver.resolveDppForList(agencyTopic, ownTenant, mainTenant)
        .withoutPlatformText().isPresent();
  }

  /** Same fix for the imprint half — an inherited imprint is reachable and must be reported so. */
  private boolean hasPublishedImprint(AgencyTopic agencyTopic,
      Function<Agency, RestrictedTenantDTO> ownTenant, Supplier<RestrictedTenantDTO> mainTenant) {
    return legalTextInheritanceResolver.resolveImprintForList(agencyTopic, ownTenant, mainTenant)
        .withoutPlatformText().isPresent();
  }

  private DemographicsDTO getDemographics(Agency agency) {
    return agency.hasAnyDemographicsAttributes() ? demographicsConverter.convertToDTO(agency)
        : null;
  }

  /**
   * Sets the {@link Agency} with given id to offline.
   *
   * @param agencyId the id for the agency to set offline
   */
  public void setAgencyOffline(Long agencyId) {
    var agency = this.agencyRepository.findById(agencyId)
        .orElseThrow(NotFoundException::new);
    agency.setOffline(true);
    agency.setUpdateDate(LocalDateTime.now(ZoneOffset.UTC));
    this.agencyRepository.save(agency);
  }

}
