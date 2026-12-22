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
   * Every Träger's topics with an online, non-deleted agency; same columns as {@link
   * AgencyRepository#findAvailableAgencyTopics()}. Native on purpose: a JPQL query would still be
   * narrowed by a tenant filter enabled earlier on the same session.
   */
  @Query(value = "SELECT a.tenant_id AS tenantId, t.topic_id AS topicId, "
      + "CASE WHEN CHAR_LENGTH(a.content_dpp) > 1000 THEN 'long' ELSE a.content_dpp END AS agencyDpp, "
      + "CASE WHEN CHAR_LENGTH(a.consent_text) > 1000 THEN 'long' ELSE a.consent_text END AS agencyConsent, "
      + "CASE WHEN CHAR_LENGTH(a.content_imprint) > 1000 THEN 'long' ELSE a.content_imprint END AS agencyImprint, "
      + "CASE WHEN CHAR_LENGTH(t.content_dpp) > 1000 THEN 'long' ELSE t.content_dpp END AS topicDpp, "
      + "t.publication_status AS topicDppStatus, "
      + "CASE WHEN CHAR_LENGTH(t.consent_text) > 1000 THEN 'long' ELSE t.consent_text END AS topicConsent, "
      + "CASE WHEN CHAR_LENGTH(t.content_imprint) > 1000 THEN 'long' ELSE t.content_imprint END AS topicImprint, "
      + "t.publication_status_imprint AS topicImprintStatus, "
      + "d.id AS sharedDppId, "
      + "CASE WHEN CHAR_LENGTH(d.content) > 1000 THEN 'long' ELSE d.content END AS sharedDpp, "
      + "d.publication_status AS sharedDppStatus, "
      + "CASE WHEN CHAR_LENGTH(d.consent_text) > 1000 THEN 'long' ELSE d.consent_text END AS sharedConsent, "
      + "i.id AS sharedImprintId, "
      + "CASE WHEN CHAR_LENGTH(i.content) > 1000 THEN 'long' ELSE i.content END AS sharedImprint, "
      + "i.publication_status AS sharedImprintStatus "
      + "FROM agency a JOIN agency_topic t ON t.agency_id = a.id "
      + "LEFT JOIN legal_text d ON d.id = t.dpp_id "
      + "LEFT JOIN legal_text i ON i.id = t.imprint_id "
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
