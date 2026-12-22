package de.caritas.cob.agencyservice.api.admin.controller;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.caritas.cob.agencyservice.AgencyServiceApplication;
import de.caritas.cob.agencyservice.config.apiclient.ConsultingTypeServiceApiControllerFactory;
import de.caritas.cob.agencyservice.config.apiclient.TenantServiceApiControllerFactory;
import de.caritas.cob.agencyservice.config.apiclient.TopicServiceApiControllerFactory;
import de.caritas.cob.agencyservice.config.apiclient.UserAdminServiceApiControllerFactory;
import de.caritas.cob.agencyservice.useradminservice.generated.ApiClient;
import de.caritas.cob.agencyservice.useradminservice.generated.web.AdminUserControllerApi;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may switch a Beratungsstelle between team and default. In the fixtures every agency belongs
 * to tenant 1 except 1734, and the restricted admin administers 883 only.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = AgencyServiceApplication.class)
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
@TestPropertySource(properties = {
    "spring.profiles.active=testing", "multitenancy.enabled=true", "feature.appointment.enabled=false"
})
@Sql({"/database/AgencyDatabase.sql", "/setTenants.sql"})
@Transactional
public class AgencyTypeChangeScopeIT {

  private static final long OWN_CENTRE = 883L;
  private static final long OTHER_CENTRE_SAME_TENANT = 884L;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
  @MockitoBean private JwtDecoder jwtDecoder;
  @MockitoBean private UserAdminServiceApiControllerFactory userClientFactory;
  @MockitoBean private ConsultingTypeServiceApiControllerFactory consultingClientFactory;
  @MockitoBean private TopicServiceApiControllerFactory topicClientFactory;
  @MockitoBean private TenantServiceApiControllerFactory tenantClientFactory;
  private Long selectedTenant;

  @Before
  public void setUp() {
    var userClient = mock(AdminUserControllerApi.class);
    when(userClientFactory.createControllerApi()).thenReturn(userClient);
    when(userClient.getApiClient()).thenReturn(new ApiClient());
    when(userClient.getAdminAgencies("centre-admin")).thenReturn(List.of(OWN_CENTRE));
    var tenantClient = mock(
        de.caritas.cob.agencyservice.tenantservice.generated.web.TenantControllerApi.class);
    when(tenantClientFactory.createControllerApi()).thenReturn(tenantClient);
    when(tenantClient.getRestrictedTenantDataByTenantId(org.mockito.ArgumentMatchers.anyLong()))
        .thenReturn(new de.caritas.cob.agencyservice.tenantservice.generated.web.model
            .RestrictedTenantDTO().active(true));
  }

  @Test
  public void agencyAdminOfTheTenantChangesTheType() throws Exception {
    boolean before = isTeamAgency(OWN_CENTRE);
    authenticate("agency-admin", 1L);

    mvc.perform(changeType(OWN_CENTRE, !before)).andExpect(status().isOk());

    assertEquals(!before, isTeamAgency(OWN_CENTRE));
  }

  @Test
  public void agencyAdminOfAnotherTenantCannotChangeTheType() throws Exception {
    boolean before = isTeamAgency(OWN_CENTRE);
    authenticate("agency-admin", 2L);

    mvc.perform(changeType(OWN_CENTRE, !before)).andExpect(status().is4xxClientError());

    assertEquals(before, isTeamAgency(OWN_CENTRE));
  }

  @Test
  public void restrictedAdminCannotChangeTheTypeOfACentreTheyDoNotAdminister() throws Exception {
    boolean before = isTeamAgency(OTHER_CENTRE_SAME_TENANT);
    authenticate("restricted-agency-admin", 1L);

    mvc.perform(changeType(OTHER_CENTRE_SAME_TENANT, !before)).andExpect(status().isForbidden());

    assertEquals(before, isTeamAgency(OTHER_CENTRE_SAME_TENANT));
  }

  @Test
  public void restrictedAdminChangesTheTypeOfTheirOwnCentre() throws Exception {
    boolean before = isTeamAgency(OWN_CENTRE);
    authenticate("restricted-agency-admin", 1L);

    mvc.perform(changeType(OWN_CENTRE, !before)).andExpect(status().isOk());

    assertEquals(!before, isTeamAgency(OWN_CENTRE));
  }

  private boolean isTeamAgency(long agencyId) {
    // The request runs in this test's transaction; write its changes out before reading by SQL.
    entityManager.flush();
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT IS_TEAM_AGENCY FROM AGENCY WHERE ID = ?", Boolean.class, agencyId));
  }

  private void authenticate(String role, Long tenantId) {
    selectedTenant = tenantId;
    var jwt = Jwt.withTokenValue("test-token").header("alg", "none")
        .claim("sub", "centre-admin").claim("username", "centre-admin")
        .claim("tenantId", tenantId).claim("realm_access", Map.of("roles", List.of(role)))
        .build();
    when(jwtDecoder.decode(anyString())).thenReturn(jwt);
  }

  private MockHttpServletRequestBuilder changeType(long agencyId, boolean team) {
    return post("/agencyadmin/agencies/" + agencyId + "/changetype")
        .header("Authorization", "Bearer test-token")
        .header("tenantId", selectedTenant.toString())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"agencyType\":\"" + (team ? "TEAM_AGENCY" : "DEFAULT_AGENCY") + "\"}");
  }
}
