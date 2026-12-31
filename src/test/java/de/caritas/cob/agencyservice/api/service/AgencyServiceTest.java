package de.caritas.cob.agencyservice.api.service;

import de.caritas.cob.agencyservice.api.service.legal.ResolvedLegalText;
import de.caritas.cob.agencyservice.api.service.legal.LegalTextSourceLevel;
import de.caritas.cob.agencyservice.api.service.legal.LegalTextInheritanceResolver;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_ID;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_IDS_LIST;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_LIST;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_LIST_WITH_TOPICS;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_OFFLINE;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_ONLINE_U25;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_RESPONSE_DTO;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.AGENCY_SUCHT;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.CONSULTING_TYPE_EMIGRATION;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.CONSULTING_TYPE_SETTINGS_EMIGRATION;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.CONSULTING_TYPE_SETTINGS_WITHOUT_WHITESPOT_AGENCY;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.CONSULTING_TYPE_SUCHT;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.EMPTY_AGENCY_LIST;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.FIELD_AGENCY_ID;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.POSTCODE;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.TOPIC_ID_LIST;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.VALID_POSTCODE;
import static de.caritas.cob.agencyservice.testHelper.TestConstants.VALID_POSTCODE_LENGTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.CoreMatchers.everyItem;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySettingsService;
import de.caritas.cob.agencyservice.api.admin.service.agency.DemographicsConverter;
import de.caritas.cob.agencyservice.api.admin.service.agencyadmincontrol.AgencyAdminControlsService;
import de.caritas.cob.agencyservice.api.exception.MissingConsultingTypeException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.BadRequestException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.InternalServerErrorException;
import de.caritas.cob.agencyservice.api.exception.httpresponses.NotFoundException;
import de.caritas.cob.agencyservice.api.manager.consultingtype.ConsultingTypeManager;
import de.caritas.cob.agencyservice.api.model.AgencyResponseDTO;
import de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agency.AgencyRepository;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalTextKind;
import de.caritas.cob.agencyservice.api.service.matrix.AgencyMatrixPasswordCipher;
import de.caritas.cob.agencyservice.api.service.matrix.MatrixProvisioningService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.testHelper.LegallyReleasedAgency;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.RegistrationDTO;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.ExtendedConsultingTypeResponseDTO;
import de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.RegistrationDTO;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings;
import io.swagger.models.auth.In;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.Optional;
import javax.swing.text.html.Option;
import org.hamcrest.collection.IsEmptyCollection;
import org.jeasy.random.EasyRandom;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class AgencyServiceTest {

  @org.junit.Test
  public void contactDetailsRequireMatchingTenantAndActiveAgency() {
    Agency agency =
        LegallyReleasedAgency.builder()
            .id(42L)
            .tenantId(7L)
            .name("Counselling Centre")
            .consultingTypeId(1)
            .phone("+49 30 123")
            .email("centre@example.org")
            .openingHours("Mon-Fri 9-17")
            .build();
    when(agencyRepository.findByIdAndDeleteDateNull(42L)).thenReturn(Optional.of(agency));

    var details = agencyService.getContactDetails(42L, 7L);

    org.assertj.core.api.Assertions.assertThat(details).isPresent();
    org.assertj.core.api.Assertions.assertThat(details.orElseThrow().phone())
        .isEqualTo("+49 30 123");
    org.assertj.core.api.Assertions.assertThat(details.orElseThrow().email())
        .isEqualTo("centre@example.org");
    org.assertj.core.api.Assertions.assertThat(details.orElseThrow().openingHours())
        .isEqualTo("Mon-Fri 9-17");
    org.assertj.core.api.Assertions.assertThat(agencyService.getContactDetails(42L, 8L))
        .isEmpty();
    org.assertj.core.api.Assertions.assertThat(agencyService.getContactDetails(43L, 7L))
        .isEmpty();
  }

  /**
   * ADR-021 decision 9: AgencyService no longer decides what is in force — it asks the resolver.
   * The default here is "nothing authored anywhere", so a test that cares about the legal flags has
   * to say so explicitly instead of inheriting an accident of the fixture data.
   */
  @org.junit.Before
  public void stubLegalResolutionAsEmpty() {
    org.mockito.Mockito.lenient()
        .when(legalTextInheritanceResolver.resolveDppForList(any(), any(), any()))
        .thenReturn(ResolvedLegalText.none());
    org.mockito.Mockito.lenient()
        .when(legalTextInheritanceResolver.resolveImprintForList(any(), any(), any()))
        .thenReturn(ResolvedLegalText.none());
  }

  private static ResolvedLegalText resolved(LegalTextSourceLevel level) {
    return new ResolvedLegalText("{\"de\":\"<p>x</p>\"}", null, level, null);
  }

  private static final Integer AGE = null;
  private static final String GENDER = null;

  private static final String COUNSELLING_RELATION = null;

  @InjectMocks
  private AgencyService agencyService;

  @Mock
  ConsultingTypeManager consultingTypeManager;

  @Mock
  TenantService tenantService;
  @Mock
  private LegalTextInheritanceResolver legalTextInheritanceResolver;


  @Mock
  DemographicsConverter demographicsConverter;

  @Mock
  private AgencyRepository agencyRepository;

  @Mock
  CentralDataProtectionTemplateService centralDataProtectionTemplateService;

  @Mock
  AgencySettingsService agencySettingsService;

  @Mock
  AgencyAdminControlsService agencyAdminControlsService;

  @org.mockito.Spy
  private final de.caritas.cob.agencyservice.api.converter.AgencyEffectivePermissionSettingsApplier
      effectivePermissionSettingsApplier =
          new de.caritas.cob.agencyservice.api.converter.AgencyEffectivePermissionSettingsApplier();

  @Mock
  ApplicationSettingsService applicationSettingsService;

  @Mock
  private MatrixProvisioningService matrixProvisioningService;

  @Mock
  private AgencyMatrixPasswordCipher matrixPasswordCipher;

  private static final Long TENANT_ID = null;

  @org.junit.Before
  public void setUp() {
    ensureAgencyTopics(AGENCY_SUCHT);
    ensureAgencyTopics(AGENCY_ONLINE_U25);
    ensureAgencyTopics(AGENCY_OFFLINE);
    when(agencySettingsService.toSettings(any())).thenReturn(new de.caritas.cob.agencyservice.api.model.Settings());
  }

  private void ensureAgencyTopics(Agency agency) {
    if (agency.getAgencyTopics() == null) {
      ReflectionTestUtils.setField(agency, "agencyTopics", Collections.emptyList());
    }
  }

  @After
  public void tearDown() {
    TenantContext.clear();
    ReflectionTestUtils.setField(agencyService, "multitenancy", false);
  }

  @Test
  public void getListOfAgencies_Should_ReturnServiceExceptionAndLogDatabaseError_OnDatabaseErrorFindByPostCodeAndConsultingType()
      throws MissingConsultingTypeException {

    DataAccessException dbEx = new DataAccessException("db error") {
    };

    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);
    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenThrow(dbEx);

    callGetAgencies();
  }

  private void callGetAgencies() {
    Optional<Integer> emptyTopicIds = Optional.empty();
    try {
      agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, emptyTopicIds);
      fail("Expected exception: ServiceException");
    } catch (InternalServerErrorException internalServerErrorException) {
      assertTrue("Excepted ServiceException thrown", true);
    }
  }

  @Test
  public void getListOfAgencies_Should_ReturnServiceException_OnInvalidWhiteSpotAgencyId()
      throws MissingConsultingTypeException {

    NumberFormatException nfEx = new NumberFormatException();

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenReturn(EMPTY_AGENCY_LIST);
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);
    when(agencyRepository.findByIdAndDeleteDateNull(Mockito.anyLong())).thenThrow(nfEx);

    callGetAgencies();
  }

  @Test
  public void getListOfAgencies_Should_ReturnServiceException_OnDatabaseErrorFindByIdAndDeleteDateNull()
      throws MissingConsultingTypeException {

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenReturn(EMPTY_AGENCY_LIST);
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    when(agencyRepository.findByIdAndDeleteDateNull(Mockito.anyLong()))
        .thenThrow(new NumberFormatException(""));

    callGetAgencies();
  }

  @Test
  public void getListOfAgencies_Should_ReturnListOfFullAgencyResponseDTO_WhenDBSelectIsSuccessfull()
      throws MissingConsultingTypeException {

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenReturn(AGENCY_LIST);
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, Optional.empty()),
        everyItem(instanceOf(FullAgencyResponseDTO.class)));
    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, Optional.empty()))
        .extracting(POSTCODE).contains(POSTCODE);
  }

  /** ORISO-TenantService#374, product decision of 2026-12-24: UserService opens no team case here. */
  @Test
  public void getAgencies_With_Ids_Should_ServeNoTeamCentre_When_TheTraegerHasCaseHandoverOff() {
    Agency formerTeamCentre = LegallyReleasedAgency.builder().id(104L).name("Team for years")
        .tenantId(14L).consultingTypeId(CONSULTING_TYPE_SUCHT).teamAgency(true).build();
    ensureAgencyTopics(formerTeamCentre);
    when(agencyRepository.findByIdIn(List.of(104L))).thenReturn(List.of(formerTeamCentre));
    var noCaseSharing = new RestrictedTenantDTO(
        java.util.Map.of("caseHandoverEnabled",
            new de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy()
                .value(false)
                .mode(de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode.SUGGESTED)),
        null, null).id(14L);
    Mockito.lenient().when(tenantService.getRestrictedTenantDataByTenantId(14L)).thenReturn(noCaseSharing);
    Mockito.lenient().when(tenantService.getRestrictedTenantDataByTenantIds(any())).thenReturn(List.of(noCaseSharing));
    Mockito.lenient().when(tenantService.getRestrictedTenantDataForPermissionPolicies(14L)).thenReturn(noCaseSharing);

    var served = agencyService.getAgencies(List.of(104L)).get(0);

    assertEquals(Boolean.FALSE, served.getTeamAgency());
    assertEquals("NONE", served.getSettings().getCaseSharing().getValue().getValue());
  }

  @Test
  public void getListOfAgencies_Should_serveTheEffectiveTeamFlag_When_theCentreChoseACaseSharingMode()
      throws MissingConsultingTypeException {
    Agency formerTeamCentre = LegallyReleasedAgency.builder().id(101L).name("Team, now handover")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).teamAgency(true).settings("handover").build();
    Agency newTeamCentre = LegallyReleasedAgency.builder().id(102L).name("Now team")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).teamAgency(false).settings("team").build();
    ensureAgencyTopics(formerTeamCentre);
    ensureAgencyTopics(newTeamCentre);
    when(agencySettingsService.toSettings("handover")).thenReturn(
        new de.caritas.cob.agencyservice.api.model.Settings().caseSharingMode(
            de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.CASE_HANDOVER));
    when(agencySettingsService.toSettings("team")).thenReturn(
        new de.caritas.cob.agencyservice.api.model.Settings().caseSharingMode(
            de.caritas.cob.agencyservice.api.model.AgencyCaseSharingMode.TEAM_COUNSELLING));
    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID))
        .thenReturn(new ArrayList<>(List.of(formerTeamCentre, newTeamCentre)));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    var teamById = agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
            Optional.empty()).stream()
        .collect(java.util.stream.Collectors.toMap(
            FullAgencyResponseDTO::getId, FullAgencyResponseDTO::getTeamAgency));

    assertEquals(Boolean.FALSE, teamById.get(101L));
    assertEquals(Boolean.TRUE, teamById.get(102L));
  }

  @Test
  public void getListOfAgencies_Should_MapDepartmentsWithLegalPublicationFlags()
      throws MissingConsultingTypeException {

    Agency agency = LegallyReleasedAgency.builder().id(100L).name("Zentrum").consultingTypeId(CONSULTING_TYPE_SUCHT)
        .build();
    AgencyTopic withLegal = AgencyTopic.builder().agency(agency).topicId(1L).build();
    AgencyTopic withoutLegal = AgencyTopic.builder().agency(agency).topicId(2L).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of(withLegal, withoutLegal));

    when(legalTextInheritanceResolver.resolveDppForList(org.mockito.ArgumentMatchers.eq(withLegal), any(), any()))
        .thenReturn(resolved(LegalTextSourceLevel.DEPARTMENT));
    when(legalTextInheritanceResolver.resolveImprintForList(org.mockito.ArgumentMatchers.eq(withLegal), any(), any()))
        .thenReturn(resolved(LegalTextSourceLevel.DEPARTMENT));

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID))
        .thenReturn(List.of(agency));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    var result =
        agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
            Optional.empty());

    var byTopicId = result.get(0).getDepartments().stream()
        .collect(java.util.stream.Collectors.toMap(d -> d.getTopicId(), d -> d));
    assertTrue(byTopicId.get(1L).getHasPublishedDpp());
    assertTrue(byTopicId.get(1L).getHasPublishedImprint());
    assertEquals(Boolean.FALSE, byTopicId.get(2L).getHasPublishedDpp());
    assertEquals(Boolean.FALSE, byTopicId.get(2L).getHasPublishedImprint());
  }

  @Test
  public void getListOfAgencies_Should_ReportAnInheritedDppAsPublished()
      throws MissingConsultingTypeException {

    // The measured defect (CONTEXT-legal-documents, "known traps"): hasPublishedDpp was computed
    // from the department level alone while DepartmentLegalService already fell back to the
    // agency-wide text, so a department reported false while /legal returned content and the
    // client hid a document that existed. Both now go through the same resolver.
    Agency agency = LegallyReleasedAgency.builder().id(100L).name("Zentrum").consultingTypeId(CONSULTING_TYPE_SUCHT)
        .contentDpp("{\"de\":\"<p>agenturweite DSE</p>\"}")
        .build();
    AgencyTopic departmentWithoutOwnText = AgencyTopic.builder().agency(agency).topicId(1L).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of(departmentWithoutOwnText));

    when(legalTextInheritanceResolver.resolveDppForList(org.mockito.ArgumentMatchers.eq(departmentWithoutOwnText), any(), any()))
        .thenReturn(resolved(LegalTextSourceLevel.AGENCY));

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID))
        .thenReturn(List.of(agency));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    var result =
        agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
            Optional.empty());

    assertTrue(result.get(0).getDepartments().get(0).getHasPublishedDpp());
  }

  @Test
  public void getListOfAgencies_Should_NotReportATextOfTheTraegerAsPublishedByTheCentre()
      throws MissingConsultingTypeException {

    // ORISO-Frontend#3068: the flags decide whether a client offers "the centre's" privacy policy
    // and imprint. A text only the Träger wrote is not the centre's, so both stay false.
    Agency agency = LegallyReleasedAgency.builder().id(100L).name("Zentrum").consultingTypeId(CONSULTING_TYPE_SUCHT)
        .build();
    AgencyTopic departmentWithoutCentreText = AgencyTopic.builder().agency(agency).topicId(1L).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of(departmentWithoutCentreText));

    when(legalTextInheritanceResolver.resolveDppForList(org.mockito.ArgumentMatchers.eq(departmentWithoutCentreText), any(), any()))
        .thenReturn(resolved(LegalTextSourceLevel.TENANT));
    when(legalTextInheritanceResolver.resolveImprintForList(org.mockito.ArgumentMatchers.eq(departmentWithoutCentreText), any(), any()))
        .thenReturn(resolved(LegalTextSourceLevel.TENANT));

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID))
        .thenReturn(List.of(agency));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    var result =
        agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
            Optional.empty());

    assertEquals(Boolean.FALSE, result.get(0).getDepartments().get(0).getHasPublishedDpp());
    assertEquals(Boolean.FALSE, result.get(0).getDepartments().get(0).getHasPublishedImprint());
  }

  @Test
  public void getListOfAgencies_Should_ReturnWhiteSpotAgency_WhenNoAgencyFoundForGivenPostcodeAndAgencyHasSetWhiteSpotAgency()
      throws MissingConsultingTypeException {

    Optional<Agency> agency = Optional.of(AGENCY_SUCHT);

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenReturn(EMPTY_AGENCY_LIST);
    when(agencyRepository.findByIdAndDeleteDateNull(Mockito.anyLong())).thenReturn(agency);
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, Optional.empty()))
        .extracting(FIELD_AGENCY_ID).contains(AGENCY_ID);
  }

  private Agency whiteSpotAgencyWithTopic(long topicId) {
    var agency = LegallyReleasedAgency.builder().id(AGENCY_ID).name("White spot").consultingTypeId(
        CONSULTING_TYPE_SUCHT).offline(false).isExternal(false).build();
    agency.setAgencyTopics(new ArrayList<>(List.of(
        de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic.builder()
            .agency(agency).topicId(topicId).build())));
    return agency;
  }

  @Test
  public void getListOfAgencies_Should_ReturnWhiteSpotAgency_When_ItCarriesTheSearchedTopic()
      throws MissingConsultingTypeException {
    when(agencyRepository.findByIdAndDeleteDateNull(Mockito.anyLong()))
        .thenReturn(Optional.of(whiteSpotAgencyWithTopic(2L)));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
        Optional.of(2))).extracting(FIELD_AGENCY_ID).containsExactly(AGENCY_ID);
  }

  @Test
  public void getListOfAgencies_Should_NotReturnWhiteSpotAgency_When_ItLacksTheSearchedTopic()
      throws MissingConsultingTypeException {
    when(agencyRepository.findByIdAndDeleteDateNull(Mockito.anyLong()))
        .thenReturn(Optional.of(whiteSpotAgencyWithTopic(3L)));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITH_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT,
        Optional.of(2)), IsEmptyCollection.empty());
  }

  @Test
  public void getListOfAgencies_Should_ReturnEmptyList_WhenNoAgencyFoundForGivenPostcodeAndAgencyHasNotSetWhiteSpotAgency()
      throws MissingConsultingTypeException {

    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID)).thenReturn(new ArrayList<>());
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITHOUT_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, Optional.empty()),
        IsEmptyCollection.empty());
  }

  @Test
  public void getListOfAgencies_Should_ReturnEmptyList_When_PostcodeSizeIsSmallerThanMinSettingsValue()
      throws MissingConsultingTypeException {

    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_EMIGRATION);

    assertThat(agencyService.getAgencies(Optional.of(VALID_POSTCODE), CONSULTING_TYPE_EMIGRATION, Optional.empty()),
        IsEmptyCollection.empty());
  }

  @Test
  public void getAgencies_With_Ids_Should_ReturnListOfAgencyResponseDTO_When_DBSelectIsSuccessfull() {

    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST))
        .thenReturn(AGENCY_LIST);

    AgencyResponseDTO result = agencyService.getAgencies(AGENCY_IDS_LIST).get(0);

    assertEquals(AGENCY_RESPONSE_DTO.getPostcode(), result.getPostcode());
    assertEquals(AGENCY_RESPONSE_DTO.getCity(), result.getCity());
    assertEquals(AGENCY_RESPONSE_DTO.getDescription(), result.getDescription());
    assertEquals(AGENCY_RESPONSE_DTO.getName(), result.getName());
    assertEquals(AGENCY_RESPONSE_DTO.getId(), result.getId());
    assertEquals(AGENCY_RESPONSE_DTO.getTeamAgency(), result.getTeamAgency());
    assertEquals(AGENCY_RESPONSE_DTO.getOffline(), result.getOffline());
    assertEquals(AGENCY_RESPONSE_DTO.getConsultingType(), result.getConsultingType());
    assertThat(agencyService.getAgencies(Collections.singletonList(AGENCY_ID)),
        everyItem(instanceOf(AgencyResponseDTO.class)));
  }

  @Test
  public void getAgencies_With_Ids_Should_MapContactFieldsAndResolvedDepartmentDetails() {

    // convertToAgencyResponseDTO maps the new contact fields and department details separately
    // from convertToFullAgencyResponseDTO, so the ID-based path needs its own coverage.
    Agency agency = LegallyReleasedAgency.builder().id(103L).name("Zentrum")
        .consultingTypeId(CONSULTING_TYPE_SUCHT)
        .street("Musterstraße").houseNumber("12a").phone("+49301234567")
        .openingHours("Mo-Fr 9-17 Uhr").floorBuilding("Haus B")
        .lat(52.520008).lng(13.404954).build();
    AgencyTopic overriding = AgencyTopic.builder().agency(agency).topicId(1L)
        .openingHours("Di+Do 14-18 Uhr").phoneExtension("-23").floorLocation("3. OG").build();
    AgencyTopic inheriting = AgencyTopic.builder().agency(agency).topicId(2L).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of(overriding, inheriting));

    when(agencyRepository.findByIdIn(List.of(103L))).thenReturn(List.of(agency));

    AgencyResponseDTO result = agencyService.getAgencies(List.of(103L)).get(0);

    assertEquals("Musterstraße", result.getStreet());
    assertEquals("12a", result.getHouseNumber());
    assertEquals("+49301234567", result.getPhone());
    assertEquals("Mo-Fr 9-17 Uhr", result.getOpeningHours());
    assertEquals(Double.valueOf(52.520008), result.getLat());
    assertEquals(Double.valueOf(13.404954), result.getLng());
    var byTopicId = result.getDepartments().stream()
        .collect(java.util.stream.Collectors.toMap(d -> d.getTopicId(), d -> d));
    assertEquals("Di+Do 14-18 Uhr", byTopicId.get(1L).getOpeningHours());
    assertEquals("-23", byTopicId.get(1L).getPhoneExtension());
    assertEquals("3. OG", byTopicId.get(1L).getFloorLocation());
    assertEquals("Mo-Fr 9-17 Uhr", byTopicId.get(2L).getOpeningHours());
    assertEquals(null, byTopicId.get(2L).getPhoneExtension());
    assertEquals("Haus B", byTopicId.get(2L).getFloorLocation());
  }

  @Test
  public void getAgencies_shouldOmitTenantlessLegacyRowsInMultiTenancy() {
    ReflectionTestUtils.setField(agencyService, "multitenancy", true);
    var legacy = LegallyReleasedAgency.builder().id(91L).name("Legacy without tenant")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    var assigned = LegallyReleasedAgency.builder().id(92L).name("Assigned centre").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ensureAgencyTopics(assigned);
    when(agencyRepository.findByIdIn(List.of(91L, 92L))).thenReturn(List.of(legacy, assigned));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO().id(14L));

    assertEquals(List.of(92L), agencyService.getAgencies(List.of(91L, 92L)).stream()
        .map(AgencyResponseDTO::getId).toList());
    verify(tenantService, org.mockito.Mockito.never()).getRestrictedTenantDataForPermissionPolicies(null);
  }

  @Test
  public void getAgencies_shouldKeepHealthyCentresWhenOnePolicyReadFails() {
    var unavailable = LegallyReleasedAgency.builder().id(91L).name("Unavailable policy").tenantId(13L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    var available = LegallyReleasedAgency.builder().id(92L).name("Available policy").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ensureAgencyTopics(available);
    when(agencyRepository.findByIdIn(List.of(91L, 92L))).thenReturn(List.of(unavailable, available));
    when(tenantService.getRestrictedTenantDataByTenantIds(any())).thenReturn(List.of(
        new RestrictedTenantDTO().id(14L), new RestrictedTenantDTO().id(99L),
        new RestrictedTenantDTO().id(13L), new RestrictedTenantDTO().id(13L)));
    when(tenantService.getRestrictedTenantDataByTenantId(13L))
        .thenThrow(new RestClientException("unavailable"));

    assertEquals(List.of(92L), agencyService.getAgencies(List.of(91L, 92L)).stream()
        .map(AgencyResponseDTO::getId).toList());
    verify(tenantService).getRestrictedTenantDataByTenantId(13L);
    verify(tenantService, Mockito.never()).getRestrictedTenantDataByTenantId(14L);
  }

  @Test
  public void getAgenciesByConsultingTypeReadsFreshBatchesAndKeepsSingleLookupFallback() {
    var first = LegallyReleasedAgency.builder().id(91L).tenantId(13L).name("Synthetic first")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    var second = LegallyReleasedAgency.builder().id(92L).tenantId(14L).name("Synthetic second")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ensureAgencyTopics(first);
    ensureAgencyTopics(second);
    when(agencyRepository.findByConsultingTypeId(CONSULTING_TYPE_SUCHT))
        .thenReturn(List.of(first, second));
    when(tenantService.getRestrictedTenantDataByTenantIds(any()))
        .thenReturn(List.of(new RestrictedTenantDTO().id(13L).active(false)))
        .thenThrow(new RestClientException("batch unavailable"));
    when(tenantService.getRestrictedTenantDataByTenantId(13L))
        .thenReturn(new RestrictedTenantDTO().id(13L).active(true));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO().id(14L).active(true));

    assertThat(agencyService.getAgencies(CONSULTING_TYPE_SUCHT))
        .extracting(AgencyResponseDTO::getOffline).containsExactly(true, false);
    assertThat(agencyService.getAgencies(CONSULTING_TYPE_SUCHT))
        .extracting(AgencyResponseDTO::getOffline).containsExactly(false, false);
    verify(tenantService, times(2)).getRestrictedTenantDataByTenantIds(any());
    verify(tenantService).getRestrictedTenantDataByTenantId(13L);
    verify(tenantService, times(2)).getRestrictedTenantDataByTenantId(14L);
  }

  @Test
  public void getAgencies_Should_ReadEachTenantsPolicyOncePerRequestAndRefreshOnTheNextRequest() {
    var first = LegallyReleasedAgency.builder().id(91L).name("Synthetic first").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    var second = LegallyReleasedAgency.builder().id(92L).name("Synthetic second").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(first, "agencyTopics", List.of());
    ReflectionTestUtils.setField(second, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(List.of(91L, 92L))).thenReturn(List.of(first, second));
    when(agencySettingsService.toSettings(any())).thenAnswer(invocation ->
        new de.caritas.cob.agencyservice.api.model.Settings().featureVideoCallsOneOnOneChatsEnabled(true));
    var off = new de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy()
        .value(false).mode(de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode.ENFORCED);
    var on = new de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy()
        .value(true).mode(de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode.ENFORCED);
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO(java.util.Map.of("featureVideoCallsOneOnOneChatsEnabled", off), null, null).id(14L))
        .thenReturn(new RestrictedTenantDTO(java.util.Map.of("featureVideoCallsOneOnOneChatsEnabled", on), null, null).id(14L));

    var before = agencyService.getAgencies(List.of(91L, 92L));
    before.forEach(agency -> assertEquals(false, agency.getSettings().getFeatureVideoCallsOneOnOneChatsEnabled()));
    var after = agencyService.getAgencies(List.of(91L, 92L));
    after.forEach(agency -> assertEquals(true, agency.getSettings().getFeatureVideoCallsOneOnOneChatsEnabled()));
    verify(tenantService, org.mockito.Mockito.times(2)).getRestrictedTenantDataByTenantId(14L);
  }

  @Test
  public void getAgencies_With_Ids_Should_ForceFeatureOff_When_PlatformDisallowsIt() {
    servePermissionAgency(new de.caritas.cob.agencyservice.api.model.Settings().featureCallsEnabled(true),
        new RestrictedTenantDTO(java.util.Map.of("featureCallsEnabled", enforced(false)), null, null));
    var result = agencyService.getAgencies(AGENCY_IDS_LIST).get(0);
    assertEquals(false, result.getSettings().getFeatureCallsEnabled());

  }

  @Test
  public void getAgencies_With_Ids_Should_ServeGroupChatOff_When_TraegerIsOffAndAgencyIsOn() {
    // ORISO-AgencyService#293: a Beratungsstelle may only restrict what its Träger allows.
    Agency agency = LegallyReleasedAgency.builder().id(9L).name("Flanders Beratung").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(List.of(9L))).thenReturn(List.of(agency));
    when(agencySettingsService.toSettings(any()))
        .thenReturn(new de.caritas.cob.agencyservice.api.model.Settings()
            .featureGroupChatV2Enabled(true)
            .featureInternalGroupChatEnabled(true)
            .featureSelfHelpGroupsEnabled(true));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO().id(14L).settings(
            new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings()
                .featureGroupChatV2Enabled(false)));

    var settings = agencyService.getAgencies(List.of(9L)).get(0).getSettings();

    assertEquals(false, settings.getFeatureGroupChatV2Enabled());
    assertEquals(false, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());
  }

  @Test
  public void getAgencies_With_Ids_Should_ForceOnlyOneFormatOff_When_PlatformDisallowsIt() {
    servePermissionAgency(new de.caritas.cob.agencyservice.api.model.Settings()
        .featureGroupChatV2Enabled(true).featureInternalGroupChatEnabled(true).featureSelfHelpGroupsEnabled(true),
        new RestrictedTenantDTO(java.util.Map.of("featureSelfHelpGroupsEnabled", enforced(false)), null, null));
    var settings = agencyService.getAgencies(AGENCY_IDS_LIST).get(0).getSettings();
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());
    assertEquals(true, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(true, settings.getFeatureGroupChatV2Enabled());

  }

  @Test
  public void getAgencies_With_Ids_Should_ForceBothFormatsOff_When_PlatformDisallowsLegacyGroupChatOnly() {
    servePermissionAgency(new de.caritas.cob.agencyservice.api.model.Settings()
        .featureGroupChatV2Enabled(true).featureInternalGroupChatEnabled(true).featureSelfHelpGroupsEnabled(true),
        new RestrictedTenantDTO().settings(new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings()
            .featureGroupChatV2Enabled(false)));
    var settings = agencyService.getAgencies(AGENCY_IDS_LIST).get(0).getSettings();
    assertEquals(false, settings.getFeatureGroupChatV2Enabled());
    assertEquals(false, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());

  }

  @Test
  public void getAgencies_With_Ids_Should_CascadeEveryCommonFlag_NotOnlyGroupChat() {
    Agency agency = LegallyReleasedAgency.builder().id(9L).name("Flanders Beratung").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(List.of(9L))).thenReturn(List.of(agency));
    when(agencySettingsService.toSettings(any()))
        .thenReturn(new de.caritas.cob.agencyservice.api.model.Settings()
            .featureCallsEnabled(true)
            .featureVideoCallsGroupChatsEnabled(false));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO().id(14L).settings(
            new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings()
                .featureCallsEnabled(false)
                .featureVideoCallsGroupChatsEnabled(true)
                .featureMediaAiScanSupervisionChatsEnabled(true)));

    var settings = agencyService.getAgencies(List.of(9L)).get(0).getSettings();

    assertEquals(false, settings.getFeatureCallsEnabled()); // Träger off wins
    assertEquals(false, settings.getFeatureVideoCallsGroupChatsEnabled()); // agency restricts
    assertEquals(true, settings.getFeatureMediaAiScanSupervisionChatsEnabled()); // inherited
  }

  @Test
  public void getAgencies_With_Ids_Should_TreatGroupChatV2AsMasterOverBothFormats() {
    Agency agency = LegallyReleasedAgency.builder().id(9L).name("Flanders Beratung").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(List.of(9L))).thenReturn(List.of(agency));
    when(agencySettingsService.toSettings(any()))
        .thenReturn(new de.caritas.cob.agencyservice.api.model.Settings()
            .featureGroupChatV2Enabled(false)
            .featureInternalGroupChatEnabled(true)
            .featureSelfHelpGroupsEnabled(true));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenReturn(new RestrictedTenantDTO().id(14L).settings(
            new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings()
                .featureGroupChatV2Enabled(true)
                .featureInternalGroupChatEnabled(true)
                .featureSelfHelpGroupsEnabled(true)));

    var settings = agencyService.getAgencies(List.of(9L)).get(0).getSettings();

    assertEquals(false, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());
  }

  @Test
  public void getAgencies_With_Ids_Should_ForceBothFormatsOff_When_PlatformDisallowsGroupChatMaster() {
    servePermissionAgency(new de.caritas.cob.agencyservice.api.model.Settings()
        .featureInternalGroupChatEnabled(true).featureSelfHelpGroupsEnabled(true),
        new RestrictedTenantDTO().settings(new de.caritas.cob.agencyservice.tenantservice.generated.web.model.Settings()
            .featureGroupChatV2Enabled(false).featureInternalGroupChatEnabled(true).featureSelfHelpGroupsEnabled(true)));
    var settings = agencyService.getAgencies(AGENCY_IDS_LIST).get(0).getSettings();
    assertEquals(false, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());

  }

  @Test
  public void getAgencies_With_Ids_Should_EnforceOneFormatOn_When_PlatformEnforcesOnlyThatFormat() {
    servePermissionAgency(new de.caritas.cob.agencyservice.api.model.Settings()
        .featureInternalGroupChatEnabled(false).featureSelfHelpGroupsEnabled(false),
        new RestrictedTenantDTO(java.util.Map.of("featureInternalGroupChatEnabled", enforced(true)), null, null));
    var settings = agencyService.getAgencies(AGENCY_IDS_LIST).get(0).getSettings();
    assertEquals(true, settings.getFeatureInternalGroupChatEnabled());
    assertEquals(false, settings.getFeatureSelfHelpGroupsEnabled());

  }

  @Test
  public void getAgencies_With_Ids_Should_NotExposeUnverifiedPermissions_When_TenantLookupFails() {
    Agency agency = LegallyReleasedAgency.builder().id(9L).name("Flanders Beratung").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(List.of(9L))).thenReturn(List.of(agency));
    when(tenantService.getRestrictedTenantDataByTenantId(14L))
        .thenThrow(new org.springframework.web.client.RestClientException("TenantService down"));

    org.junit.Assert.assertThrows(
        de.caritas.cob.agencyservice.api.exception.httpresponses.ServiceUnavailableException.class,
        () -> agencyService.getAgencies(List.of(9L)));
  }

  @Test
  public void policyLookupFailureShouldLogOnlySafeClassAndStatusThroughTheHttpHandler() {
    var agency = LegallyReleasedAgency.builder().id(9L).name("Test agency").consultingTypeId(1).tenantId(14L).build();
    when(agencyRepository.findByIdIn(List.of(9L))).thenReturn(List.of(agency));
    when(tenantService.getRestrictedTenantDataByTenantId(14L)).thenThrow(
        org.springframework.web.client.HttpServerErrorException.create(
            org.springframework.http.HttpStatus.BAD_GATEWAY,
            "upstream-token-secret", new org.springframework.http.HttpHeaders(),
            "private-upstream-body".getBytes(java.nio.charset.StandardCharsets.UTF_8),
            java.nio.charset.StandardCharsets.UTF_8));
    var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
    var serviceLogger = (ch.qos.logback.classic.Logger)
        org.slf4j.LoggerFactory.getLogger(AgencyService.class);
    var handlerLogger = (ch.qos.logback.classic.Logger)
        org.slf4j.LoggerFactory.getLogger(LogService.class);
    events.start();
    serviceLogger.addAppender(events);
    handlerLogger.addAppender(events);
    try {
      var failure = org.junit.Assert.assertThrows(
          de.caritas.cob.agencyservice.api.exception.httpresponses.ServiceUnavailableException.class,
          () -> agencyService.getAgencies(List.of(9L)));
      assertThat(failure.getCause()).isNull();
      var response = new de.caritas.cob.agencyservice.api.ApiResponseEntityExceptionHandler()
          .handleInternal(failure, Mockito.mock(org.springframework.web.context.request.WebRequest.class));
      assertThat(response.getStatusCode().value()).isEqualTo(503);
      assertThat(response.getBody()).isNull();
      assertThat(response.getHeaders().toString()).doesNotContain("upstream", "secret");
      assertThat(events.list).anySatisfy(event -> {
        assertThat(event.getFormattedMessage()).contains("BadGateway", "502");
        assertThat(event.getThrowableProxy()).isNull();
      });
      assertThat(events.list).allSatisfy(event -> {
        assertThat(event.getFormattedMessage()).doesNotContain(
            "upstream-token-secret", "private-upstream-body");
        assertThat(event.getThrowableProxy()).isNull();
      });
    } finally {
      serviceLogger.detachAppender(events);
      handlerLogger.detachAppender(events);
      events.stop();
    }
  }

  @Test
  public void getAgencies_With_Ids_Should_NotLeakAgencyAdminControls_OnThePublicResponse() {
    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST)).thenReturn(AGENCY_LIST);
    AgencyResponseDTO result = agencyService.getAgencies(AGENCY_IDS_LIST).get(0);

    // The public response must never carry the raw controls object — only the effective
    // (merged) feature flags. Guards against regressing to enrichSettingsWithAgencyAdminControls,
    // which used to attach it here.
    assertEquals(null, result.getSettings().getAgencyAdminControls());
  }

  @Test
  public void getAgencies_With_Ids_Should_ReturnCorrectOfflineFlag_When_AgencyIsOnline() {

    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST))
        .thenReturn(Collections.singletonList(AGENCY_ONLINE_U25));

    AgencyResponseDTO result = agencyService.getAgencies(Collections.singletonList(AGENCY_ID))
        .get(0);

    assertEquals(false, result.getOffline());
  }

  @Test
  public void getAgencies_With_Ids_Should_ReturnCorrectOfflineFlag_When_AgencyIsOffline() {

    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST))
        .thenReturn(Collections.singletonList(AGENCY_OFFLINE));

    AgencyResponseDTO result = agencyService.getAgencies(AGENCY_IDS_LIST).get(0);

    assertEquals(true, result.getOffline());
  }

  @Test
  public void getAgencies_Should_ReturnEmptyList_When_NoAgencyFoundForGivenId() {

    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST))
        .thenReturn(new ArrayList<>());

    assertThat(agencyService.getAgencies(AGENCY_IDS_LIST),
        IsEmptyCollection.empty());
  }

  @Test(expected = InternalServerErrorException.class)
  public void getAgencies_Should_ThrowInternalServerError_When_MissingConsultingTypeExceptionIsThrown()
      throws MissingConsultingTypeException {

    when(consultingTypeManager.getConsultingTypeSettings(anyInt()))
        .thenThrow(new MissingConsultingTypeException(""));
    agencyService.getAgencies(Optional.of(""), 0, Optional.empty());
  }

  @Test
  public void setAgencyOffline_Should_SaveAgency() {

    EasyRandom easyRandom = new EasyRandom();
    Agency agency = easyRandom.nextObject(Agency.class);
    when(agencyRepository.findById(agency.getId())).thenReturn(Optional.of(agency));
    agencyService.setAgencyOffline(agency.getId());
    verify(agencyRepository, times(1)).save(any());
  }

  @Test(expected = NotFoundException.class)
  public void setAgencyOffline_Should_ThrowNotFoundException_WhenAgencyIsNotFound() {

    when(agencyRepository.findById(AGENCY_ID)).thenReturn(Optional.empty());
    agencyService.setAgencyOffline(AGENCY_ID);

  }

  @Test(expected = BadRequestException.class)
  public void getAgenciesByConsultingType_Should_throwBadRequestException_When_ConsultingTypeIsInvalid()
      throws MissingConsultingTypeException {
    when(consultingTypeManager.getConsultingTypeSettings(-10))
        .thenThrow(new MissingConsultingTypeException(""));
    this.agencyService.getAgencies(-10);
  }

  @Test
  public void getAgencies_Should_searchWithoutTopic_When_TopicIdNotProvided()
      throws MissingConsultingTypeException {
    // given: topics are always on, but the profile's "add another agency" flow has no topic
    ExtendedConsultingTypeResponseDTO dto = new ExtendedConsultingTypeResponseDTO().registration(
        new RegistrationDTO().minPostcodeSize(5));
    when(consultingTypeManager.getConsultingTypeSettings(1)).thenReturn(dto);

    // when
    this.agencyService.getAgencies(Optional.of("12123"), 1, Optional.empty());

    // then
    verify(agencyRepository).searchWithoutTopic("12123", 5, 1, AGE, GENDER, COUNSELLING_RELATION,
        TENANT_ID);
    verify(agencyRepository, never()).searchWithTopic(any(), anyInt(), any(), anyInt(), any(),
        any(), any(), any());
    verifyNoInteractions(tenantService);
  }

  @Test
  public void getAgencies_Should_searchByTopicId_When_TopicIdProvided_WithoutAnyTenantSetting()
      throws MissingConsultingTypeException {
    // given
    ExtendedConsultingTypeResponseDTO dto = new ExtendedConsultingTypeResponseDTO().registration(
        new RegistrationDTO().minPostcodeSize(5));
    when(consultingTypeManager.getConsultingTypeSettings(1)).thenReturn(dto);

    // when
    this.agencyService.getAgencies(Optional.of("12123"), 1, Optional.of(2));

    // then
    verify(agencyRepository).searchWithTopic("12123", 5, 1, 2, AGE, GENDER, COUNSELLING_RELATION,
        TENANT_ID);
    verifyNoInteractions(tenantService);
  }

  private static Agency centre(long id, Long tenantId, String consent, long... topicIds) {
    var centre = LegallyReleasedAgency.builder().id(id).name("Centre " + id).consultingTypeId(1)
        .tenantId(tenantId).consentText(consent).build();
    ReflectionTestUtils.setField(centre, "agencyTopics", java.util.Arrays.stream(topicIds)
        .mapToObj(topic -> AgencyTopic.builder().agency(centre).topicId(topic).build()).toList());
    return centre;
  }

  private static Agency centre(long id, Long tenantId, long... topicIds) {
    return centre(id, tenantId, LegallyReleasedAgency.TEXT, topicIds);
  }

  /** The repository names these centres as candidates and hands them out by id. */
  private static void candidates(AgencyRepository repository, Agency... centres) {
    var projections = new org.springframework.data.projection.SpelAwareProxyProjectionFactory();
    var rows = java.util.Arrays.stream(centres).flatMap(centre -> centre.getAgencyTopics().stream())
        .map(topic -> {
          var row = new java.util.HashMap<String, Object>();
          row.put("tenantId", topic.getAgency().getTenantId());
          row.put("agencyId", topic.getAgency().getId());
          row.put("topicId", topic.getTopicId());
          return projections.createProjection(AgencyRepository.AvailableTopic.class, row);
        }).toList();
    when(repository.findAvailableAgencyTopics()).thenReturn(rows);
    Mockito.lenient().doAnswer(call -> {
      java.util.Collection<Long> ids = call.getArgument(0);
      return java.util.Arrays.stream(centres).filter(centre -> ids.contains(centre.getId()))
          .toList();
    }).when(repository).findForLegalCheck(any());
  }

  @Test
  public void topicLists_Should_SkipATopicWhoseLongConsentHasNoWording() {
    // ORISO-Frontend#3068: the search refuses such a centre, so its topic would be a dead end.
    for (String filler : List.of("<p> </p>", "&nbsp;", "{{legal_links}} ")) {
      var empty = "{\"de\":\"" + filler.repeat(400) + "\"}";
      candidates(agencyRepository, centre(1, 1L, 2), centre(2, 1L, empty, 3));
      when(tenantService.getRestrictedTenantDataByTenantIds(any()))
          .thenReturn(List.of(new RestrictedTenantDTO().id(1L).active(true)));

      assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(2);
      assertThat(agencyService.getAgenciesTopics()).containsExactly(2);
    }
  }

  @Test
  public void topicLists_Should_FindTheOneReleasedCentreAmongManyBlockedOnes() {
    var centres = new java.util.ArrayList<Agency>();
    for (long id = 1; id <= 250; id++) {
      centres.add(centre(id, null, "{\"de\":\"<p></p>\"}", 3, 4));
    }
    centres.add(centre(251, null, 3));
    candidates(agencyRepository, centres.toArray(Agency[]::new));

    assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(3);
  }

  @Test
  public void topicLists_Should_LoadNoFurtherCentre_When_EveryTopicIsFound() {
    candidates(agencyRepository, centre(1, null, 3), centre(2, null, 3), centre(3, null, 3));

    assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(3);
    verify(agencyRepository, times(1)).findForLegalCheck(Set.of(1L));
  }

  @Test
  public void getAgencies_Should_NotOfferACentreWithoutItsOwnLegalTexts()
      throws MissingConsultingTypeException {
    var blocked = LegallyReleasedAgency.builder().id(100L).name("Gesperrt")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).consentText(null).build();
    ReflectionTestUtils.setField(blocked, "agencyTopics",
        List.of(AgencyTopic.builder().agency(blocked).topicId(1L).build()));
    when(agencyRepository.searchWithoutTopic(VALID_POSTCODE, VALID_POSTCODE_LENGTH,
        CONSULTING_TYPE_SUCHT, AGE, GENDER, COUNSELLING_RELATION, TENANT_ID))
        .thenReturn(List.of(blocked));
    when(consultingTypeManager.getConsultingTypeSettings(Mockito.anyInt()))
        .thenReturn(CONSULTING_TYPE_SETTINGS_WITHOUT_WHITESPOT_AGENCY);

    assertThat(agencyService.getAgencies(
        Optional.of(VALID_POSTCODE), CONSULTING_TYPE_SUCHT, Optional.empty())).isEmpty();
  }

  @Test
  public void getAgenciesByIds_Should_ReportTheBlock_And_KeepTheCentreOnline() {
    // Direct links and counsellors read a centre by its id: they must learn why it is closed.
    var blocked = LegallyReleasedAgency.builder().id(100L).name("Gesperrt")
        .consultingTypeId(CONSULTING_TYPE_SUCHT).contentImprint(null).build();
    ReflectionTestUtils.setField(blocked, "agencyTopics",
        List.of(AgencyTopic.builder().agency(blocked).topicId(1L).build()));
    when(agencyRepository.findByIdIn(List.of(100L))).thenReturn(List.of(blocked));

    var answer = agencyService.getAgencies(List.of(100L)).get(0);

    assertThat(answer.getLegalTextsMissing()).isTrue();
    assertThat(answer.getLegallyBlockedTopicIds()).containsExactly(1L);
    assertThat(answer.getOffline()).isFalse();
  }

  @Test
  public void getAvailableTopicIdsForRegistration_Should_SeeEveryTenant_InSingleDomainMode() {
    var tenantUnaware = Mockito.mock(AgencyRepository.class);
    ReflectionTestUtils.setField(agencyService, "agencyTenantUnawareRepository", tenantUnaware);
    ReflectionTestUtils.setField(agencyService, "multitenancyWithSingleDomain", true);
    try {
      candidates(tenantUnaware, centre(1, 1L, 7), centre(2, 2L, 3, 7));
      when(tenantService.getRestrictedTenantDataByTenantIds(any())).thenReturn(List.of(
          new RestrictedTenantDTO().id(1L).active(true), new RestrictedTenantDTO().id(2L)));

      assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(3, 7);
      verify(agencyRepository, never()).findAvailableAgencyTopics();
    } finally {
      ReflectionTestUtils.setField(agencyService, "multitenancyWithSingleDomain", false);
    }
  }

  @Test
  public void getAvailableTopicIdsForRegistration_Should_SkipInactiveAndUnresolvableTenants() {
    candidates(agencyRepository, centre(1, null, 1), centre(2, 1L, 2), centre(3, 2L, 3),
        centre(4, 3L, 4));
    // one batch call; tenant 3 is missing from it and its own lookup fails (deleted Träger)
    when(tenantService.getRestrictedTenantDataByTenantIds(any())).thenReturn(List.of(
        new RestrictedTenantDTO().id(1L).active(true),
        new RestrictedTenantDTO().id(2L).active(false)));
    when(tenantService.getRestrictedTenantDataByTenantId(3L))
        .thenThrow(new org.springframework.web.client.RestClientException("404 Not Found"));

    assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(1, 2);
    verify(tenantService, times(1)).getRestrictedTenantDataByTenantIds(any());
    verify(tenantService, never()).isTenantInactive(any());
  }

  @Test
  public void getAvailableTopicIdsForRegistration_Should_FallBackToSingleLookups_When_TheBatchFails() {
    candidates(agencyRepository, centre(1, 1L, 2), centre(2, 2L, 3));
    when(tenantService.getRestrictedTenantDataByTenantIds(any()))
        .thenThrow(new org.springframework.web.client.RestClientException("batch down"));
    when(tenantService.getRestrictedTenantDataByTenantId(1L))
        .thenReturn(new RestrictedTenantDTO().id(1L));
    when(tenantService.getRestrictedTenantDataByTenantId(2L)).thenReturn(null);

    assertThat(agencyService.getAvailableTopicIdsForRegistration()).containsExactly(2);
  }

  @Test
  public void getAgencies_WithOnlyPostCodeAndTopicId_Should_ReturnEmptyList_When_NoAgencyFound() {

    assertThat(agencyService.getAgencies("99999", 1),
        IsEmptyCollection.empty());
  }

  @Test
  public void getAgencies_WithOnlyPostCodeAndTopicId_Should_ReturnResultList_When_AgencyFound() {

    when(agencyRepository.searchWithTopic("99999", 5, null,
        1, null, null, null, null))
        .thenReturn(AGENCY_LIST_WITH_TOPICS);

    var result = agencyService.getAgencies("99999", 1);

    assertThat(result).isNotEmpty();
  }

  private void servePermissionAgency(de.caritas.cob.agencyservice.api.model.Settings own, RestrictedTenantDTO parent) {
    var agency = LegallyReleasedAgency.builder().id(9L).name("Synthetic permission centre").tenantId(14L)
        .consultingTypeId(CONSULTING_TYPE_SUCHT).build();
    ReflectionTestUtils.setField(agency, "agencyTopics", List.of());
    when(agencyRepository.findByIdIn(AGENCY_IDS_LIST)).thenReturn(List.of(agency));
    when(agencySettingsService.toSettings(any())).thenReturn(own);
    when(tenantService.getRestrictedTenantDataByTenantId(14L)).thenReturn(parent.id(14L));
  }

  private de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy enforced(boolean value) {
    return new de.caritas.cob.agencyservice.tenantservice.generated.web.model.BooleanPermissionPolicy().value(value)
        .mode(de.caritas.cob.agencyservice.tenantservice.generated.web.model.PermissionPolicyMode.ENFORCED);
  }

}
