package de.caritas.cob.agencyservice.api.repository.agency;

import de.caritas.cob.agencyservice.api.repository.TenantUnaware;
import de.caritas.cob.agencyservice.api.statistics.AgencyStatisticsNameDTO;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository for the Agency entity
 *
 */
@Repository("agencyTenantUnawareRepository")
@TenantUnaware
public interface AgencyTenantUnawareRepository extends JpaRepository<Agency, Long>, AgencyRepository {

  @Query(
      value = SELECT_WITHOUT_TOPICS
          + GROUP_BY_ORDER_BY,
      nativeQuery = true)
  List<Agency> searchWithoutTopic(@Param(value = "postcode") String postCode,
      @Param(value = "length") int length, @Param(value = "type") Integer consultingTypeId,
      @Param(value = "age") Integer age,
      @Param(value = "gender") String gender,
      Long tenantId);


  @Query(
      value = SELECT_WITH_TOPICS
          + GROUP_BY_ORDER_BY,
      nativeQuery = true)
  List<Agency> searchWithTopic(@Param(value = "postcode") String postCode,
      @Param(value = "length") int length, @Param(value = "type") Integer consultingTypeId,
      @Param(value = "topicId") int topicId,
      @Param(value = "age") Integer age,
      @Param(value = "gender") String gender,
      Long tenantId);

  /**
   * Every Träger's topics with an online, non-deleted agency. Native on purpose: a JPQL query
   * would still be narrowed by a tenant filter enabled earlier on the same session.
   */
  @Query(value = "SELECT DISTINCT a.tenant_id AS tenantId, t.topic_id AS topicId FROM agency a "
      + "JOIN agency_topic t ON t.agency_id = a.id "
      + "WHERE a.is_offline = 0 AND a.delete_date IS NULL", nativeQuery = true)
  List<AvailableTopic> findAvailableAgencyTopics();

  Optional<Agency> findByIdAndDeleteDateNull(Long agencyId);

  @EntityGraph(attributePaths = {"agencyTopics", "agencyTopics.dpp", "agencyTopics.imprint"})
  List<Agency> findByIdIn(List<Long> agencyIds);

  @EntityGraph(attributePaths = {"agencyTopics", "agencyTopics.dpp", "agencyTopics.imprint"})
  List<Agency> findByConsultingTypeId(int consultingTypeId);

  List<Agency> findByTenantId(Long tenantId);

  /** Id, name and Träger of every non-deleted agency of every tenant, one query, sorted by name. */
  @Query("SELECT new de.caritas.cob.agencyservice.api.statistics.AgencyStatisticsNameDTO("
      + "a.id, a.name, a.tenantId) FROM Agency a WHERE a.deleteDate IS NULL "
      + "ORDER BY a.name ASC, a.id ASC")
  List<AgencyStatisticsNameDTO> findStatisticsNamesOfNonDeletedAgencies();
}
