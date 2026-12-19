package de.caritas.cob.agencyservice.api.admin.service.agency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import de.caritas.cob.agencyservice.api.admin.service.AgencyAvailabilityService;
import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.model.Sort;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencypostcoderange.AgencyPostcodeRange;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.service.ApplicationSettingsService;
import de.caritas.cob.agencyservice.api.service.TenantHeaderSupplier;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.service.TopicService;
import de.caritas.cob.agencyservice.api.service.securityheader.SecurityHeaderSupplier;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.config.CacheManagerConfig;
import de.caritas.cob.agencyservice.config.apiclient.TenantServiceApiControllerFactory;
import de.caritas.cob.agencyservice.config.apiclient.TopicServiceApiControllerFactory;
import de.caritas.cob.agencyservice.config.resttemplate.CustomResponseErrorHandler;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Search through Hibernate, Spring's real cache proxies and generated HTTP clients. */
@SpringJUnitWebConfig(AgencyAdminSearchHttpTest.Config.class)
@TestPropertySource(locations = "classpath:application-testing.properties", properties = {
    "multitenancy.enabled=true",
    "tenant.service.api.url=http://tenants",
    "consulting.type.service.api.url=http://consulting.namespace",
    "consulting.type.service.scoped.api.url=http://consulting"})
@Sql(scripts = "/database/AgencyDatabase.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    statements = "update agency set tenant_id = null where id < 9000")
@Sql("/database/AgencyPickerSearch.sql")
@Sql(executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD,
    statements = {"delete from agency_topic where agency_id >= 9000", "delete from agency where id >= 9000"})
class AgencyAdminSearchHttpTest {
  // Register explicitly. The application's own component scan also picks up @TestConfiguration.
  @Import({AgencyAdminSearchTenantSupportService.class, AgencyTopicEnrichmentService.class,
      AgencyAvailabilityService.class, TenantService.class, TenantServiceApiControllerFactory.class,
      TopicService.class, TopicServiceApiControllerFactory.class, TenantHeaderSupplier.class,
      CacheManagerConfig.class})
  static class Config {
    @Bean DataSource dataSource() {
      return new EmbeddedDatabaseBuilder().generateUniqueName(true)
          .setType(EmbeddedDatabaseType.H2).build();
    }

    @Bean JdbcTemplate jdbcTemplate(DataSource dataSource) {
      return new JdbcTemplate(dataSource);
    }

    @Bean SearchSql searchSql() {
      return new SearchSql();
    }

    @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource,
        SearchSql statements) {
      var factory = new LocalContainerEntityManagerFactoryBean();
      factory.setDataSource(dataSource);
      factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
      factory.setJpaPropertyMap(Map.of("hibernate.session_factory.statement_inspector", statements));
      factory.setManagedTypes(PersistenceManagedTypes.of(Agency.class.getName(),
          AgencyTopic.class.getName(), AgencyPostcodeRange.class.getName(), LegalText.class.getName()));
      return factory;
    }

    @Bean RestTemplate restTemplate() {
      var client = new RestTemplate();
      client.setErrorHandler(new CustomResponseErrorHandler());
      return client;
    }
  }

  static class SearchSql implements StatementInspector {
    final List<String> queries = new ArrayList<>();

    @Override
    public String inspect(String sql) {
      queries.add(sql);
      return sql;
    }
  }

  private static final String TENANTS = """
      [{"id":2,"name":"Träger Nord","active":false},{"id":1,"name":"Träger Süd","active":true}]
      """;
  private static final String TOPICS = """
      [{"tenantId":2,"topics":[{"id":601,"name":"Hafenhilfe","description":"Nord","status":"ACTIVE"}]},
       {"tenantId":1,"topics":[{"id":501,"name":"Hafenhilfe","description":"Süd","status":"INACTIVE"}]}]
      """;

  @Autowired AgencyAdminSearchService search;
  @Autowired AgencyTopicEnrichmentService enrichment;
  @Autowired SearchSql statements;
  @Autowired TopicService topics;
  @Autowired JdbcTemplate jdbc;
  @Autowired CacheManager cacheManager;
  @Autowired RestTemplate http;
  @Autowired MockHttpServletRequest request;
  @MockitoBean AuthenticatedUser user;
  @MockitoBean ApplicationSettingsService settings;
  @MockitoBean SecurityHeaderSupplier security;
  @MockitoBean UserAdminService userAdmin;
  private MockRestServiceServer server;

  @BeforeEach
  void setUp() {
    statements.queries.clear();
    server = MockRestServiceServer.bindTo(http).build();
    cacheManager.getCache(CacheManagerConfig.TOPICS_CACHE).clear();
    when(user.getAccessToken()).thenReturn("test-token");
    when(user.getTenantId()).thenReturn(0L);
    when(user.isPlatformAdmin()).thenReturn(true);
    TenantContext.setCurrentTenant(0L);
  }

  @AfterEach
  void clearScope() {
    TenantContext.clear();
    server.verify();
  }

  @Test
  void coldSearchNeedsOneBatchPerOwnerAndWarmSearchOnlyRefreshesTenantState() {
    assertThat(AopUtils.isAopProxy(topics)).isTrue();
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));
    tenants("[1,2]", TENANTS.replace("false", "true"));

    var sort = new Sort().field(Sort.FieldEnum.ID).order(Sort.OrderEnum.ASC);
    var cold = search.searchAgencies("trager hafenhilfe", 2, 1, sort, true);
    assertThat(cold.getTotal()).isEqualTo(3);
    var agency = cold.getEmbedded().getFirst().getEmbedded();
    assertThat(agency.getId()).isEqualTo(9003L);
    assertThat(agency.getTenantName()).isEqualTo("Träger Nord");
    assertThat(agency.getTenantActive()).isFalse();
    assertThat(agency.getTopics()).extracting("description").containsExactly("Nord");
    var warm = search.searchAgencies("nord hafenhilfe", 1, 1, sort, true);
    assertThat(warm.getTotal()).isOne();
    assertThat(warm.getEmbedded().getFirst().getEmbedded().getTenantActive()).isTrue();
  }

  @Test
  void linkedTenantSetCanChangeAndOnlyTheMissingCatalogueIsFetched() {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));
    tenants("[1,2,3]", TENANTS);
    bulk("3").andRespond(withSuccess("""
        [{"tenantId":3,"topics":[{"id":501,"name":"Fresh","description":"Other","status":"ACTIVE"}]}]
        """, APPLICATION_JSON));
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isEqualTo(4);
    jdbc.update("update agency set tenant_id = 3 where id = 9001");
    var result = search.searchAgencies("fresh", 1, 5, null);
    assertThat(result.getTotal()).isOne();
    assertThat(result.getEmbedded().getFirst().getEmbedded().getId()).isEqualTo(9001L);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      """
      [{"id":1,"name":"South","active":false},{"id":1,"name":"South","active":true}]
      """,
      "[{\"id\":1}]",
      "[{\"name\":\"Missing tenant ID\",\"active\":true}]"})
  void ambiguousTenantAuthorityCannotMakeAnAgencyAppearActive(String body) {
    jdbc.update("delete from agency_topic where agency_id between 9001 and 9005");
    tenants("[1,2]", body);
    assertThatThrownBy(() -> search.searchAgencies("9001", 1, 1, null))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void scopedMetadataUsesOneProjectionWithoutBindingAnIdForEveryCandidate() {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));
    var result = search.searchAgencies("hafenhilfe", 1, 1, null);
    assertThat(result.getTotal()).isEqualTo(4);
    // Scoped projection, matching page, matching count, page topic links.
    assertThat(statements.queries).hasSize(4);
    assertThat(statements.queries.getFirst()).containsIgnoringCase("select distinct")
        .containsIgnoringCase("left join agency_topic");
    assertThat(statements.queries.get(1)).containsIgnoringCase("exists");
    assertThat(statements.queries.get(2)).containsIgnoringCase("exists");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void pagedReadsHaveAnIdOrderEvenWhenTheSortIsOmittedOrHasTies(boolean explicit) {
    Sort sort = explicit ? new Sort().field(Sort.FieldEnum.CITY).order(Sort.OrderEnum.DESC) : null;
    var result = search.searchAgencies("", 2, 1, sort, new AgencySearchFilter(false, 999L));
    assertThat(result.getTotal()).isZero();
    String page = statements.queries.getFirst().toLowerCase(Locale.ROOT);
    assertThat(page).contains(" order by ");
    String order = page.substring(page.indexOf(" order by "));
    assertThat(order).contains(".id");
    if (explicit) {
      assertThat(order).containsSubsequence(".city", " desc", ".id");
    }
  }

  @Test
  void eachOwnerReadsAtMostOneHundredDistinctTenantsPerRequest() {
    for (long id = 3; id <= 101; id++) {
      jdbc.update("insert into agency (id, tenant_id, name) values (?, ?, 'Centre')", 10000 + id, id);
      jdbc.update("insert into agency_topic (id, agency_id, topic_id) values (?, ?, 700)",
          10000 + id, 10000 + id);
    }
    String ids = LongStream.rangeClosed(1, 100).mapToObj(Long::toString)
        .collect(Collectors.joining(","));
    tenants("[" + ids + "]", "[]");
    tenants("[101]", "[{\"id\":101,\"name\":\"Träger 101\"}]");
    bulk(ids).andRespond(withSuccess(LongStream.rangeClosed(1, 100)
        .mapToObj(id -> "{\"tenantId\":" + id + ",\"topics\":[]}")
        .collect(Collectors.joining(",", "[", "]")), APPLICATION_JSON));
    bulk("101").andRespond(withSuccess("""
        [{"tenantId":101,"topics":[{"id":700,"name":"Nachsorge","description":"Süd","status":"ACTIVE"}]}]
        """, APPLICATION_JSON));
    var result = search.searchAgencies("nachsorge", 1, 1, null);
    assertThat(result.getTotal()).isOne();
    assertThat(result.getEmbedded().getFirst().getEmbedded().getId()).isEqualTo(10101L);
    assertThat(statements.queries).hasSize(4).allSatisfy(sql ->
        assertThat(sql.chars().filter(c -> c == '?').count()).isLessThan(100));
  }

  @Test
  void undeletedLinkedTenantsAloneNeedTopicsAndAnEmptyCatalogueIsValid() {
    jdbc.update("update agency set tenant_id = 3 where id = 9004");
    jdbc.update("update agency set tenant_id = 4 where id = 9002");
    jdbc.update("delete from agency_topic where agency_id = 9002");
    tenants("[1,2,4]", TENANTS);
    bulk("1,2").andRespond(withSuccess("""
        [{"tenantId":1,"topics":[]},{"tenantId":2,"topics":[]}]
        """, APPLICATION_JSON));
    var result = search.searchAgencies("9002", 1, 5, null, true);
    assertThat(result.getTotal()).isOne();
    var agency = result.getEmbedded().getFirst().getEmbedded();
    assertThat(agency.getId()).isEqualTo(9002L);
    assertThat(agency.getTenantName()).isNull();
    assertThat(agency.getTenantActive()).isNull();
    assertThat(agency.getRestrictions()).contains("tenant_status_unknown");
  }

  @Test
  void cookieThenHeaderDetermineTopicLanguageAndSeparateCacheEntries() {
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "en-GB,en;q=0.8");
    request.setCookies(new Cookie("lang", "fr"), new Cookie("session", "private"));
    tenants("[1,2]", TENANTS);
    bulk("1,2").andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "fr,en,de"))
        .andRespond(withSuccess(TOPICS.replace("Hafenhilfe", "Aide"), APPLICATION_JSON));
    tenants("[1,2]", TENANTS);
    bulk("1,2").andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "en,de"))
        .andRespond(withSuccess(TOPICS.replace("Hafenhilfe", "Help"), APPLICATION_JSON));

    assertThat(search.searchAgencies("aide", 1, 5, null, true).getTotal()).isEqualTo(3);
    request.setCookies(new Cookie("session", "private"));
    assertThat(search.searchAgencies("help", 1, 5, null, true).getTotal()).isEqualTo(3);
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 405})
  void olderOwnerFallsBackToScopedPerTenantReads(int status) {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withStatus(HttpStatus.valueOf(status)));
    server.expect(requestTo("http://consulting/topic")).andExpect(header("tenantId", "1"))
        .andRespond(withNoContent());
    single(2, "[{\"id\":601,\"name\":\"Hafenhilfe\",\"description\":\"Nord\"}]");

    var result = search.searchAgencies("hafenhilfe", 1, 5, null);
    assertThat(result.getEmbedded()).extracting(row -> row.getEmbedded().getId())
        .containsExactly(9003L);
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403, 500})
  void accessOrTransportFailureNeverFallsBackOrPoisonsWarmCache(int status) {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withStatus(HttpStatus.valueOf(status)));
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));

    assertThatThrownBy(() -> search.searchAgencies("hafenhilfe", 1, 5, null))
        .isInstanceOf(ResponseStatusException.class);
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isEqualTo(4);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "[{\"tenantId\":1,\"topics\":[]}]",
      "[{\"tenantId\":1},{\"tenantId\":2,\"topics\":[]}]",
      "[{\"tenantId\":1,\"topics\":[{\"id\":12}]},{\"tenantId\":2,\"topics\":[]}]",
      """
      [{"tenantId":1,"topics":[
        {"id":501,"name":"First","description":"A","status":"ACTIVE"},
        {"id":501,"name":"Second","description":"B","status":"ACTIVE"}]},
       {"tenantId":2,"topics":[]}]
      """,
      "[{\"tenantId\":1,\"topics\":[]},{\"tenantId\":3,\"topics\":[]}]",
      "[{\"tenantId\":1,\"topics\":[]},{\"tenantId\":1,\"topics\":[]}]"})
  void incompleteForeignOrDuplicateOwnerCataloguesFailTheWholeSearch(String body) {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(body, APPLICATION_JSON));
    assertThatThrownBy(() -> search.searchAgencies("zebrafink", 1, 5, null))
        .isInstanceOf(IllegalStateException.class);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void technicalCallerCannotReuseTheWarmPlatformProjectionEvenWithAdminRoles(boolean admin) {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));
    tenants("[1,2]", TENANTS);
    single(1, "[]");
    single(2, "[]");
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isEqualTo(4);
    when(user.isPlatformAdmin()).thenReturn(admin);
    when(user.isTechnicalUser()).thenReturn(true);
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isZero();
  }

  @Test
  void aResolvedNonzeroTenantCannotReuseTheWarmPlatformProjection() {
    tenants("[1,2]", TENANTS);
    bulk("1,2").andRespond(withSuccess(TOPICS, APPLICATION_JSON));
    tenants("[1]", TENANTS);
    single(1, "[]");
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isEqualTo(4);
    TenantContext.setCurrentTenant(1L);
    assertThat(search.searchAgencies("hafenhilfe", 1, 5, null).getTotal()).isZero();
  }

  @Test
  void tenantScopedLookupNeverUsesThePlatformBatchAndCachesByLanguage() {
    TenantContext.setCurrentTenant(1L);
    when(user.getTenantId()).thenReturn(1L);
    when(user.isPlatformAdmin()).thenReturn(false);
    tenants("[1]", TENANTS);
    single(1, "[{\"id\":501,\"name\":\"Hilfe\",\"description\":\"Süd\"}]");
    tenants("[1]", TENANTS);
    tenants("[1]", TENANTS);
    single(1, "[{\"id\":501,\"name\":\"Help\",\"description\":\"South\"}]");
    assertThat(search.searchAgencies("hilfe", 1, 5, null).getTotal()).isEqualTo(3);
    assertThat(search.searchAgencies("hilfe", 1, 5, null).getTotal()).isEqualTo(3);
    request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, "en");
    assertThat(search.searchAgencies("help", 1, 5, null).getTotal()).isEqualTo(3);
  }

  @Test
  void tenantWithoutANameOrTopicWithoutADescriptionStillSearches() {
    tenants("[1,2]", """
        [{"id":2,"name":null,"active":true},{"id":1,"name":"Träger Süd","active":true}]
        """);
    bulk("1,2").andRespond(withSuccess(TOPICS.replace("\"description\":\"Nord\"",
        "\"description\":null"), APPLICATION_JSON));

    var sort = new Sort().field(Sort.FieldEnum.ID).order(Sort.OrderEnum.DESC);
    var result = search.searchAgencies("hafenhilfe", 1, 5, sort, true);

    assertThat(result.getTotal()).isEqualTo(3);
    var nord = result.getEmbedded().get(1).getEmbedded();
    assertThat(nord.getId()).isEqualTo(9003L);
    assertThat(nord.getTenantName()).isNull();
    assertThat(nord.getTenantActive()).isTrue();
    assertThat(nord.getTopics()).extracting("name", "description")
        .containsExactly(org.assertj.core.groups.Tuple.tuple("Hafenhilfe", null));
  }

  @Test
  void legacyTopicWithoutADescriptionIsKeptForTheListing() {
    TenantContext.setCurrentTenant(1L);
    when(user.isPlatformAdmin()).thenReturn(false);
    single(1, "[{\"id\":501,\"name\":\"Hilfe\",\"description\":null}]");
    var agencies = List.of(agency(1, 501));

    enrichment.enrichAgenciesWithTopics(agencies);

    assertThat(topicNames(agencies)).containsExactly("Hilfe");
  }

  @Test
  void listingBatchesOneHundredTenantsPerCallAndReusesTheWarmCatalogues() {
    var agencies = LongStream.rangeClosed(1, 101).mapToObj(id -> agency(id, 700)).toList();
    bulk(range(1, 100)).andRespond(withSuccess(catalogues(1, 100), APPLICATION_JSON));
    bulk("101").andRespond(withSuccess(catalogues(101, 101), APPLICATION_JSON));

    enrichment.enrichAgenciesWithTopics(agencies);
    var warm = LongStream.rangeClosed(1, 101).mapToObj(id -> agency(id, 700)).toList();
    enrichment.enrichAgenciesWithTopics(warm);

    assertThat(topicNames(agencies)).hasSize(101).containsOnly("Nachsorge");
    assertThat(topicNames(warm)).hasSize(101).containsOnly("Nachsorge");
  }

  @Test
  void aFailedListingBatchOnlyCostsItsOwnTenantsTheirTopics() {
    // No per-tenant retries for an unreachable batch: they would fail the same way.
    bulk(range(1, 100)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    bulk("101").andRespond(withSuccess(catalogues(101, 101), APPLICATION_JSON));

    var agencies = LongStream.rangeClosed(1, 101).mapToObj(id -> agency(id, 700)).toList();
    enrichment.enrichAgenciesWithTopics(agencies);

    assertThat(agencies.getLast().getAgencyTopics().getFirst().getTopicData().getName())
        .isEqualTo("Nachsorge");
    assertThat(topicNames(agencies.subList(0, 100))).isEmpty();
  }

  @Test
  void anUnavailableOwnerIsNotAskedForTheRemainingBatches() {
    bulk(range(1, 100)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

    var agencies = LongStream.rangeClosed(1, 101).mapToObj(id -> agency(id, 700)).toList();
    enrichment.enrichAgenciesWithTopics(agencies);

    assertThat(topicNames(agencies)).isEmpty();
  }

  @Test
  void anInvalidListingBatchFallsBackPerTenantSoOtherAgenciesKeepTheirTopics() {
    bulk("1,2").andRespond(withSuccess("""
        [{"tenantId":1,"topics":[{"id":501,"name":"Broken"}]},
         {"tenantId":2,"topics":[{"id":601,"name":"Hafenhilfe","status":"ACTIVE"}]}]
        """, APPLICATION_JSON));
    single(1, "[{\"id\":501,\"name\":\"A\"},{\"id\":501,\"name\":\"B\"}]");
    single(2, "[{\"id\":601,\"name\":\"Hafenhilfe\",\"description\":\"Nord\"}]");

    var agencies = List.of(agency(1, 501), agency(2, 601));
    enrichment.enrichAgenciesWithTopics(agencies);

    assertThat(topicNames(agencies.subList(0, 1))).isEmpty();
    assertThat(topicNames(agencies.subList(1, 2))).containsExactly("Hafenhilfe");
  }

  @Test
  void anUnreadableListingBatchFallsBackPerTenant() {
    bulk("1,2").andRespond(withSuccess("""
        [{"tenantId":1,"topics":"not a list"},{"tenantId":2,"topics":[]}]
        """, APPLICATION_JSON));
    single(1, "[{\"id\":501,\"name\":\"Hilfe\"}]");
    single(2, "[{\"id\":601,\"name\":\"Hafenhilfe\"}]");

    var agencies = List.of(agency(1, 501), agency(2, 601));
    enrichment.enrichAgenciesWithTopics(agencies);

    assertThat(topicNames(agencies)).containsExactly("Hilfe", "Hafenhilfe");
  }

  @Test
  void perTenantFallbackSkipsOneRejectedTenantButStopsWhenTheOwnerIsDown() {
    bulk("1,2,3").andRespond(withStatus(HttpStatus.NOT_FOUND));
    server.expect(requestTo("http://consulting/topic")).andExpect(header("tenantId", "1"))
        .andRespond(withStatus(HttpStatus.FORBIDDEN));
    server.expect(requestTo("http://consulting/topic")).andExpect(header("tenantId", "2"))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

    var agencies = List.of(agency(1, 501), agency(2, 601), agency(3, 701));
    enrichment.enrichAgenciesWithTopics(agencies);
    assertThat(topicNames(agencies)).isEmpty();

    server.verify();
    server.reset();
    bulk("1,2,3").andRespond(withStatus(HttpStatus.NOT_FOUND));
    // A 500 can be one tenant's bad data; only 502/503/504 or no connection mean an outage.
    server.expect(requestTo("http://consulting/topic")).andExpect(header("tenantId", "1"))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    single(2, "[{\"id\":601,\"name\":\"Hafenhilfe\"}]");
    single(3, "[{\"id\":701,\"name\":\"Nachsorge\"}]");

    var next = List.of(agency(1, 501), agency(2, 601), agency(3, 701));
    enrichment.enrichAgenciesWithTopics(next);
    assertThat(topicNames(next)).containsExactly("Hafenhilfe", "Nachsorge");
  }

  private static Agency agency(long tenantId, long topicId) {
    var agency = Agency.builder().id(20000 + tenantId).tenantId(tenantId).name("Centre")
        .consultingTypeId(0).build();
    var link = AgencyTopic.builder().agency(agency).topicId(topicId).build();
    agency.setAgencyTopics(new ArrayList<>(List.of(link)));
    return agency;
  }

  private static List<String> topicNames(List<Agency> agencies) {
    return agencies.stream().flatMap(agency -> agency.getAgencyTopics().stream())
        .map(AgencyTopic::getTopicData)
        .filter(topic -> topic != null && topic.getName() != null)
        .map(de.caritas.cob.agencyservice.api.model.TopicDTO::getName).toList();
  }

  private static String range(long first, long last) {
    return LongStream.rangeClosed(first, last).mapToObj(Long::toString)
        .collect(Collectors.joining(","));
  }

  private static String catalogues(long first, long last) {
    return LongStream.rangeClosed(first, last).mapToObj(id -> "{\"tenantId\":" + id
            + ",\"topics\":[{\"id\":700,\"name\":\"Nachsorge\",\"description\":\"Süd\","
            + "\"status\":\"ACTIVE\"}]}")
        .collect(Collectors.joining(",", "[", "]"));
  }

  private void tenants(String ids, String response) {
    server.expect(requestTo("http://tenants/tenant/public/ids"))
        .andExpect(method(HttpMethod.POST)).andExpect(content().json(ids))
        .andRespond(withSuccess(response, APPLICATION_JSON));
  }

  private ResponseActions bulk(String ids) {
    return server.expect(outgoing -> {
      assertThat(outgoing.getURI().getAuthority()).isEqualTo("consulting");
      assertThat(outgoing.getURI().getPath()).isEqualTo("/topic/batch/tenants");
      assertThat(outgoing.getURI().getQuery()).isEqualTo("tenantIds=" + ids);
    }).andExpect(method(HttpMethod.GET)).andExpect(header("tenantId", "0"))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
        .andExpect(headerDoesNotExist(HttpHeaders.COOKIE));
  }

  private void single(long id, String response) {
    server.expect(requestTo("http://consulting/topic"))
        .andExpect(header("tenantId", Long.toString(id)))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
        .andRespond(withSuccess(response, APPLICATION_JSON));
  }
}
