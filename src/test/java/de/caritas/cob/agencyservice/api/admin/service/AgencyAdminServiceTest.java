package de.caritas.cob.agencyservice.api.admin.service;

import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextLevel;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_ID_NOT_AVAILABLE;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_IS_ALREADY_DEFAULT_AGENCY;
import static de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason.AGENCY_IS_ALREADY_TEAM_AGENCY;
import static de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO.AgencyTypeEnum.DEFAULT_AGENCY;
import static de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO.AgencyTypeEnum.TEAM_AGENCY;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_ID;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.admin.service.allocation.AgencyIdAllocationService;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyTopicEnrichmentService;
import de.caritas.cob.agencyservice.api.admin.service.agencyadmincontrol.AgencyAdminControlsService;
import de.caritas.cob.agencyservice.api.admin.service.agency.DataProtectionConverter;
import de.caritas.cob.agencyservice.api.admin.service.agency.DemographicsConverter;
import de.caritas.cob.agencyservice.api.exception.httpresponses.ConflictException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.admin.service.legal.ConsentTextService;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalContentSanitizer;
import de.caritas.cob.agencyservice.api.admin.service.legal.LegalTextVersionService;
import de.caritas.cob.agencyservice.api.model.AgencyAdminResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyLegalContentDTO;
import de.caritas.cob.agencyservice.api.model.AgencyTypeRequestDTO;
import de.caritas.cob.agencyservice.api.model.DataProtectionContactDTO;
import de.caritas.cob.agencyservice.api.model.DataProtectionDTO;
import de.caritas.cob.agencyservice.api.model.DemographicsDTO;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.api.model.UpdateAgencyDTO;
import de.caritas.cob.agencyservice.api.model.AgencyDTO;
import de.caritas.cob.agencyservice.api.model.Settings;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyTenantUnawareRepository;
import de.caritas.cob.agencyservice.api.repository.agency.DataProtectionResponsibleEntity;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopicRepository;
import de.caritas.cob.agencyservice.api.service.AppointmentService;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.api.util.JsonConverter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jeasy.random.EasyRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

@ExtendWith(MockitoExtension.class)
class AgencyAdminServiceTest {

  @InjectMocks
  AgencyAdminService agencyAdminService;

  @Mock
  jakarta.persistence.EntityManager entityManager;

  @Mock
  AgencyRepository agencyRepository;

  @Mock
  AgencyTenantUnawareRepository agencyTenantUnawareRepository;

  @Mock
  UserAdminService userAdminService;

  @Mock
  AgencyDeletionMarker agencyDeletionMarker;

  @Mock
  DeletionAuditReporter deletionAuditReporter;

  @Mock
  AgencyTopicMergeService mergeService;

  @Mock
  LegalContentSanitizer legalContentSanitizer;

  @Mock
  LegalTextVersionService legalTextVersionService;

  @Mock
  ConsentTextService consentTextService;

  @Mock
  AgencyTopicRepository agencyTopicRepository;

  @Mock
  AgencyTopicEnrichmentService agencyTopicEnrichmentService;

  @Mock
  DemographicsConverter demographicsConverter;

  @Mock
  DataProtectionConverter dataProtectionConverter;

  @Mock
  AgencyIdAllocationService agencyIdAllocationService;

  @Mock
  TransactionOperations agencyCreationTransaction;

  @Mock
  AppointmentService appointmentService;

  @Mock
  AgencyService agencyService;

  @Mock
  private Logger logger;

  @Mock
  AuthenticatedUser authenticatedUser;

  @Mock
  AgencyAdminControlsService agencyAdminControlsService;

  @Mock
  AgencySettingsService agencySettingsService;

  @Mock
  OneTopicPerAgencyPolicy oneTopicPerAgencyPolicy;

  @Mock
  de.caritas.cob.agencyservice.api.admin.service.casesharing.AgencyCaseSharingChangeRecorder
      caseSharingChangeRecorder;

  @Captor
  private ArgumentCaptor<Agency> agencyArgumentCaptor;

  private EasyRandom easyRandom;

  @BeforeEach
  public void setup() {
    ReflectionTestUtils.setField(agencyAdminService, "entityManager", entityManager);
    // Mockito's @InjectMocks cannot decide between the two mocks for the
    // AgencyRepository-typed constructor parameter (AgencyTenantUnawareRepository is a subtype),
    // so it can silently wire the tenant-unaware mock into the tenant-aware field and the stubs
    // then no-op. Pin both fields explicitly.
    ReflectionTestUtils.setField(agencyAdminService, "agencyRepository", agencyRepository);
    ReflectionTestUtils.setField(
        agencyAdminService, "agencyTenantUnawareRepository", agencyTenantUnawareRepository);
    ReflectionTestUtils.setField(agencyAdminService, "agencyTopicEnrichmentService", agencyTopicEnrichmentService);
    ReflectionTestUtils.setField(agencyAdminService, "demographicsConverter", demographicsConverter);

    // the creation transaction is a pass-through in unit tests: execute the callback directly
    Mockito.lenient().when(agencyCreationTransaction.execute(any()))
        .thenAnswer(invocation ->
            invocation.getArgument(0, TransactionCallback.class).doInTransaction(null));

    Mockito.lenient().when(agencySettingsService.toSettings(any())).thenReturn(new Settings());
    Mockito.lenient().when(agencySettingsService.toSettingsJson(any())).thenReturn("{}");

    // Default: a tenant-scoped admin. Tests covering the Platform Admin path
    // (see findAgencyById_Should_useTenantUnawareRepository_*) override this
    // to null or 0L explicitly (#265).
    Mockito.lenient().when(authenticatedUser.getTenantId()).thenReturn(1L);
    Mockito.lenient()
        .when(agencyAdminControlsService.enrichSettingsWithAgencyAdminControls(any(), any()))
        .thenAnswer(invocation -> invocation.getArgument(0) != null
            ? invocation.getArgument(0)
            : new Settings());

    this.easyRandom = new EasyRandom();
  }

  @Test
  void updateAgency_Should_ThrowNotFoundException_WhenAgencyIsNotFound() {
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.empty());

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);

    assertThrows(NotFoundException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO));
  }

  @Test
  void createAgency_Should_CreateAgencyAndAddDefaultCounsellingRelations() {
    // given
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    // EasyRandom fills every field: without this the sequence-generated path would never
    // be exercised again (see the reserved-ID tests below for that path).
    agencyDTO.setReservedAgencyId(null);
    agencyDTO.setCounsellingRelations(null);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());

    when(agencyRepository.save(any())).thenReturn(agency);
    // when
    agencyAdminService.createAgency(agencyDTO);
    // then
    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertThat(agencyArgumentCaptor.getValue().getCounsellingRelations(),
        is("RELATIVE_COUNSELLING,SELF_COUNSELLING,PARENTAL_COUNSELLING"));
    verify(dataProtectionConverter).convertToEntity(Mockito.any(DataProtectionDTO.class),
        Mockito.any(Agency.AgencyBuilder.class));
  }

  @Test
  void createAgency_Should_logTheModelTheCentreStartsWith() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    clearDataProtection(agency);
    agency.setTeamAgency(true);
    agency.setSettings("{\"caseSharingMode\":\"NONE\"}");
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    agencyDTO.setReservedAgencyId(null);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    when(agencyRepository.save(any())).thenReturn(agency);

    agencyAdminService.createAgency(agencyDTO);

    verify(caseSharingChangeRecorder).recordCreation(agency.getId(), agency.getTenantId(),
        de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE, true);
  }

  @Test
  void createAgency_Should_ThrowConflictBeforeProvisioning_When_GeneratedIdIsReservedByOpenInvite() {
    // given: the sequence hands out an ID that an open invite has reserved (TEN-INV-U2 —
    // assigned or reserved IDs must never be re-issued). The DB-level guard runs inside the
    // creation transaction and surfaces the collision as a conflict, rolling the insert back.
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    // EasyRandom fills every field: without this the sequence-generated path would never
    // be exercised again (see the reserved-ID tests below for that path).
    agencyDTO.setReservedAgencyId(null);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());

    when(agencyRepository.save(any())).thenReturn(agency);
    Mockito.doThrow(new ConflictException(AGENCY_ID_NOT_AVAILABLE))
        .when(agencyIdAllocationService).guardAssignmentAgainstOpenReservations(agency.getId());

    // when, then
    assertThrows(ConflictException.class, () -> agencyAdminService.createAgency(agencyDTO));
    verify(agencyService, Mockito.never()).provisionMatrixCredentials(any(Agency.class));
    verify(appointmentService, Mockito.never()).syncAgencyDataToAppointmentService(any());
  }

  @Test
  void createAgency_Should_GuardGeneratedIdInsideCreationTransaction() {
    // given
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    // EasyRandom fills every field: without this the sequence-generated path would never
    // be exercised again (see the reserved-ID tests below for that path).
    agencyDTO.setReservedAgencyId(null);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());

    when(agencyRepository.save(any())).thenReturn(agency);

    // when
    agencyAdminService.createAgency(agencyDTO);

    // then: save and guard both ran through the shared creation transaction
    verify(agencyCreationTransaction).execute(any());
    verify(agencyIdAllocationService).guardAssignmentAgainstOpenReservations(agency.getId());
  }

  @Test
  void createAgency_Should_PersistNullTenantId_When_NoTenantClaimAndNoTenantContext() {
    verifyTenantSelectionWithoutTenantClaim(null);
  }

  @Test
  void createAgency_Should_PreserveSelectedTenant_When_NoTenantClaimAndNoTenantContext() {
    verifyTenantSelectionWithoutTenantClaim(7L);
  }

  private void verifyTenantSelectionWithoutTenantClaim(Long selectedTenantId) {
    when(authenticatedUser.getTenantId()).thenReturn(null);
    TenantContext.clear();
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    agencyDTO.setTenantId(selectedTenantId);
    agencyDTO.setReservedAgencyId(null);
    when(agencyRepository.save(any())).thenReturn(agency);

    agencyAdminService.createAgency(agencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertThat(agencyArgumentCaptor.getValue().getTenantId(), is(selectedTenantId));
  }

  @Test
  void createAgency_Should_ClaimReservedIdAndCreateWithIt_When_ReservedAgencyIdIsSet() {
    // given: a counsellor invite reserved agency ID 4711; the Beratungsstelle has to come into
    // existence under exactly that ID (ORISO-Admin#998).
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    agencyDTO.setReservedAgencyId(4711L);
    agencyDTO.setName("Beratungsstelle Musterstadt");

    when(agencyRepository.save(any())).thenReturn(agency);

    // when
    agencyAdminService.createAgency(agencyDTO);

    // then: reservation consumed and the entity written under the reserved ID, inside the shared
    // creation transaction — and the generated-ID guard deliberately NOT used on this path.
    verify(agencyCreationTransaction).execute(any());
    verify(agencyIdAllocationService)
        .claimReservedId(eq(4711L), eq(1L), eq("Beratungsstelle Musterstadt"));
    verify(agencyIdAllocationService, never()).guardAssignmentAgainstOpenReservations(anyLong());
    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertThat(agencyArgumentCaptor.getValue().getId(), is(4711L));
    verify(agencyService).provisionMatrixCredentials(agency);
    verify(appointmentService).syncAgencyDataToAppointmentService(agency);
  }

  @Test
  void createAgency_Should_ThrowConflictBeforeProvisioning_When_ReservedIdIsNotClaimable() {
    // given: the reservation was released, consumed or the ID is already an agency — the
    // allocation contract answers 409 and nothing may be created or provisioned.
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    agencyDTO.setReservedAgencyId(4711L);

    Mockito.doThrow(new ConflictException(AGENCY_ID_NOT_AVAILABLE))
        .when(agencyIdAllocationService)
        .claimReservedId(eq(4711L), any(), any());

    // when, then
    assertThrows(ConflictException.class, () -> agencyAdminService.createAgency(agencyDTO));
    verify(agencyRepository, never()).save(any());
    verify(agencyService, never()).provisionMatrixCredentials(any(Agency.class));
    verify(appointmentService, never()).syncAgencyDataToAppointmentService(any());
  }

  @Test
  void createAgency_Should_UseTheTenantOfThePayload_When_CallerIsCrossTenant() {
    // given: the technical user (tenant 0) creating the invitee's Beratungsstelle carries the
    // invite's tenant in the payload — the claimed skeleton row has to be written with it.
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setDataProtectionOfficerContactData(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    agencyDTO.setReservedAgencyId(4711L);
    agencyDTO.setTenantId(42L);
    when(authenticatedUser.getTenantId()).thenReturn(0L);
    when(agencyRepository.save(any())).thenReturn(agency);

    // when
    agencyAdminService.createAgency(agencyDTO);

    // then
    verify(agencyIdAllocationService).claimReservedId(eq(4711L), eq(42L), any());
  }

  @Test
  void updateAgency_Should_RejectAChangedOverrideThatContradictsItsStoredTenantsRequirement() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setTenantId(8L);
    agency.setSettings("{}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    Mockito.lenient().when(agencyRepository.save(any())).thenReturn(agency);
    var tenantService = mock(de.caritas.cob.agencyservice.api.service.TenantService.class);
    var policy = new de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy()
        .value(false).mode(de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode.ENFORCED);
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(8L)).thenReturn(
        new de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO(
            Map.of("featureVideoCallsOneOnOneChatsEnabled", policy), null, null).id(8L));
    var controls = new AgencyAdminControlsService(tenantService,
        new de.caritas.cob.agencyservice.api.admin.service.agencyadmincontrol.AgencyPermissionPolicyMapper());
    ReflectionTestUtils.setField(agencyAdminService, "agencyAdminControlsService", controls);
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());

    assertThrows(org.springframework.security.access.AccessDeniedException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID,
            new UpdateAgencyDTO().name(agency.getName()).description(agency.getDescription())
                .postcode(agency.getPostCode()).city(agency.getCity()).external(false)
                .settings(new Settings().featureVideoCallsOneOnOneChatsEnabled(true))));

    verify(agencyRepository, never()).save(any());
    verify(tenantService).getRestrictedTenantDataForPermissionPolicies(8L);
    Mockito.verifyNoMoreInteractions(tenantService);
  }

  @Test
  void updateAgency_Should_KeepStoredLiveChatFurtherCounselling_When_RestrictedAgencyAdminSaves() {
    var agency = agencyWithLiveChatFurtherCounselling("{\"featureLiveChatFurtherCounsellingEnabled\":false}");
    when(authenticatedUser.isTenantSuperAdmin()).thenReturn(false);

    agencyAdminService.updateAgency(AGENCY_ID, updateWithSettings(agency,
        new Settings().featureLiveChatFurtherCounsellingEnabled(true)));

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertThat(agencyArgumentCaptor.getValue().getSettings(),
        containsString("\"featureLiveChatFurtherCounsellingEnabled\":false"));
  }

  @Test
  void updateAgency_Should_StoreLiveChatFurtherCounselling_When_TraegerOrPlatformAdminSaves() {
    var agency = agencyWithLiveChatFurtherCounselling("{}");
    when(authenticatedUser.isTenantSuperAdmin()).thenReturn(true);

    agencyAdminService.updateAgency(AGENCY_ID, updateWithSettings(agency,
        new Settings().featureLiveChatFurtherCounsellingEnabled(true)));

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertThat(agencyArgumentCaptor.getValue().getSettings(),
        containsString("\"featureLiveChatFurtherCounsellingEnabled\":true"));
  }

  private Agency agencyWithLiveChatFurtherCounselling(String storedSettings) {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setSettings(storedSettings);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());
    return agency;
  }

  private static UpdateAgencyDTO updateWithSettings(Agency agency, Settings settings) {
    return new UpdateAgencyDTO().name(agency.getName()).description(agency.getDescription())
        .postcode(agency.getPostCode()).city(agency.getCity()).external(false).settings(settings);
  }

  @Test
  void updateAgency_Should_SaveAgencyMandatoryChanges_WhenAgencyIsFound() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    DataProtectionContactDTO dataProtectionContactDTO = this.easyRandom.nextObject(DataProtectionContactDTO.class);
    agency.setDataProtectionOfficerContactData(JsonConverter.convertToJson(dataProtectionContactDTO));
    agency.setDataProtectionAlternativeContactData(null);
    agency.setDataProtectionResponsibleEntity(DataProtectionResponsibleEntity.DATA_PROTECTION_OFFICER);

    agency.setCounsellingRelations(null);
    agency.setMatrixAccountProvisioned(true);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    var updatedAgency = agencyArgumentCaptor.getValue();
    assertEquals(agency.getConsultingTypeId(), updatedAgency.getConsultingTypeId());
    assertEquals(true, updatedAgency.isMatrixAccountProvisioned());
  }

  @Test
  void updateAgency_Should_KeepStoredDataProtectionAndOffline_WhenPayloadOmitsThem() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setOffline(true);
    agency.setDataProtectionResponsibleEntity(DataProtectionResponsibleEntity.DATA_PROTECTION_OFFICER);
    DataProtectionContactDTO dataProtectionContactDTO =
        this.easyRandom.nextObject(DataProtectionContactDTO.class);
    agency.setDataProtectionOfficerContactData(JsonConverter.convertToJson(dataProtectionContactDTO));
    agency.setDataProtectionAlternativeContactData(null);
    agency.setDataProtectionAgencyResponsibleContactData(null);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    updateAgencyDTO.setDataProtection(null);
    updateAgencyDTO.setOffline(null);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(dataProtectionConverter, never()).convertToEntity(any(), any());
    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    var saved = agencyArgumentCaptor.getValue();
    assertEquals(Boolean.TRUE, saved.isOffline());
    assertEquals(
        DataProtectionResponsibleEntity.DATA_PROTECTION_OFFICER,
        saved.getDataProtectionResponsibleEntity());
    assertEquals(
        agency.getDataProtectionOfficerContactData(), saved.getDataProtectionOfficerContactData());
  }

  @Test
  void updateAgency_Should_KeepStoredOpeningHours_WhenPayloadOmitsThem() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setOpeningHours("Mo-Fr 9-17 Uhr");
    clearDataProtection(agency);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    updateAgencyDTO.setDataProtection(null);
    updateAgencyDTO.setOpeningHours(null);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals("Mo-Fr 9-17 Uhr", agencyArgumentCaptor.getValue().getOpeningHours());
  }

  @Test
  void createAgency_Should_StoreCoordinates_WhenProvided() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    clearDataProtection(agency);
    var agencyDTO = this.easyRandom.nextObject(AgencyDTO.class);
    // EasyRandom fills every field: without this the sequence-generated path would never
    // be exercised again (see the reserved-ID tests below for that path).
    agencyDTO.setReservedAgencyId(null);
    agencyDTO.setCounsellingRelations(null);
    agencyDTO.setConsultingType(1);
    agencyDTO.setDataProtection(new DataProtectionDTO());
    agencyDTO.setLat(52.520008);
    agencyDTO.setLng(13.404954);
    when(agencyRepository.save(any())).thenReturn(agency);

    agencyAdminService.createAgency(agencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals(52.520008, agencyArgumentCaptor.getValue().getLat());
    assertEquals(13.404954, agencyArgumentCaptor.getValue().getLng());
  }

  @Test
  void updateAgency_Should_KeepStoredCoordinates_WhenPayloadOmitsThem() {
    // Same "absent keeps" contract as openingHours: a partial payload must not
    // silently drop an agency off the map (#278).
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setLat(52.520008);
    agency.setLng(13.404954);
    clearDataProtection(agency);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    updateAgencyDTO.setDataProtection(null);
    updateAgencyDTO.setLat(null);
    updateAgencyDTO.setLng(null);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals(52.520008, agencyArgumentCaptor.getValue().getLat());
    assertEquals(13.404954, agencyArgumentCaptor.getValue().getLng());
  }

  @Test
  void updateAgency_Should_UpdateCoordinates_WhenPayloadSendsThem() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setLat(52.520008);
    agency.setLng(13.404954);
    clearDataProtection(agency);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    updateAgencyDTO.setDataProtection(null);
    updateAgencyDTO.setLat(48.135125);
    updateAgencyDTO.setLng(11.581981);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals(48.135125, agencyArgumentCaptor.getValue().getLat());
    assertEquals(11.581981, agencyArgumentCaptor.getValue().getLng());
  }

  @Test
  void updateAgency_Should_ClearOpeningHours_WhenPayloadSendsEmptyString() {
    // Absent keeps, empty deletes — without this the field could never be cleared.
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(null);
    agency.setOpeningHours("Mo-Fr 9-17 Uhr");
    clearDataProtection(agency);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setConsultingType(null);
    updateAgencyDTO.setDataProtection(null);
    updateAgencyDTO.setOpeningHours("");

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals("", agencyArgumentCaptor.getValue().getOpeningHours());
  }

  private void clearDataProtection(Agency agency) {
    agency.setDataProtectionResponsibleEntity(null);
    agency.setDataProtectionAgencyResponsibleContactData(null);
    agency.setDataProtectionAlternativeContactData(null);
    agency.setDataProtectionOfficerContactData(null);
  }

  @Test
  void updateAgency_Should_SaveOptionalAgencyChanges_WhenAgencyIsFound() {
    var agency = easyRandom.nextObject(Agency.class);
    agency.setCounsellingRelations(AgencyAdminResponseDTO.CounsellingRelationsEnum.PARENTAL_COUNSELLING.getValue());
    agency.setDataProtectionResponsibleEntity(DataProtectionResponsibleEntity.ALTERNATIVE_REPRESENTATIVE);
    agency.setDataProtectionAlternativeContactData(JsonConverter.convertToJson(new DataProtectionContactDTO()));
    agency.setDataProtectionOfficerContactData(null);
    agency.setDataProtectionAgencyResponsibleContactData(null);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO
        .setCounsellingRelations(Lists.newArrayList(UpdateAgencyDTO.CounsellingRelationsEnum.PARENTAL_COUNSELLING));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    var passedConsultingTypeId = agencyArgumentCaptor.getValue().getConsultingTypeId();
    assertEquals(updateAgencyDTO.getConsultingType(), passedConsultingTypeId);
    assertEquals("PARENTAL_COUNSELLING", agencyArgumentCaptor.getValue().getCounsellingRelations());
  }

  @Test
  void updateAgency_Should_SaveAgencyChangesAndMergeTopics_WhenAgencyIsFound() {
    // given
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    when(agencyTopicRepository.findAllByAgencyId(anyLong()))
        .thenReturn(Lists.newArrayList(AgencyTopic.builder().topicId(1L).build()));
    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setTopicIds(Lists.newArrayList(2L));

    // when
    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    // then
    verify(this.agencyRepository).save(any());
    verify(this.mergeService).getMergedTopicsForUpdate(Mockito.any(Agency.class), any(List.class),
        any(List.class));
    verify(this.agencyTopicEnrichmentService).enrichAgencyWithTopics(agency);
  }

  /**
   * The validator ran before the row lock; a status activation may have committed in between.
   * Inside the lock the refreshed status decides: here the agency is active again, so removing
   * its last topic must be refused and nothing saved.
   */
  @Test
  void updateAgency_Should_RefuseRemovingTheLastTopic_When_TheLockedAgencyIsActive() {
    var agency = Agency.builder().id(AGENCY_ID).name("Locked").consultingTypeId(1).offline(false)
        .build();
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyTopicRepository.findAllByAgencyId(AGENCY_ID))
        .thenReturn(Lists.newArrayList(AgencyTopic.builder().agency(agency).topicId(1L).build()));
    var update = new UpdateAgencyDTO().name("Locked").topicIds(Lists.newArrayList());

    var exception = assertThrows(
        de.caritas.cob.agencyservice.api.exception.httpresponses.InvalidOfflineStatusException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID, update));

    assertEquals(
        de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason
            .AGENCY_CONTAINS_NO_TOPICS, exception.getHttpStatusExceptionReason());
    assertEquals("topicIds", exception.getField());
    verify(agencyRepository, never()).save(any());
  }

  @Test
  void updateAgency_Should_RefuseAnActivationWithoutTopic_When_ItsTopicWasRemovedMeanwhile() {
    var agency = Agency.builder().id(AGENCY_ID).name("Locked").consultingTypeId(1).offline(true)
        .build();
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyTopicRepository.findAllByAgencyId(AGENCY_ID)).thenReturn(Lists.newArrayList());
    var update = new UpdateAgencyDTO().name("Locked").offline(false);

    assertThrows(
        de.caritas.cob.agencyservice.api.exception.httpresponses.InvalidOfflineStatusException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID, update));
    verify(agencyRepository, never()).save(any());
  }

  @Test
  void updateAgency_Should_RefuseAnActivation_When_TheCentreHasNoOwnLegalTexts() {
    // ORISO-Frontend#3068
    var agency = Agency.builder().id(AGENCY_ID).name("Locked").consultingTypeId(1).offline(true)
        .build();
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyTopicRepository.findAllByAgencyId(AGENCY_ID))
        .thenReturn(Lists.newArrayList(AgencyTopic.builder().agency(agency).topicId(1L).build()));
    when(agencyRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    var update = new UpdateAgencyDTO().name("Locked").offline(false).external(false);

    var exception = assertThrows(
        de.caritas.cob.agencyservice.api.exception.httpresponses.InvalidOfflineStatusException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID, update));

    assertEquals(
        de.caritas.cob.agencyservice.api.exception.httpresponses.HttpStatusExceptionReason
            .AGENCY_LEGAL_TEXTS_MISSING, exception.getHttpStatusExceptionReason());
  }

  @Test
  void updateAgency_Should_SaveAgencyChanges_WhenAgencyIsFoundAndDemographicsFeatureIsEnabled() {
    // given
    ReflectionTestUtils.setField(agencyAdminService, "featureDemographicsEnabled", true);
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setDataProtectionAgencyResponsibleContactData(null);
    agency.setDataProtectionResponsibleEntity(DataProtectionResponsibleEntity.AGENCY_RESPONSIBLE);
    agency.setCounsellingRelations(AgencyAdminResponseDTO.CounsellingRelationsEnum.PARENTAL_COUNSELLING.getValue());
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);

    // when
    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    // then
    verify(this.agencyRepository).save(any());
    verify(this.demographicsConverter).convertToEntity(Mockito.any(DemographicsDTO.class),
        Mockito.any(Agency.AgencyBuilder.class));
    ReflectionTestUtils.setField(agencyAdminService, "featureDemographicsEnabled", false);
  }

  @Test
  void findAgencyById_Should_ThrowNotFoundException_WhenAgencyIsNotFound() {
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    assertThrows(NotFoundException.class, () -> agencyAdminService.findAgencyById(AGENCY_ID));
  }

  @Test
  void
      findAgencyById_Should_useTenantUnawareRepository_When_authenticatedUserHasNoBoundTenant() {
    // A Platform Admin's JWT carries no tenantId claim (#265). The tenant-aware search widens
    // for exactly this signal, so the detail lookup must match — otherwise the row is visible
    // in the overview but returns 404 on click.
    when(authenticatedUser.getTenantId()).thenReturn(null);
    Agency agency = new Agency();
    when(agencyTenantUnawareRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));

    Agency result = agencyAdminService.findAgencyById(AGENCY_ID);

    assertThat(result, is(agency));
    verifyNoInteractions(agencyRepository);
  }

  @Test
  void
      findAgencyById_Should_useTenantUnawareRepository_When_technicalTenantSentinelIsBound() {
    // Technical/super context is represented by tenant 0 in both TenantContext and the
    // JWT claim path. The tenant-aware repository would apply the Hibernate tenantFilter
    // even for tenant 0 through the JPQL findById, so route through the unaware repo.
    when(authenticatedUser.getTenantId()).thenReturn(0L);
    Agency agency = new Agency();
    when(agencyTenantUnawareRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));

    Agency result = agencyAdminService.findAgencyById(AGENCY_ID);

    assertThat(result, is(agency));
    verifyNoInteractions(agencyRepository);
  }

  @Test
  void
      findAgencyById_Should_useTenantAwareRepository_When_tenantScopedAdminIsBoundToTenant() {
    // Tenant-scoped and agency-scoped administrators must remain restricted to their
    // authorised agencies (#265 acceptance). Only Platform Admin widens.
    when(authenticatedUser.getTenantId()).thenReturn(42L);
    Agency agency = new Agency();
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));

    Agency result = agencyAdminService.findAgencyById(AGENCY_ID);

    assertThat(result, is(agency));
    verifyNoInteractions(agencyTenantUnawareRepository);
  }

  @Test
  void
      findAgencyById_Should_ThrowNotFoundException_When_platformAdminAndAgencyMissing() {
    when(authenticatedUser.getTenantId()).thenReturn(null);
    when(agencyTenantUnawareRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    assertThrows(NotFoundException.class, () -> agencyAdminService.findAgencyById(AGENCY_ID));
  }

  @Test
  void changeAgencyType_Should_throwNotFoundException_When_agencyWasNotFound() {
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    assertThrows(NotFoundException.class,
        () -> agencyAdminService.changeAgencyType(AGENCY_ID, mock(AgencyTypeRequestDTO.class)));
  }

  @Test
  void changeAgencyType_Should_throwConflictExceptionWithCorrectReason_When_agencyHasAlreadyTypeTeamAgency() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setTeamAgency(true);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    var requestDTO = new AgencyTypeRequestDTO().agencyType(TEAM_AGENCY);

    try {
      agencyAdminService.changeAgencyType(AGENCY_ID, requestDTO);
      fail("ConflictException not thrown");
    } catch (ConflictException exception) {
      assertThat(AGENCY_IS_ALREADY_TEAM_AGENCY, is(exception.getHttpStatusExceptionReason()));
    }
  }

  @Test
  void changeAgencyType_Should_throwConflictExceptionWithCorrectReason_When_agencyHasAlreadyTypeDefault() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setTeamAgency(false);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    var requestDTO = new AgencyTypeRequestDTO().agencyType(DEFAULT_AGENCY);

    try {
      agencyAdminService.changeAgencyType(AGENCY_ID, requestDTO);
      fail("ConflictException not thrown");
    } catch (ConflictException exception) {
      assertThat(AGENCY_IS_ALREADY_DEFAULT_AGENCY, is(exception.getHttpStatusExceptionReason()));
    }
  }

  @Test
  void changeAgencyType_Should_callUserAdminServiceAndSaveChangedAgency_When_agencyCanBeChanged() {
    var agency = this.easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    var requestDTO = new AgencyTypeRequestDTO().agencyType(DEFAULT_AGENCY);

    agencyAdminService.changeAgencyType(AGENCY_ID, requestDTO);

    verify(this.userAdminService).adaptRelatedConsultantsForChange(AGENCY_ID,
        requestDTO.getAgencyType().getValue());
    verify(this.agencyRepository).save(any());
  }

  @Test
  void updateAgency_Should_passOwnCaseSharingModeBeforeAndAfterToTheChangeLog() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setTeamAgency(false);
    agency.setSettings("{\"caseSharingMode\":\"CASE_HANDOVER\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());

    agencyAdminService.updateAgency(AGENCY_ID, updateWithSettings(agency,
        new Settings().caseSharingMode(
            de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING)));

    verify(caseSharingChangeRecorder).recordIfEffectiveModelChanged(
        agency.getId(), agency.getTenantId(),
        de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER, false,
        de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING, true,
        de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_SETTINGS);
  }

  private Agency agencyWithOwnMode(String mode, boolean teamAgency) {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setId(AGENCY_ID);
    agency.setTeamAgency(teamAgency);
    agency.setSettings(mode == null ? "{}" : "{\"caseSharingMode\":\"" + mode + "\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());
    return agency;
  }

  /** The agency as last saved: the update stores a merged copy, not the loaded entity. */
  private Agency saveOwnMode(Agency agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode mode) {
    agencyAdminService.updateAgency(AGENCY_ID, updateWithSettings(agency, new Settings().caseSharingMode(mode)));
    verify(agencyRepository, org.mockito.Mockito.atLeastOnce()).save(agencyArgumentCaptor.capture());
    return agencyArgumentCaptor.getValue();
  }

  @Test
  void updateAgency_Should_makeTheCentreATeamCentre_When_TeamberatungIsChosen() {
    var agency = agencyWithOwnMode("CASE_HANDOVER", false);

    var saved = saveOwnMode(agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING);

    verify(userAdminService).adaptRelatedConsultantsForChange(AGENCY_ID, "TEAM_AGENCY");
    assertThat(saved.isTeamAgency(), is(true));
  }

  @Test
  void updateAgency_Should_makeTheCentreADefaultCentre_When_TeamberatungIsLeft() {
    var agency = agencyWithOwnMode("TEAM_COUNSELLING", true);

    var saved = saveOwnMode(agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE);

    verify(userAdminService).adaptRelatedConsultantsForChange(AGENCY_ID, "DEFAULT_AGENCY");
    assertThat(saved.isTeamAgency(), is(false));
  }

  @Test
  void updateAgency_Should_leaveTheType_When_TeamberatungIsNotInvolved() {
    // a legacy centre with both on: choosing case handover again must not end its team cases
    var agency = agencyWithOwnMode("NONE", true);

    var saved = saveOwnMode(agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER);

    verify(userAdminService, never()).adaptRelatedConsultantsForChange(any(), any());
    assertThat(saved.isTeamAgency(), is(true));
  }

  @Test
  void updateAgency_Should_leaveTheType_When_TheModeIsUnchanged() {
    var agency = agencyWithOwnMode("TEAM_COUNSELLING", false);

    var saved = saveOwnMode(agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING);

    verify(userAdminService, never()).adaptRelatedConsultantsForChange(any(), any());
    verify(userAdminService, never()).stampCaseSharingBeforeSettingChange(any());
  }

  @ParameterizedTest
  @CsvSource({"CASE_HANDOVER, NONE", "NONE, CASE_HANDOVER", ", NONE"})
  void updateAgency_Should_stampRunningCasesFirst_When_TheCaseSharingToggleChanges(
      String before, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode after) {
    var agency = agencyWithOwnMode(before, false);

    saveOwnMode(agency, after);

    verify(userAdminService).stampCaseSharingBeforeSettingChange(AGENCY_ID);
    verify(userAdminService, never()).adaptRelatedConsultantsForChange(any(), any());
  }

  @Test
  void updateAgency_Should_refuseTheChange_When_UserServiceCannotStampTheRunningCases() {
    var agency = agencyWithOwnMode("CASE_HANDOVER", false);
    var unavailable = org.springframework.web.client.HttpServerErrorException.create(
        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "unavailable",
        org.springframework.http.HttpHeaders.EMPTY, new byte[0], null);
    org.mockito.Mockito.doThrow(unavailable)
        .when(userAdminService).stampCaseSharingBeforeSettingChange(AGENCY_ID);
    var update = updateWithSettings(agency, new Settings().caseSharingMode(
        de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE));

    // the exception leaves the @Transactional method, so the new setting is never committed
    org.junit.jupiter.api.Assertions.assertThrows(
        org.springframework.web.client.HttpServerErrorException.class,
        () -> agencyAdminService.updateAgency(AGENCY_ID, update));

    verify(caseSharingChangeRecorder, never()).recordIfEffectiveModelChanged(
        any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any(),
        org.mockito.ArgumentMatchers.anyBoolean(), any());
  }

  @Test
  void updateAgency_Should_onlyStampRunningCases_When_TheCentreIsAlreadyATeamCentre() {
    var agency = agencyWithOwnMode("CASE_HANDOVER", true);

    var saved = saveOwnMode(agency, de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING);

    verify(userAdminService, never()).adaptRelatedConsultantsForChange(any(), any());
    verify(userAdminService).stampCaseSharingBeforeSettingChange(AGENCY_ID);
    assertThat(saved.isTeamAgency(), is(true));
  }

  @Test
  void changeAgencyType_Should_passTeamAgencyBeforeAndAfterToTheChangeLog() {
    var agency = this.easyRandom.nextObject(Agency.class);
    agency.setTeamAgency(false);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));

    agencyAdminService.changeAgencyType(AGENCY_ID, new AgencyTypeRequestDTO().agencyType(TEAM_AGENCY));

    verify(caseSharingChangeRecorder).recordIfEffectiveModelChanged(
        agency.getId(), agency.getTenantId(), null, false, null, true,
        de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeSource.AGENCY_TYPE);
  }

  @Test
  void updateAgency_Should_saveAndLogTheChange_When_TenantDataIsUnavailable() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setTeamAgency(false);
    agency.setSettings("{\"caseSharingMode\":\"CASE_HANDOVER\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    ReflectionTestUtils.setField(agencyAdminService, "agencySettingsService", new AgencySettingsService());
    var tenantService = mock(de.caritas.cob.agencyservice.api.service.TenantService.class);
    when(tenantService.getRestrictedTenantDataForPermissionPolicies(any()))
        .thenThrow(new org.springframework.web.client.RestClientException("TenantService down"));
    var changeRepository = mock(
        de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChangeRepository.class);
    ReflectionTestUtils.setField(agencyAdminService, "caseSharingChangeRecorder",
        new de.caritas.cob.agencyservice.api.admin.service.casesharing.AgencyCaseSharingChangeRecorder(
            changeRepository,
            mock(de.caritas.cob.agencyservice.api.repository.casesharingchange
                .AgencyCaseSharingStateRepository.class),
            tenantService, authenticatedUser));
    var changeCaptor = ArgumentCaptor.forClass(
        de.caritas.cob.agencyservice.api.repository.casesharingchange.AgencyCaseSharingChange.class);

    agencyAdminService.updateAgency(AGENCY_ID, updateWithSettings(agency,
        new Settings().caseSharingMode(
            de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.NONE)));

    verify(agencyRepository).save(any());
    verify(changeRepository).save(changeCaptor.capture());
    assertThat(changeCaptor.getValue().getPreviousModel(), is("CASE_HANDOVER"));
    assertThat(changeCaptor.getValue().getNewModel(), is("NONE"));
  }

  @Test
  void updateAgency_Should_storeAgencyWideLegalTexts_SanitizedNotVerbatim() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    when(legalContentSanitizer.sanitizeToJson(Map.of("de", "<p>DSE</p><script>x</script>")))
        .thenReturn("{\"de\":\"<p>DSE</p>\"}");
    when(legalContentSanitizer.sanitizeToJson(Map.of("de", "<p>Impressum</p>")))
        .thenReturn("{\"de\":\"<p>Impressum</p>\"}");

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(
        new AgencyLegalContentDTO()
            .privacy(Map.of("de", "<p>DSE</p><script>x</script>"))
            .impressum(Map.of("de", "<p>Impressum</p>")));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    // Admin-authored HTML must take the same sanitisation path as the department texts.
    assertEquals("{\"de\":\"<p>DSE</p>\"}", agencyArgumentCaptor.getValue().getContentDpp());
    assertEquals(
        "{\"de\":\"<p>Impressum</p>\"}", agencyArgumentCaptor.getValue().getContentImprint());
  }

  @Test
  void updateAgency_Should_recordNoVersion_When_theLegalWordingDidNotChange() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(null);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    // Changeset 0031 deliberately backfills no history, so an agency that already had legal texts
    // has NO open version to deduplicate against. Without the change check, the first unrelated
    // update - a phone number, the opening hours - would snapshot the untouched old wording stamped
    // with the current time and assert the policy came into force at that moment.
    verifyNoInteractions(legalTextVersionService);
  }

  @Test
  void updateAgency_Should_recordAVersion_When_theLegalWordingChanged() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setId(AGENCY_ID);
    agency.setContentDpp("{\"de\":\"<p>alt</p>\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    when(legalContentSanitizer.sanitizeToJson(Map.of("de", "<p>neu</p>")))
        .thenReturn("{\"de\":\"<p>neu</p>\"}");

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(new AgencyLegalContentDTO().privacy(Map.of("de", "<p>neu</p>")));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    // The agency level has no publication status, so a save IS the publish - but only when the
    // wording actually moved.
    verify(legalTextVersionService)
        .recordPublication(
            eq(LegalTextLevel.AGENCY),
            eq(AGENCY_ID),
            eq(LegalTextKind.DPP),
            any(),
            eq("{\"de\":\"<p>neu</p>\"}"),
            any());
  }

  @Test
  void updateAgency_Should_keepStoredLegalTexts_When_updateCarriesNoContent() {
    // The defect class this epic exists to remove: an update about something else — a phone
    // number, an opening hour — must never wipe a legally required document.
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setContentDpp("{\"de\":\"<p>bestehende DSE</p>\"}");
    agency.setContentImprint("{\"de\":\"<p>bestehendes Impressum</p>\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(null);

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals(
        "{\"de\":\"<p>bestehende DSE</p>\"}", agencyArgumentCaptor.getValue().getContentDpp());
    assertEquals(
        "{\"de\":\"<p>bestehendes Impressum</p>\"}",
        agencyArgumentCaptor.getValue().getContentImprint());
  }

  @Test
  void updateAgency_Should_keepTheOtherText_When_onlyOneKindIsSent() {
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setContentImprint("{\"de\":\"<p>bestehendes Impressum</p>\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    when(legalContentSanitizer.sanitizeToJson(Map.of("de", "<p>neue DSE</p>")))
        .thenReturn("{\"de\":\"<p>neue DSE</p>\"}");

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(
        new AgencyLegalContentDTO().privacy(Map.of("de", "<p>neue DSE</p>")));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals("{\"de\":\"<p>neue DSE</p>\"}", agencyArgumentCaptor.getValue().getContentDpp());
    assertEquals(
        "{\"de\":\"<p>bestehendes Impressum</p>\"}",
        agencyArgumentCaptor.getValue().getContentImprint());
  }

  @Test
  void updateAgency_Should_keepStoredLegalText_When_anEmptyMapIsSent() {
    // The generated request model initialises both maps to empty ones, so "I sent no privacy
    // policy" and "I sent an empty privacy policy" arrive identically. Treating that as a deletion
    // would hand the silent-wipe defect back to every partial update.
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setContentDpp("{\"de\":\"<p>bestehende DSE</p>\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(new AgencyLegalContentDTO().privacy(Map.of()));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals(
        "{\"de\":\"<p>bestehende DSE</p>\"}", agencyArgumentCaptor.getValue().getContentDpp());
  }

  @Test
  void updateAgency_Should_emptyLegalText_When_theLanguageKeyCarriesEmptyContent() {
    // Deliberate removal stays possible — it just has to name the language, which is exactly what
    // an emptied editor sends.
    var agency = this.easyRandom.nextObject(Agency.class);
    clearDataProtection(agency);
    agency.setCounsellingRelations(null);
    agency.setContentDpp("{\"de\":\"<p>bestehende DSE</p>\"}");
    when(agencyRepository.findLockedById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(agencyRepository.save(any())).thenReturn(agency);
    when(legalContentSanitizer.sanitizeToJson(Map.of("de", ""))).thenReturn("{\"de\":\"\"}");

    var updateAgencyDTO = this.easyRandom.nextObject(UpdateAgencyDTO.class);
    updateAgencyDTO.setContent(new AgencyLegalContentDTO().privacy(Map.of("de", "")));

    agencyAdminService.updateAgency(AGENCY_ID, updateAgencyDTO);

    verify(agencyRepository).save(agencyArgumentCaptor.capture());
    assertEquals("{\"de\":\"\"}", agencyArgumentCaptor.getValue().getContentDpp());
  }

  @Test
  void deleteAgency_Should_ThrowNotFoundException_WhenAgencyIsNotFound() {
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    assertThrows(NotFoundException.class, () -> agencyAdminService.deleteAgency(AGENCY_ID));
  }

  @Test
  void deleteAgency_Should_markTheAgencyThenHaveUserServiceDeleteWhatBelongsToIt() {
    var agency = this.easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(userAdminService.markAgencyContentsForDeletion(AGENCY_ID))
        .thenReturn(
            new de.caritas.cob.agencyservice.useradminservice.generated.web.model
                    .AgencyDeletionResultDTO()
                .complete(false)
                .invites(1L)
                .adviceSeekers(2L)
                .keptAdviceSeekerSessions(3L)
                .openEnquiries(4L)
                .consultantsDeleted(5L)
                .consultantsUnassigned(6L)
                .agencyAdmins(7L)
                .groupChats(8L)
                .failures(
                    List.of(
                        new de.caritas.cob.agencyservice.useradminservice.generated.web.model
                                .AgencyDeletionFailureDTO()
                            .kind(
                                de.caritas.cob.agencyservice.useradminservice.generated.web.model
                                    .AgencyDeletionFailureDTO.KindEnum.CONSULTANT)
                            .id("c1")
                            .reason("IllegalStateException"))));

    var result = agencyAdminService.deleteAgency(AGENCY_ID);

    var order = org.mockito.Mockito.inOrder(agencyDeletionMarker, userAdminService);
    order.verify(agencyDeletionMarker).mark(AGENCY_ID);
    order.verify(userAdminService).markAgencyContentsForDeletion(AGENCY_ID);
    assertEquals(false, result.getComplete());
    assertEquals(2L, result.getAdviceSeekers());
    assertEquals(6L, result.getConsultantsUnassigned());
    assertEquals(8L, result.getGroupChats());
    assertEquals(
        de.caritas.cob.agencyservice.api.model.AgencyDeletionFailureDTO.KindEnum.CONSULTANT,
        result.getFailures().get(0).getKind());
    assertEquals("c1", result.getFailures().get(0).getId());
  }

  @Test
  void deleteAgency_Should_keepTheMarkAndAnswerServiceUnavailable_When_UserServiceIsDown() {
    var agency = this.easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(userAdminService.markAgencyContentsForDeletion(AGENCY_ID))
        .thenThrow(new org.springframework.web.client.ResourceAccessException("down"));

    var thrown =
        assertThrows(
            org.springframework.web.server.ResponseStatusException.class,
            () -> agencyAdminService.deleteAgency(AGENCY_ID));

    assertEquals(503, thrown.getStatusCode().value());
    verify(agencyDeletionMarker).mark(AGENCY_ID);
  }

  @Test
  void deleteAgency_Should_markNothing_When_UserServiceRefusesTheCaller() {
    var agency = this.easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(userAdminService.getAgencyDeletionPreview(AGENCY_ID))
        .thenThrow(
            org.springframework.web.client.HttpClientErrorException.create(
                org.springframework.http.HttpStatus.FORBIDDEN, "Forbidden", null, null, null));

    assertThrows(
        org.springframework.security.access.AccessDeniedException.class,
        () -> agencyAdminService.deleteAgency(AGENCY_ID));

    org.mockito.Mockito.verifyNoInteractions(agencyDeletionMarker);
    verify(userAdminService, org.mockito.Mockito.never()).markAgencyContentsForDeletion(any());
  }

  @Test
  void deleteAgency_Should_markNothing_When_UserServiceCannotBeAskedFirst() {
    var agency = this.easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.of(agency));
    when(userAdminService.getAgencyDeletionPreview(AGENCY_ID))
        .thenThrow(new org.springframework.web.client.ResourceAccessException("down"));

    var thrown =
        assertThrows(
            org.springframework.web.server.ResponseStatusException.class,
            () -> agencyAdminService.deleteAgency(AGENCY_ID));

    assertEquals(503, thrown.getStatusCode().value());
    org.mockito.Mockito.verifyNoInteractions(agencyDeletionMarker);
  }

  @Test
  void deleteAgency_Should_markNothing_When_theAgencyIsNotFound() {
    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());

    assertThrows(NotFoundException.class, () -> agencyAdminService.deleteAgency(AGENCY_ID));

    org.mockito.Mockito.verifyNoInteractions(agencyDeletionMarker);
    verify(userAdminService, org.mockito.Mockito.never()).markAgencyContentsForDeletion(any());
  }

}
