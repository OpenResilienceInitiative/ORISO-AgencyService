package de.caritas.cob.agencyservice.api.admin.service.agency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.AgencyServiceApplication;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.service.TopicService;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.api.model.Sort;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;

/** Actual migrated MariaDB, not H2's different text semantics. */
@SpringBootTest(classes = AgencyServiceApplication.class)
@ActiveProfiles("testing")
@Testcontainers
@TestPropertySource(properties = {
    "spring.datasource.driver-class-name=org.mariadb.jdbc.Driver",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MariaDBDialect",
    "spring.liquibase.enabled=true",
    "spring.liquibase.contexts=seed",
    "spring.jpa.hibernate.ddl-auto=validate",
    "multitenancy.enabled=false",
    "feature.topics.enabled=true"})
class AgencyAdminSearchMariaDbIT {
  @Container
  static final MariaDBContainer MARIA_DB = new MariaDBContainer("mariadb:10.11.18")
      .withDatabaseName("agencyservice");

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", MARIA_DB::getJdbcUrl);
    registry.add("spring.datasource.username", MARIA_DB::getUsername);
    registry.add("spring.datasource.password", MARIA_DB::getPassword);
  }

  @Autowired private AgencyAdminSearchService search;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @MockitoBean private AuthenticatedUser user;
  @MockitoBean private TenantService tenantService;
  @MockitoBean private TopicService topics;

  @BeforeEach
  void fixtures() {
    when(user.getTenantId()).thenReturn(71L);
    when(tenantService.getRestrictedTenantDataByTenantIds(anyCollection()))
        .thenReturn(List.of(new RestrictedTenantDTO().id(71L).name("Träger Éclair")));
    insert(980001L, "Müller", "Caféstraße", "Köln");
    insert(980002L, "Müller", "Caféstraße", "Köln");
    insert(980003L, "Other %_!", null, null);
  }

  void insert(long id, String name, String street, String city) {
    jdbc.update("insert into agency (id,id_old,tenant_id,name,street,city,postcode,consulting_type) "
        + "values (?,?,71,?,?,?,'12345',0)", id, id, name, street, city);
  }

  @AfterEach
  void cleanup() {
    jdbc.update("delete from agency_topic where agency_id between 981001 and 981100");
    jdbc.update("delete from agency where id between 981001 and 981100");
    jdbc.update("delete from agency where id between 980001 and 980003");
  }

  @Test
  void sharedTopicsAreMatchedBeforePagingWithoutOneCandidateIdPerBind() {
    jdbc.update("insert into agency (id,id_old,tenant_id,name,postcode,consulting_type) "
        + "select 981000+seq,981000+seq,71,'Centre','12345',0 from seq_1_to_100");
    jdbc.update("insert into agency_topic (id,agency_id,topic_id) "
        + "select 981000+seq,981000+seq,711 from seq_1_to_100");
    jdbc.update("insert into agency_topic (id,agency_id,topic_id) values (981101,981100,712)");
    when(topics.getAllTopics()).thenReturn(List.of(
        new TopicDTO().id(711L).name("Cré dit").description("Finance"),
        new TopicDTO().id(712L).name("Recht").description("Legal advice")));
    var sort = new Sort().field(Sort.FieldEnum.ID).order(Sort.OrderEnum.ASC);
    var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      var page = search.searchAgencies("eclair cre centre", 10, 10, sort);
      assertThat(page.getTotal()).isEqualTo(100);
      assertThat(page.getEmbedded().getLast().getEmbedded().getId()).isEqualTo(981100L);
      assertThat(statistics.getPrepareStatementCount()).isEqualTo(4);
      var match = search.searchAgencies("cre recht", 1, 1, sort);
      assertThat(match.getTotal()).isOne();
      assertThat(match.getEmbedded().getFirst().getEmbedded().getId()).isEqualTo(981100L);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }

  @Test
  void composedAndDecomposedAccentsMatchAcrossAllLocalFieldsBeforePaging() {
    var sort = new Sort().field(Sort.FieldEnum.ID).order(Sort.OrderEnum.ASC);
    for (String q : List.of("MULLER cafestraße KOLN", "müller caféstraße köln")) {
      var page = search.searchAgencies(q, 2, 1, sort);
      assertThat(page.getTotal()).isEqualTo(2);
      assertThat(page.getEmbedded()).extracting(row -> row.getEmbedded().getId())
          .containsExactly(980002L);
    }
    assertThat(search.searchAgencies("980001 12345 eclair", 1, 10, sort).getTotal()).isEqualTo(1);
  }

  @Test
  void wildcardCharactersRemainLiteralAndSchemaCollationsAreMeasured() {
    for (String q : List.of("%", "_", "!", "%_!")) {
      var page = search.searchAgencies(q, 1, 10, null);
      assertThat(page.getTotal()).isEqualTo(1);
      assertThat(page.getEmbedded()).extracting(row -> row.getEmbedded().getId())
          .containsExactly(980003L);
    }
    var collations = jdbc.queryForList("select column_name,collation_name "
        + "from information_schema.columns where table_schema=database() and table_name='agency' "
        + "and column_name in ('name','street','postcode','city')");
    assertThat(collations).hasSize(4);
    System.out.println("Agency search migrated column collations: " + collations);
  }
}
