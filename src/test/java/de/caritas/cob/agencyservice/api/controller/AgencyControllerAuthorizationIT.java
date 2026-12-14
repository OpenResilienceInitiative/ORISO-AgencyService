package de.caritas.cob.agencyservice.api.controller;

import static de.caritas.cob.agencyservice.testHelper.PathConstants.PATH_GET_AVAILABLE_AGENCY_TOPIC_IDS;
import static de.caritas.cob.agencyservice.testHelper.PathConstants.PATH_GET_LIST_OF_AGENCIES_TOPICS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.caritas.cob.agencyservice.api.model.AgencyTopicsDTO;
import de.caritas.cob.agencyservice.api.service.AgencyService;
import de.caritas.cob.agencyservice.api.service.TopicEnrichmentService;
import jakarta.servlet.http.Cookie;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

@RunWith(SpringRunner.class)
@TestPropertySource(properties = {
    "spring.profiles.active=testing",
    "csrf.header.property=csrfHeader",
    "csrf.cookie.property=csrfCookie"
})
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase(replace = Replace.ANY)
public class AgencyControllerAuthorizationIT {

  private static final String CSRF_HEADER = "csrfHeader";
  private static final String CSRF_VALUE = "test";
  private static final Cookie CSRF_COOKIE = new Cookie("csrfCookie", CSRF_VALUE);

  @Autowired
  private MockMvc mvc;

  @MockitoBean
  private AgencyService agencyService;

  @MockitoBean
  private TopicEnrichmentService topicEnrichmentService;

  @Autowired
  private de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteriaRepository
      agencyMatchingCriteriaRepository;

  @Test
  public void getAgenciesTopics_Should_ReturnUnauthorizedAndCallNoMethods_When_noKeycloakAuthorizationIsPresent()
      throws Exception {

    mvc.perform(get(PATH_GET_LIST_OF_AGENCIES_TOPICS)
        .cookie(CSRF_COOKIE)
        .header(CSRF_HEADER, CSRF_VALUE))
        .andExpect(status().isUnauthorized());

    verifyNoInteractions(this.agencyService);
    verifyNoInteractions(this.topicEnrichmentService);
  }

  @Test
  public void getAvailableAgencyTopicIds_Should_BePublic_And_ReturnTheIdsWithoutEnrichment()
      throws Exception {
    when(agencyService.getAvailableTopicIdsForRegistration()).thenReturn(List.of(3, 7));

    // anonymous, and without the CSRF cookie/header pair: registration calls it before login
    mvc.perform(get(PATH_GET_AVAILABLE_AGENCY_TOPIC_IDS))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", org.hamcrest.Matchers.contains(3, 7)));

    verify(this.agencyService, times(1)).getAvailableTopicIdsForRegistration();
    // not taken for /agencies/{agencyIds}
    verify(this.agencyService, org.mockito.Mockito.never())
        .getAgencies(org.mockito.ArgumentMatchers.anyList());
    verifyNoInteractions(this.topicEnrichmentService);
  }

  @Test
  public void getAgenciesTopics_Should_ReturnNoContentAndCallAgencyService_When_authenticated()
      throws Exception {

    when(agencyService.getAgenciesTopics()).thenReturn(Collections.emptyList());
    when(topicEnrichmentService.enrichTopicIdsWithTopicData(any()))
        .thenReturn(Collections.emptyList());

    mvc.perform(get(PATH_GET_LIST_OF_AGENCIES_TOPICS)
        .with(SecurityMockMvcRequestPostProcessors.jwt())
        .cookie(CSRF_COOKIE)
        .header(CSRF_HEADER, CSRF_VALUE))
        .andExpect(status().isNoContent());

    verify(this.agencyService, times(1)).getAgenciesTopics();
    verify(this.topicEnrichmentService, times(1)).enrichTopicIdsWithTopicData(any());
  }

  @Test
  public void getAgenciesTopics_Should_ReturnOkWithEnrichedTopics_When_authenticatedAndTopicsExist()
      throws Exception {

    when(agencyService.getAgenciesTopics()).thenReturn(List.of(1, 2));
    when(topicEnrichmentService.enrichTopicIdsWithTopicData(any()))
        .thenReturn(List.of(
            new AgencyTopicsDTO().id(1L).name("addiction"),
            new AgencyTopicsDTO().id(2L).name("debt")));

    mvc.perform(get(PATH_GET_LIST_OF_AGENCIES_TOPICS)
        .with(SecurityMockMvcRequestPostProcessors.jwt())
        .cookie(CSRF_COOKIE)
        .header(CSRF_HEADER, CSRF_VALUE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)))
        .andExpect(jsonPath("$[0].id").value(1))
        .andExpect(jsonPath("$[0].name").value("addiction"));

    verify(this.agencyService, times(1)).getAgenciesTopics();
    verify(this.topicEnrichmentService, times(1)).enrichTopicIdsWithTopicData(any());
  }

  @Test
  public void getAgencies_Should_RemainPubliclyAccessible_When_noKeycloakAuthorizationIsPresent()
      throws Exception {

    when(agencyService.getAgencies(any(), anyInt(), any(), any(), any(), any()))
        .thenReturn(Collections.emptyList());

    mvc.perform(get("/agencies?consultingType=1&postcode=10115")
        .cookie(CSRF_COOKIE)
        .header(CSRF_HEADER, CSRF_VALUE))
        .andExpect(status().isOk());

    verify(this.agencyService, times(1))
        .getAgencies(any(), anyInt(), any(), any(), any(), any());
  }

  @Test
  public void matchAgencies_Should_BePublicAndApplyStoredCriteria_When_noKeycloakAuthorizationIsPresent()
      throws Exception {
    when(agencyService.getAgenciesForMatching(java.util.Optional.empty(), 3)).thenReturn(List.of(
        new de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO().id(901L),
        new de.caritas.cob.agencyservice.api.model.FullAgencyResponseDTO().id(902L)));
    agencyMatchingCriteriaRepository.save(
        new de.caritas.cob.agencyservice.api.repository.agencymatchingcriteria.AgencyMatchingCriteria(
            902L, "{\"match\":\"all\",\"rules\":[{\"kind\":\"topics\",\"topicIds\":[5]}]}",
            java.time.LocalDateTime.now()));

    try {
      mvc.perform(post("/agencies/match")
          .cookie(CSRF_COOKIE)
          .header(CSRF_HEADER, CSRF_VALUE)
          .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
          .content("{\"topicId\":3,\"answers\":{\"q-1\":[\"o-1\"]},\"topicIds\":[7]}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.fallback").value(false))
          .andExpect(jsonPath("$.agencies", org.hamcrest.Matchers.hasSize(1)))
          .andExpect(jsonPath("$.agencies[0].id").value(901));
    } finally {
      agencyMatchingCriteriaRepository.deleteById(902L);
    }
  }

  @Test
  public void matchAgencies_Should_ReturnForbidden_When_csrfTokenIsMissing() throws Exception {
    mvc.perform(post("/agencies/match")
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .content("{\"topicId\":3}"))
        .andExpect(status().isForbidden());

    verifyNoInteractions(this.agencyService);
  }

  @Test
  public void matchAgenciesInternal_Should_ReturnUnauthorized_When_noKeycloakAuthorizationIsPresent()
      throws Exception {
    mvc.perform(post("/internal/agencies/match")
        .cookie(CSRF_COOKIE)
        .header(CSRF_HEADER, CSRF_VALUE)
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .content("{\"topicId\":3}"))
        .andExpect(status().isUnauthorized());

    verifyNoInteractions(this.agencyService);
  }
}
