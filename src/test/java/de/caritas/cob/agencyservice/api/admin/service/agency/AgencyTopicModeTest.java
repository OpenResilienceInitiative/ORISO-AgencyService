package de.caritas.cob.agencyservice.api.admin.service.agency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.service.TenantHeaderSupplier;
import de.caritas.cob.agencyservice.api.service.TopicService;
import de.caritas.cob.agencyservice.api.service.securityheader.SecurityHeaderSupplier;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.config.CacheManagerConfig;
import de.caritas.cob.agencyservice.config.apiclient.TopicServiceApiControllerFactory;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.client.RestTemplate;

class AgencyTopicModeTest {
  @EnableCaching
  static class CacheConfig {}

  private final ApplicationContextRunner context = new ApplicationContextRunner()
      .withUserConfiguration(CacheConfig.class, AgencyTopicEnrichmentService.class,
          TopicService.class, TopicServiceApiControllerFactory.class, TenantHeaderSupplier.class)
      .withPropertyValues("multitenancy.enabled=true", "feature.topics.enabled=true",
          "consulting.type.service.api.url=http://legacy")
      .withBean(RestTemplate.class, RestTemplate::new)
      .withBean(SecurityHeaderSupplier.class, () -> mock(SecurityHeaderSupplier.class))
      .withBean(AuthenticatedUser.class, () -> {
        var caller = mock(AuthenticatedUser.class);
        when(caller.getAccessToken()).thenReturn("test-token");
        when(caller.isPlatformAdmin()).thenReturn(true);
        return caller;
      })
      .withBean(ConcurrentMapCacheManager.class,
          () -> new ConcurrentMapCacheManager(CacheManagerConfig.TOPICS_CACHE));

  @AfterEach
  void clearScope() {
    TenantContext.clear();
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void singleDomainConsultingServiceHasOneSharedCatalogueEvenIfAgenciesHaveTenantIds() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=true",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          expectTopic(server, "0", "shared");
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          for (long tenant = 1; tenant <= 2; tenant++) {
            assertThat(service.topicsOfTenantForSearch(tenant).getFirst().getName())
                .isEqualTo("shared");
          }
          server.verify();
        });
  }

  @Test
  void scopedTopicLanguageChangesDoNotShareEntriesOrForwardSessionCookies() {
    TenantContext.setCurrentTenant(0L);
    var request = new MockHttpServletRequest();
    request.setCookies(new Cookie("lang", "fr"), new Cookie("session", "private"));
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "en-GB,de;q=0.1");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          for (String language : new String[]{"fr,en,de", "en,de"}) {
            server.expect(requestTo("http://consulting/topic"))
                .andExpect(header("tenantId", "7"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, language))
                .andExpect(headerDoesNotExist(HttpHeaders.COOKIE))
                .andRespond(withSuccess("""
                    [{"id":1,"name":"%s","description":"Example","status":"ACTIVE"}]
                    """.formatted(language), MediaType.APPLICATION_JSON));
          }
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          assertThat(service.topicsOfTenantForSearch(7L).getFirst().getName()).isEqualTo("fr,en,de");
          request.setCookies();
          assertThat(service.topicsOfTenantForSearch(7L).getFirst().getName()).isEqualTo("en,de");
          server.verify();
        });
  }

  @Test
  void aBodyless200IsAnErrorAndTheNextRequestRetries() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          server.expect(requestTo("http://legacy/topic")).andRespond(withSuccess());
          expectTopic(server, "1", "south");
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          assertThatThrownBy(() -> service.topicsOfTenantForSearch(1L))
              .isInstanceOf(IllegalStateException.class);
          assertThat(service.topicsOfTenantForSearch(1L).getFirst().getName()).isEqualTo("south");
          server.verify();
        });
  }

  @ParameterizedTest
  @ValueSource(ints = {200, 204})
  void emptyCataloguesAreCachedForCurrentAndExplicitTenantReads(int status) {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          for (String id : List.of("0", "1")) {
            server.expect(requestTo("http://legacy/topic")).andExpect(header("tenantId", id))
                .andRespond(status == 204 ? withNoContent()
                    : withSuccess("[]", MediaType.APPLICATION_JSON));
          }
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          for (int pass = 0; pass < 2; pass++) {
            assertThat(service.topicsOfTenantForSearch(0L)).isEmpty();
            assertThat(service.topicsOfTenantForSearch(1L)).isEmpty();
          }
          server.verify();
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "[null]",
      "[{\"name\":\"A\",\"description\":\"Example\"}]",
      "[{\"id\":null,\"name\":\"A\",\"description\":\"Example\"}]",
      "[{\"id\":7,\"description\":\"Example\"}]",
      "[{\"id\":7,\"name\":\"A\"}]",
      """
      [{"id":7,"name":"A","description":"Example"},
       {"id":7,"name":"B","description":"Example"}]
      """})
  void malformedLegacyCataloguesFailAndRetryBeforeEitherCacheCanAnswer(String invalid) {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          for (String id : List.of("0", "7")) {
            server.expect(requestTo("http://legacy/topic")).andExpect(header("tenantId", id))
                .andRespond(withSuccess(invalid, MediaType.APPLICATION_JSON));
            server.expect(requestTo("http://legacy/topic")).andExpect(header("tenantId", id))
                .andRespond(withSuccess("""
                    [{"id":7,"name":"A","description":"Example"}]
                    """, MediaType.APPLICATION_JSON));
          }
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          for (Long id : List.of(0L, 7L)) {
            assertThatThrownBy(() -> service.topicsOfTenantForSearch(id))
                .isInstanceOf(IllegalStateException.class);
            assertThat(service.topicsOfTenantForSearch(id).getFirst().getName()).isEqualTo("A");
            assertThat(service.topicsOfTenantForSearch(id).getFirst().getStatus()).isNull();
          }
          server.verify();
        });
  }

  @Test
  void pagedDisplayBatchesOnlyLinkedTenantsAndSharesWarmEntriesWithinPlatformScope() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          server.expect(outgoing -> {
            assertThat(outgoing.getURI().getPath()).isEqualTo("/topic/batch/tenants");
            assertThat(outgoing.getURI().getQuery()).isEqualTo("tenantIds=1,2");
          }).andExpect(header("tenantId", "0"))
              .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
              .andRespond(withSuccess("""
                  [{"tenantId":2,"topics":[{"id":7,"name":"Two","description":"B","status":"ACTIVE"}]},
                   {"tenantId":1,"topics":[{"id":7,"name":"One","description":"A","status":"ACTIVE"}]}]
                  """, MediaType.APPLICATION_JSON));
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          for (int pass = 0; pass < 2; pass++) {
            var one = agency(1L);
            var two = agency(2L);
            service.enrichAgenciesWithTopics(List.of(two, one, agency(1L),
                Agency.builder().name("No links").consultingTypeId(0)
                    .tenantId(3L).agencyTopics(List.of()).build()));
            assertThat(one.getAgencyTopics().getFirst().getTopicData().getName()).isEqualTo("One");
            assertThat(two.getAgencyTopics().getFirst().getTopicData().getName()).isEqualTo("Two");
          }
          server.verify();
        });
  }

  private static Agency agency(long tenant) {
    return Agency.builder().name("Linked").consultingTypeId(0).tenantId(tenant)
        .agencyTopics(List.of(AgencyTopic.builder().topicId(7L).build())).build();
  }

  @Test
  void concurrentPlatformRequestsKeepTheirOwnLanguagesAndWarmCatalogues() {
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class))
              .ignoreExpectOrder(true).build();
          for (String language : List.of("fr", "en")) {
            server.expect(requestTo("http://consulting/topic/batch/tenants?tenantIds=1,2"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, language + ",de"))
                .andRespond(withSuccess("""
                    [{"tenantId":1,"topics":[{"id":7,"name":"%s","description":"A","status":"ACTIVE"}]},
                     {"tenantId":2,"topics":[]}]
                    """.formatted(language), MediaType.APPLICATION_JSON));
          }
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          var start = new CyclicBarrier(2);
          try (var pool = Executors.newFixedThreadPool(2)) {
            var french = pool.submit(() -> verifyLanguage(service, start, "fr"));
            var english = pool.submit(() -> verifyLanguage(service, start, "en"));
            french.get(30, TimeUnit.SECONDS);
            english.get(30, TimeUnit.SECONDS);
          }
          server.verify();
        });
  }

  private Void verifyLanguage(AgencyTopicEnrichmentService service, CyclicBarrier start,
      String language) throws Exception {
    TenantContext.setCurrentTenant(0L);
    var request = new MockHttpServletRequest();
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, language);
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    try {
      start.await(20, TimeUnit.SECONDS);
      for (int pass = 0; pass < 2; pass++) {
        var catalogues = service.catalogues(Set.of(1L, 2L), true);
        assertThat(catalogues.get(1L).getFirst().getName()).isEqualTo(language);
        assertThat(catalogues.get(2L)).isEmpty();
      }
      return null;
    } finally {
      clearScope();
    }
  }

  @Test
  void absentTopicArrayIsNotAnEmptyCatalogueOrACacheableSuccess() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          String bulk = "http://consulting/topic/batch/tenants?tenantIds=1,2";
          server.expect(requestTo(bulk)).andRespond(withSuccess("""
              [{"tenantId":1,"topics":[]},{"tenantId":2}]
              """, MediaType.APPLICATION_JSON));
          server.expect(requestTo(bulk)).andRespond(withSuccess("""
              [{"tenantId":1,"topics":[]},{"tenantId":2,"topics":[]}]
              """, MediaType.APPLICATION_JSON));
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          assertThatThrownBy(() -> service.catalogues(Set.of(1L, 2L), true))
              .isInstanceOf(IllegalStateException.class);
          assertThat(service.catalogues(Set.of(1L, 2L), true)).containsOnlyKeys(1L, 2L);
          server.verify();
        });
  }

  @Test
  void displayDoesNotRetryDeniedBatchAsIndividualTenantCalls() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false",
        "consulting.type.service.scoped.api.url=http://consulting")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          server.expect(requestTo("http://consulting/topic/batch/tenants?tenantIds=1,2"))
              .andRespond(withStatus(HttpStatus.FORBIDDEN));
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          service.enrichAgenciesWithTopics(List.of(agency(1L), agency(2L)));
          server.verify();
        });
  }

  @Test
  void unconfiguredScopedUrlKeepsLegacyAddressAndPerTenantCacheKeys() {
    TenantContext.setCurrentTenant(0L);
    context.withPropertyValues("feature.multitenancy.with.single.domain.enabled=false")
        .run(beans -> {
          var server = MockRestServiceServer.bindTo(beans.getBean(RestTemplate.class)).build();
          expectTopic(server, "1", "south");
          expectTopic(server, "2", "north");
          var service = beans.getBean(AgencyTopicEnrichmentService.class);
          assertThat(service.topicsOfTenantForSearch(1L).getFirst().getName()).isEqualTo("south");
          assertThat(service.topicsOfTenantForSearch(2L).getFirst().getName()).isEqualTo("north");
          assertThat(service.topicsOfTenantForSearch(1L).getFirst().getName()).isEqualTo("south");
          server.verify();
        });
  }

  private static void expectTopic(MockRestServiceServer server, String tenant, String name) {
    server.expect(requestTo("http://legacy/topic"))
        .andExpect(header("tenantId", tenant))
        .andRespond(withSuccess("""
            [{"id":1,"name":"%s","description":"Example","status":"ACTIVE"}]
            """.formatted(name), MediaType.APPLICATION_JSON));
  }
}
