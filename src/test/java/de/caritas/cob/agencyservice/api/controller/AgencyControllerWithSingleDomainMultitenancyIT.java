package de.caritas.cob.agencyservice.api.controller;

import static de.caritas.cob.agencyservice.testHelper.PathConstants.PATH_GET_AGENCIES_WITH_IDS;
import static de.caritas.cob.agencyservice.testHelper.PathConstants.PATH_GET_LIST_OF_AGENCIES;
import static de.caritas.cob.agencyservice.testHelper.PathConstants.PATH_GET_LIST_OF_AGENCIES_BY_TENANT;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.caritas.cob.agencyservice.api.exception.MissingConsultingTypeException;
import de.caritas.cob.agencyservice.api.manager.consultingtype.ConsultingTypeManager;
import de.caritas.cob.agencyservice.api.service.TopicEnrichmentService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.applicationsettingsservice.generated.ApiClient;
import de.caritas.cob.agencyservice.applicationsettingsservice.generated.web.model.ApplicationSettingsDTO;
import de.caritas.cob.agencyservice.applicationsettingsservice.generated.web.model.SettingDTO;
import de.caritas.cob.agencyservice.config.apiclient.ApplicationSettingsApiControllerFactory;
import de.caritas.cob.agencyservice.config.apiclient.TenantServiceApiControllerFactory;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import de.caritas.cob.agencyservice.applicationsettingsservice.generated.web.ApplicationsettingsControllerApi;
import de.caritas.cob.agencyservice.tenantservice.generated.web.TenantControllerApi;

@SpringBootTest
@TestPropertySource(properties = {"feature.multitenancy.with.single.domain.enabled=true",
    "multitenancy.enabled=true"})
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("testing")
@Transactional
@Sql(scripts = "/database/AgencyDatabase.sql")
class AgencyControllerWithSingleDomainMultitenancyIT {

  private static final String VALID_COUNSELLING_RELATION_QUERY = "counsellingRelation=PARENTAL_COUNSELLING";
  private MockMvc mvc;

  @BeforeEach
  public void setup() {
    TenantContext.clear();
    mvc = MockMvcBuilders
        .webAppContextSetup(context)
        .apply(springSecurity())
        .build();
  }

  @MockitoBean
  private ConsultingTypeManager consultingTypeManager;

  @MockitoBean
  private TopicEnrichmentService topicEnrichmentService;

  /** Topics are always on; keep the topic catalogue local instead of calling the owner. */
  @MockitoBean
  private de.caritas.cob.agencyservice.api.service.TopicService topicService;

  @MockitoBean
  private ApplicationSettingsApiControllerFactory applicationSettingsApiControllerFactory;
  @MockitoBean
  private ApplicationsettingsControllerApi applicationsettingsControllerApi;

  @MockitoBean
  private TenantControllerApi tenantControllerApi;


  @MockitoBean
  private TenantServiceApiControllerFactory tenantServiceApiControllerFactory;

  @Autowired
  private WebApplicationContext context;


  @BeforeEach
  public void setUp() throws MissingConsultingTypeException {
    when(applicationSettingsApiControllerFactory.createControllerApi()).thenReturn(applicationsettingsControllerApi);
    when(applicationsettingsControllerApi.getApiClient()).thenReturn(new ApiClient());

    when(consultingTypeManager.getConsultingTypeSettings(anyInt()))
        .thenReturn(
            new de.caritas.cob.agencyservice.consultingtypeservice.generated.web.model.ExtendedConsultingTypeResponseDTO());
    when(applicationsettingsControllerApi.getApplicationSettings()).thenReturn(new ApplicationSettingsDTO()
        .mainTenantSubdomainForSingleDomainMultitenancy(new SettingDTO().value("app")));
    when(tenantControllerApi.getRestrictedTenantDataBySubdomain("app", null)).thenReturn(new RestrictedTenantDTO().id(0L));
    when(tenantServiceApiControllerFactory.createControllerApi()).thenReturn(tenantControllerApi);
    when(tenantControllerApi.getRestrictedTenantDataByTenantId(Mockito.anyLong()))
        .thenAnswer(call -> new RestrictedTenantDTO().id(call.getArgument(0)));
  }

  /**
   * Single domain: the request resolves to the main tenant (1 here), but registration searches
   * every Träger, so the offered topics must come from every Träger too (agency 1734, tenant 2).
   */
  @Test
  @Sql(scripts = {"/database/AgencyDatabase.sql", "/setTenants.sql"}, statements =
      "INSERT INTO AGENCY_TOPIC (ID, AGENCY_ID, TOPIC_ID, CREATE_DATE, UPDATE_DATE) "
          + "VALUES (17340, 1734, 77, '2026-12-11 10:00:00', '2026-12-11 10:00:00')")
  void getAvailableAgencyTopicIds_Should_IncludeTopicsOfEveryTenant() throws Exception {
    when(tenantControllerApi.getRestrictedTenantDataBySubdomain("app", null))
        .thenReturn(new RestrictedTenantDTO().id(1L));
    TenantContext.setCurrentTenant(1L);
    try {
      mvc.perform(get("/agencies/topics/available").accept(MediaType.APPLICATION_JSON))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", org.hamcrest.Matchers.hasItems(0, 1, 77)));
    } finally {
      TenantContext.clear();
    }
  }

  @Test
  void getAgencies_Should_ReturnOk_AndSkipConsultingTypeParamInAgencySearch_When_MatchingSearchParametersAreProvided() throws Exception {
    mvc.perform(

            get(PATH_GET_LIST_OF_AGENCIES + "?" + "postcode=99999" + "&"
                + "consultingType=19")
                .accept(MediaType.APPLICATION_JSON))

        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(6)));
  }

  @Test
  void getAgencies_Should_ReturnOk_When_MatchingSearchParametersAreProvided() throws Exception {
    ResultActions resultActions = mvc.perform(
            get(PATH_GET_LIST_OF_AGENCIES + "?" + "postcode=53001" + "&"
                + "consultingType=20" + "&" + VALID_COUNSELLING_RELATION_QUERY)
                .accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].id").value(0));
  }

  @Test
  void getAgencies_Should_ReturnNoContent_When_NonMatchingSearchParametersAreProvided() throws Exception {
    ResultActions resultActions = mvc.perform(
            get(PATH_GET_LIST_OF_AGENCIES + "?" + "postcode=53001" + "&"
                + "consultingType=20" + "&" + "counsellingRelation=RELATIVE_COUNSELLING")
                .accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)));
  }

  @Test
  void getAgencies_Should_ReturnOk_GetAgencyById_When_DifferentTenantAgencyIsRequested() throws Exception {
    // The actor is tenant 10; the projection must identify the requested agency's stored tenant.
    when(tenantControllerApi.getRestrictedTenantDataByTenantId(Mockito.anyLong()))
        .thenAnswer(call -> new RestrictedTenantDTO().id(call.getArgument(0)));
    when(tenantServiceApiControllerFactory.createControllerApi()).thenReturn(tenantControllerApi);
    mvc.perform(

            get(PATH_GET_AGENCIES_WITH_IDS + "1738")
                .header("tenantId", 10)
                .accept(MediaType.APPLICATION_JSON))

        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)));
  }

  /**
   * ORISO-Frontend#3066: an advice seeker registered with one Träger asks for a further centre. The
   * request may go to any Träger, so the search offers the centres of every one of them, as the
   * registration does.
   */
  @Test
  @Sql(scripts = {"/database/AgencyDatabase.sql", "/setTenants.sql"}, statements = {
      "INSERT INTO AGENCY_TOPIC (ID, AGENCY_ID, TOPIC_ID, CREATE_DATE, UPDATE_DATE) "
          + "VALUES (17340, 1734, 77, '2026-12-11 10:00:00', '2026-12-11 10:00:00')",
      "INSERT INTO AGENCY_POSTCODE_RANGE (ID, TENANT_ID, AGENCY_ID, POSTCODE_FROM, POSTCODE_TO, "
          + "CREATE_DATE, UPDATE_DATE) VALUES (99734, 2, 1734, '99999', '99999', "
          + "'2026-12-11 10:00:00', '2026-12-11 10:00:00')"})
  void getTenantAgencies_Should_FindTheCentreOfAnotherTenant_When_SingleDomain() throws Exception {
    when(tenantControllerApi.getRestrictedTenantDataBySubdomain("app", null))
        .thenReturn(new RestrictedTenantDTO().id(1L));
    TenantContext.setCurrentTenant(1L);
    try {
      mvc.perform(get(PATH_GET_LIST_OF_AGENCIES_BY_TENANT + "?postcode=99999&topicId=77")
              .with(org.springframework.security.test.web.servlet.request
                  .SecurityMockMvcRequestPostProcessors.jwt()
                  .jwt(token -> token.subject("asker").claim("tenantId", 1L))
                  .authorities(() -> de.caritas.cob.agencyservice.api.authorization.Authority
                      .AuthorityValue.SEARCH_AGENCIES_WITHIN_TENANT))
              .accept(MediaType.APPLICATION_JSON))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(1)))
          .andExpect(jsonPath("$[0].id").value(1734))
          .andExpect(jsonPath("$[0].tenantId").value(2));
    } finally {
      TenantContext.clear();
    }
  }
}
