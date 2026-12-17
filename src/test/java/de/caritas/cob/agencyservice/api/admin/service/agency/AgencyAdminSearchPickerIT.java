package de.caritas.cob.agencyservice.api.admin.service.agency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import de.caritas.cob.agencyservice.AgencyServiceApplication;
import de.caritas.cob.agencyservice.api.admin.service.UserAdminService;
import de.caritas.cob.agencyservice.api.model.AgencyAdminFullResponseDTO;
import de.caritas.cob.agencyservice.api.model.AgencyAdminResponseDTO;
import de.caritas.cob.agencyservice.api.model.Sort;
import de.caritas.cob.agencyservice.api.service.TenantService;
import de.caritas.cob.agencyservice.api.service.TopicService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.tenantservice.generated.web.model.RestrictedTenantDTO;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

/** Real database; only remote services are mocked, and topics are answered per tenant. */
@SpringBootTest(classes = AgencyServiceApplication.class)
@TestPropertySource(
    properties = {
        "spring.profiles.active=testing",
        "feature.topics.enabled=true",
        // Production runs multi-tenant, so this hits the @Primary tenant-support search.
        "multitenancy.enabled=true"})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@Sql(scripts = "/database/AgencyDatabase.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@Sql("/database/AgencyPickerSearch.sql")
@Sql(executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD, statements = {
    "delete from agency_topic where agency_id between 9001 and 9005",
    "delete from agency where id between 9001 and 9005"})
class AgencyAdminSearchPickerIT {

  private static final long OWN_TENANT = 1L;
  private static final long OTHER_TENANT = 2L;

  @Autowired private AgencyAdminSearchService agencyAdminSearchService;

  @MockitoBean private AuthenticatedUser authenticatedUser;
  @MockitoBean private UserAdminService userAdminService;
  @MockitoBean private TopicService topicService;
  @MockitoBean private TenantService tenantService;

  /** Constructor dependency of AgencyController; not exercised here. */
  @MockitoBean
  private de.caritas.cob.agencyservice.api.service.TopicEnrichmentService topicEnrichmentService;

  @BeforeEach
  void topicsAndTenantsPerTenant() {
    when(topicService.getAllTopicsOfTenant(OWN_TENANT)).thenReturn(topicsOf(OWN_TENANT));
    when(topicService.getAllTopicsOfTenant(OTHER_TENANT)).thenReturn(topicsOf(OTHER_TENANT));
    // The "current tenant" lookup answers for whatever tenant the request runs in.
    when(topicService.getAllTopics())
        .thenAnswer(invocation -> topicsOf(TenantContext.getCurrentTenant()));
    when(tenantService.getRestrictedTenantDataByTenantId(OWN_TENANT))
        .thenReturn(new RestrictedTenantDTO().id(OWN_TENANT).name("Träger Köln"));
    when(tenantService.getRestrictedTenantDataByTenantId(OTHER_TENANT))
        .thenReturn(new RestrictedTenantDTO().id(OTHER_TENANT).name("Träger Nord"));
    when(tenantService.getRestrictedTenantDataByTenantIds(org.mockito.ArgumentMatchers.anyCollection()))
        .thenAnswer(invocation -> ((java.util.Collection<Long>) invocation.getArgument(0)).stream()
            .map(id -> new RestrictedTenantDTO().id(id)
                .name(id.equals(1L) ? "Träger Köln" : "Träger Nord")).toList());
    when(authenticatedUser.requireUserId()).thenReturn("agency-admin-id");
    when(authenticatedUser.getAccessToken()).thenReturn("token");
  }

  @Test
  void search_Should_MatchTheTopicName_When_TheAgencyNameDoesNotMatch() {
    actAsTenantAdmin();

    var ids = ids(search("schuldner", false));

    // 9001 and 9004 carry topic 501 "Schuldnerberatung", 9005 "Lotsenhaus" only through it.
    assertThat(ids).containsExactlyInAnyOrder(9001L, 9004L, 9005L);
  }

  @Test
  void search_Should_LeaveOutDeletedAgencies_When_ExcludeDeletedIsSet() {
    actAsTenantAdmin();

    assertThat(ids(search("schuldner", true))).containsExactlyInAnyOrder(9001L, 9005L);
  }

  @Test
  void search_Should_ShowOnlyTheOwnTenant_When_TenantAdminSearches() {
    actAsTenantAdmin();

    assertThat(ids(search("zebrafink", false))).containsExactlyInAnyOrder(9001L, 9002L, 9004L);
  }

  @Test
  void search_Should_ShowOnlyAdministeredAgencies_When_AgencyAdminSearches() {
    actAsAgencyAdminOf(9002L);

    assertThat(ids(search("zebrafink", false))).containsExactly(9002L);
    // 9002 offers "Suchtberatung" only, so a debt-counselling search finds nothing.
    assertThat(ids(search("schuldner", false))).isEmpty();
  }

  @Test
  void search_Should_MatchTopicsOfEveryTenant_When_PlatformAdminSearches() {
    actAsPlatformAdmin();

    var ids = ids(search("schuldnerberatung nord", true));

    // Topic 601 belongs to tenant 2 — found although the platform admin's own tenant is 0.
    assertThat(ids).containsExactly(9003L);
  }

  @Test
  void search_Should_NotFindATopicOfAForeignTenant_When_TenantAdminSearches() {
    actAsTenantAdmin();

    // Topic 601 "Schuldnerberatung Nord" exists only in tenant 2.
    assertThat(ids(search("schuldnerberatung nord", false))).isEmpty();
  }

  @Test
  void search_Should_FindNothingAcrossTenants_When_TenantZeroCallerIsNoPlatformAdmin() {
    TenantContext.setCurrentTenant(0L);
    when(authenticatedUser.getTenantId()).thenReturn(0L);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);

    assertThat(ids(search("zebrafink", false))).isEmpty();
    assertThat(ids(search("schuldnerberatung nord", false))).isEmpty();
  }

  @Test
  void search_Should_SeeEveryTenant_When_TechnicalUserSearches() {
    TenantContext.setCurrentTenant(0L);
    when(authenticatedUser.getTenantId()).thenReturn(null);
    when(authenticatedUser.isTechnicalUser()).thenReturn(true);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);

    assertThat(ids(search("zebrafink", false)))
        .containsExactlyInAnyOrder(9001L, 9002L, 9003L, 9004L);
  }

  @Test
  void search_Should_TreatPercentAndUnderscoreAsPlainText() {
    actAsTenantAdmin();

    // Unescaped, "%" and "_" are LIKE wildcards and would match "Zebrafink Mitte".
    assertThat(ids(search("zebra%mitte", false))).isEmpty();
    assertThat(ids(search("zebrafink_mitte", false))).isEmpty();
    assertThat(ids(search("zebrafink mitte", false))).containsExactly(9001L);
  }

  @Test
  void search_Should_CarryWhatThePickerShows() {
    actAsPlatformAdmin();

    AgencyAdminResponseDTO agency =
        search("zebrafink hafen", true).get(0).getEmbedded();

    assertThat(agency.getId()).isEqualTo(9003L);
    assertThat(agency.getName()).isEqualTo("Zebrafink Hafen");
    assertThat(agency.getPostcode()).isEqualTo("20457");
    assertThat(agency.getCity()).isEqualTo("Hamburg");
    assertThat(agency.getTenantId()).isEqualTo(OTHER_TENANT);
    assertThat(agency.getTenantName()).isEqualTo("Träger Nord");
    assertThat(agency.getTopics()).extracting("name").containsExactly("Schuldnerberatung Nord");
  }

  @Test
  void search_Should_KeepDeletedAgencies_When_ExcludeDeletedIsNotSet() {
    actAsTenantAdmin();

    // Backwards compatible: the agency list of the Admin still shows soft-deleted agencies.
    assertThat(ids(agencyAdminSearchService.searchAgencies("zebrafink alt", 1, 10, null)
            .getEmbedded()))
        .containsExactly(9004L);
  }

  @Test
  void search_Should_KeepTheOwnTenant_When_TenantAdminFiltersByTheOwnTenant() {
    actAsTenantAdmin();

    assertThat(ids(searchInTenant("zebrafink", OWN_TENANT)))
        .containsExactlyInAnyOrder(9001L, 9002L, 9004L);
  }

  @Test
  void search_Should_FindNothing_When_TenantAdminFiltersByAForeignTenant() {
    actAsTenantAdmin();

    // The filter only narrows; it never widens the own-tenant scope to tenant 2.
    assertThat(ids(searchInTenant("zebrafink", OTHER_TENANT))).isEmpty();
    assertThat(ids(searchInTenant("", OTHER_TENANT))).isEmpty();
  }

  @Test
  void search_Should_ShowEveryTenant_When_PlatformAdminSetsNoTenant() {
    actAsPlatformAdmin();

    assertThat(ids(searchInTenant("zebrafink", null)))
        .containsExactlyInAnyOrder(9001L, 9002L, 9003L, 9004L);
  }

  @Test
  void search_Should_ShowOnlyTheChosenTenant_When_PlatformAdminFiltersByTenant() {
    actAsPlatformAdmin();

    assertThat(ids(searchInTenant("zebrafink", OTHER_TENANT))).containsExactly(9003L);
    assertThat(ids(searchInTenant("zebrafink", OWN_TENANT)))
        .containsExactlyInAnyOrder(9001L, 9002L, 9004L);
    // Without a keyword the seed's own tenant-2 agencies come along, but never another tenant's.
    assertThat(searchInTenant("", OTHER_TENANT))
        .extracting(agency -> agency.getEmbedded().getTenantId())
        .isNotEmpty()
        .containsOnly(OTHER_TENANT);
  }

  @Test
  void search_Should_MatchTopicsOfTheChosenTenantOnly_When_PlatformAdminFiltersByTenant() {
    actAsPlatformAdmin();

    // "schuldner" matches topic 501 (tenant 1) and 601 (tenant 2); tenant 2 keeps only 601.
    assertThat(ids(searchInTenant("schuldner", OTHER_TENANT))).containsExactly(9003L);
    assertThat(ids(searchInTenant("schuldnerberatung nord", OWN_TENANT))).isEmpty();
  }

  @Test
  void search_Should_FilterInTheQuery_When_ThePageIsSmallerThanTheHits() {
    actAsPlatformAdmin();

    // Sorted by name, page 1 of size 1 across all tenants is "Zebrafink Alt" (tenant 1).
    var result = agencyAdminSearchService.searchAgencies("zebrafink", 1, 1, byName(),
        new AgencySearchFilter(false, OTHER_TENANT));

    assertThat(ids(result.getEmbedded())).containsExactly(9003L);
    assertThat(result.getTotal()).isEqualTo(1);
  }

  @Test
  void search_Should_StayWithinAdministeredAgencies_When_AgencyAdminFiltersByTenant() {
    actAsAgencyAdminOf(9002L);

    assertThat(ids(searchInTenant("zebrafink", OWN_TENANT))).containsExactly(9002L);
    assertThat(ids(searchInTenant("zebrafink", OTHER_TENANT))).isEmpty();
  }

  @Test
  void search_Should_ShowOnlyTheChosenTenant_When_TechnicalUserFiltersByTenant() {
    TenantContext.setCurrentTenant(0L);
    when(authenticatedUser.getTenantId()).thenReturn(null);
    when(authenticatedUser.isTechnicalUser()).thenReturn(true);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);

    assertThat(ids(searchInTenant("zebrafink", OTHER_TENANT))).containsExactly(9003L);
  }

  @Test
  void search_Should_FindNothing_When_TenantZeroCallerIsNoPlatformAdminAndFiltersByTenant() {
    TenantContext.setCurrentTenant(0L);
    when(authenticatedUser.getTenantId()).thenReturn(0L);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);

    assertThat(ids(searchInTenant("zebrafink", OWN_TENANT))).isEmpty();
  }

  @Test
  void search_Should_AndTokensAcrossLocalFieldsAndId() {
    actAsTenantAdmin();
    assertThat(ids(search("9001 50667", false))).containsExactly(9001L);
    assertThat(ids(search("zebrafink 50999", false))).containsExactly(9002L);
    assertThat(ids(search("zebrafink 50999 absent", false))).isEmpty();
  }

  @Test
  void search_Should_MatchTenantNameWithLocalAndTopicTokens() {
    actAsTenantAdmin();
    assertThat(ids(search("TRÄGER mitte schuldner", false))).containsExactly(9001L);
  }

  @Test
  void search_Should_FailInsteadOfOmittingMatches_WhenTopicOwnerFails() {
    actAsTenantAdmin();
    when(topicService.getAllTopics()).thenThrow(new IllegalStateException("owner unavailable"));
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> search("zebrafink", false))
        .isInstanceOf(RuntimeException.class);
  }

  @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

  @Test
  void search_Should_MatchStreetAndLiteralWildcardOnlyQueries() {
    actAsTenantAdmin();
    jdbc.update("update agency set street = ? where id = 9001", "Harbor %_! Avenue");
    assertThat(ids(search("harbor 9001", false))).containsExactly(9001L);
    for (String literal : List.of("%", "_", "!", "%_!")) {
      assertThat(ids(search(literal, false))).containsExactly(9001L);
    }
  }

  @Test
  void search_Should_MatchAllLinkedTopicsAndAndThemWithTenantName() {
    actAsTenantAdmin();
    jdbc.update("insert into agency_topic (id, agency_id, topic_id) values (99002,9001,502)");
    assertThat(ids(search("schuldner sucht träger", false))).containsExactly(9001L);
  }

  @Test
  void search_Should_ResolveAllScopedMetadataBeforePagingAndReuseIt() {
    actAsPlatformAdmin();
    var page = agencyAdminSearchService.searchAgencies("nord zebrafink", 1, 1, byName());
    assertThat(ids(page.getEmbedded())).containsExactly(9003L);
    assertThat(page.getTotal()).isEqualTo(1);
    org.mockito.Mockito.verify(topicService, org.mockito.Mockito.times(1))
        .getAllTopicsOfTenant(OTHER_TENANT);
    org.mockito.Mockito.verify(tenantService, org.mockito.Mockito.never())
        .getRestrictedTenantDataByTenantId(OTHER_TENANT);
  }

  @Test
  void restrictedScopeIsConsistentAcrossCandidatesResultsAndCountButRefreshedNextSearch() {
    actAsAgencyAdminOf(9001L);
    when(userAdminService.getAdminUserAgencyIds("agency-admin-id"))
        .thenReturn(List.of(9001L), List.of(9002L), List.of());

    var first = agencyAdminSearchService.searchAgencies("zebrafink", 1, 1, byName());
    assertThat(ids(first.getEmbedded())).containsExactly(9001L);
    assertThat(first.getTotal()).isOne();
    var second = agencyAdminSearchService.searchAgencies("", 1, 1, byName());
    assertThat(ids(second.getEmbedded())).containsExactly(9002L);
    assertThat(second.getTotal()).isOne();
    assertThat(search("zebrafink", false)).isEmpty();
    org.mockito.Mockito.verify(userAdminService, org.mockito.Mockito.times(3))
        .getAdminUserAgencyIds("agency-admin-id");
  }

  @Test
  void keywordSearchReusesFreshTenantBatchForStatusAndRefreshesItNextRequest() {
    actAsAgencyAdminOf(9001L);
    when(tenantService.getRestrictedTenantDataByTenantIds(List.of(OWN_TENANT)))
        .thenReturn(List.of(new RestrictedTenantDTO().id(1L).name("Träger").active(false)),
            List.of(new RestrictedTenantDTO().id(1L).name("Träger").active(true)));

    var paused = search("träger", false).getFirst().getEmbedded();
    assertThat(paused.getTenantActive()).isFalse();
    assertThat(paused.getRestrictions()).contains("tenant_inactive");
    assertThat(search("träger", false).getFirst().getEmbedded().getTenantActive()).isTrue();
    org.mockito.Mockito.verify(tenantService, org.mockito.Mockito.never())
        .isTenantInactive(OWN_TENANT);
  }

  @Test
  void keywordSearchDoesNotNeedTopicMetadataForScopedAgenciesWithoutLinks() {
    actAsAgencyAdminOf(9002L);
    jdbc.update("delete from agency_topic where agency_id = 9002");
    when(topicService.getAllTopics()).thenThrow(new IllegalStateException("owner unavailable"));
    assertThat(ids(search("träger zebrafink", false))).containsExactly(9002L);
  }

  @Test
  void search_Should_KeepMetadataRequestsWithinRestrictedAgencyScope() {
    actAsAgencyAdminOf(9002L);
    assertThat(ids(search("träger", false))).containsExactly(9002L);
    org.mockito.Mockito.verify(tenantService).getRestrictedTenantDataByTenantIds(List.of(1L));
    org.mockito.Mockito.verify(topicService, org.mockito.Mockito.never()).getAllTopicsOfTenant(2L);
  }

  @Test
  void search_Should_KeepTopicIdsWithinTheirOwningTenant() {
    actAsPlatformAdmin();
    when(topicService.getAllTopicsOfTenant(OTHER_TENANT))
        .thenReturn(List.of(topic(501L, "ForeignExclusive")));
    jdbc.update("insert into agency_topic (id, agency_id, topic_id) values (99003,9003,501)");
    assertThat(ids(search("ForeignExclusive", false))).containsExactly(9003L);
  }

  @Test
  void search_Should_FailInsteadOfOmittingMatches_WhenTenantOwnerFails() {
    actAsTenantAdmin();
    when(tenantService.getRestrictedTenantDataByTenantIds(org.mockito.ArgumentMatchers.anyCollection()))
        .thenThrow(new IllegalStateException("owner unavailable"));
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> search("zebrafink", false))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void search_Should_KeepTotalAndSortForMultipleMatchingPagesAndClear() {
    actAsTenantAdmin();
    var page = agencyAdminSearchService.searchAgencies("zebrafink träger", 2, 1, byName());
    assertThat(ids(page.getEmbedded())).containsExactly(9001L);
    assertThat(page.getTotal()).isEqualTo(3);
    assertThat(search("  ", false)).hasSizeGreaterThan(3);
    assertThat(ids(search(" * ", false))).containsExactlyElementsOf(ids(search("", false)));
  }

  private List<AgencyAdminFullResponseDTO> searchInTenant(String q, Long tenantId) {
    return agencyAdminSearchService
        .searchAgencies(q, 1, 50, byName(), new AgencySearchFilter(false, tenantId))
        .getEmbedded();
  }

  private static Sort byName() {
    return new Sort().field(Sort.FieldEnum.NAME).order(Sort.OrderEnum.ASC);
  }

  private List<AgencyAdminFullResponseDTO> search(String q, boolean excludeDeleted) {
    return agencyAdminSearchService
        .searchAgencies(
            q, 1, 50, new Sort().field(Sort.FieldEnum.NAME).order(Sort.OrderEnum.ASC),
            excludeDeleted)
        .getEmbedded();
  }

  private static List<Long> ids(List<AgencyAdminFullResponseDTO> result) {
    return result.stream().map(AgencyAdminFullResponseDTO::getEmbedded)
        .map(AgencyAdminResponseDTO::getId).toList();
  }

  @AfterEach
  void clearTenant() {
    TenantContext.clear();
  }

  private void actAsTenantAdmin() {
    TenantContext.setCurrentTenant(OWN_TENANT);
    when(authenticatedUser.getTenantId()).thenReturn(OWN_TENANT);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
  }

  private void actAsPlatformAdmin() {
    TenantContext.setCurrentTenant(0L);
    when(authenticatedUser.getTenantId()).thenReturn(0L);
    when(authenticatedUser.isPlatformAdmin()).thenReturn(true);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(false);
  }

  private void actAsAgencyAdminOf(Long agencyId) {
    TenantContext.setCurrentTenant(OWN_TENANT);
    when(authenticatedUser.getTenantId()).thenReturn(OWN_TENANT);
    when(authenticatedUser.hasRestrictedAgencyPriviliges()).thenReturn(true);
    when(userAdminService.getAdminUserAgencyIds(anyString())).thenReturn(List.of(agencyId));
  }

  private static List<TopicDTO> topicsOf(Long tenantId) {
    if (Long.valueOf(OWN_TENANT).equals(tenantId)) {
      return List.of(topic(501L, "Schuldnerberatung"), topic(502L, "Suchtberatung"));
    }
    if (Long.valueOf(OTHER_TENANT).equals(tenantId)) {
      return List.of(topic(601L, "Schuldnerberatung Nord"));
    }
    return List.of();
  }

  private static TopicDTO topic(Long id, String name) {
    return new TopicDTO().id(id).name(name).description("Advice");
  }
}
