package de.caritas.cob.agencyservice.api.repository.agency;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Repository for the Agency entity
 *
 */
public interface AgencyRepository extends JpaRepository<Agency, Long> {

  String AND_WITH_BRACKET = "AND (";
  String SELECT_WITH_TOPICS = "SELECT a.*, :tenantId FROM agency a "
      + "LEFT JOIN agency_postcode_range r ON a.id = r.agency_id "
      + "INNER JOIN agency_topic at ON a.id = at.agency_id "
      + "WHERE (:postcode is NULL OR ((CAST(:postcode AS INT) BETWEEN CAST(SUBSTR(r.postcode_from, 1, :length) AS int) "
      + "AND CAST(SUBSTR(r.postcode_to, 1, :length) AS int)))) " + "AND a.is_offline = 0 "
      + "AND (:type is NULL OR a.consulting_type = :type) "
      + "AND at.topic_id = :topicId "
      + AND_WITH_BRACKET
      + " (:age IS NULL) OR (a.age_from <= :age)"
      + ") "
      + AND_WITH_BRACKET
      + " (:age IS NULL) OR (COALESCE(a.age_to, :age) >= :age)"
      + ") "
      + "AND ((:counselling_relation IS NULL) OR (a.counselling_relations LIKE CONCAT('%,',:counselling_relation,'%') OR a.counselling_relations LIKE CONCAT(:counselling_relation,'%'))) "
      + "AND ((:gender IS NULL) OR (a.genders LIKE CONCAT('%,',:gender,'%') OR a.genders LIKE CONCAT(:gender,'%'))) "
      + "AND a.delete_date IS NULL ";

  String SELECT_WITHOUT_TOPICS = "SELECT a.*, :tenantId FROM agency a "
      + "LEFT JOIN agency_postcode_range r ON a.id = r.agency_id "
      + "WHERE "
      + "(:postcode is NULL OR ((CAST(:postcode AS INT) BETWEEN CAST(SUBSTR(r.postcode_from, 1, :length) AS int) "
      + "AND CAST(SUBSTR(r.postcode_to, 1, :length) AS int)))) " + "AND a.is_offline = 0 "
      + "AND (:type is NULL OR a.consulting_type = :type) "
      + AND_WITH_BRACKET
      + " (:age IS NULL) OR (a.age_from <= :age)"
      + ") "
      + AND_WITH_BRACKET
      + " (:age IS NULL) OR (COALESCE(a.age_to, :age) >= :age)"
      + ") "
      + "AND ((:counselling_relation IS NULL) OR (a.counselling_relations LIKE CONCAT('%,',:counselling_relation,'%') OR a.counselling_relations LIKE CONCAT(:counselling_relation,'%'))) "
      + "AND ((:gender IS NULL) OR (a.genders LIKE CONCAT('%,',:gender,'%') OR a.genders LIKE CONCAT(:gender,'%'))) "
      + "AND a.delete_date IS NULL ";

  // Only topics a help-seeker can actually reach. Without the reachability filter this reports
  // topics whose every agency is offline or soft-deleted, and registration offers them as valid
  // choices that dead-end on "Keine Online-Beratungsstelle gefunden" (ORISO-Frontend#245).
  // The WHERE also gives AgencyTenantAwareRepository's `AND a.tenant_id = :tenantId` a real
  // predicate to attach to instead of widening the INNER JOIN condition.
  String SELECT_ALL_AGENCIES_TOPICS = "SELECT distinct(at.topic_id) FROM agency_topic at "
      + "INNER JOIN agency a ON a.id = at.agency_id "
      + "WHERE a.is_offline = 0 AND a.delete_date IS NULL ";

  String GROUP_BY_ORDER_BY = "GROUP BY a.id "
      + "ORDER BY a.postcode DESC";

  String ORDER_BY_TOPIC = "ORDER BY at.topic_id";

  /**
   * Returns a list of {@link Agency}s that are assigned to the given post code.
   *
   * @param postCode the postcode
   * @param length the length
   * @return a {@link List} of {@link Agency} instances
   */
  @Query(
      value = SELECT_WITHOUT_TOPICS
          + GROUP_BY_ORDER_BY,
      nativeQuery = true)
  List<Agency> searchWithoutTopic(@Param(value = "postcode") String postCode,
      @Param(value = "length") int length, @Param(value = "type") Integer consultingTypeId,
      @Param(value = "age") Integer age,
      @Param(value = "gender") String gender,
      @Param(value = "counselling_relation") String counsellingRelation,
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
      @Param(value = "counselling_relation") String counsellingRelation,
      Long tenantId);

  @Query(
      value = SELECT_ALL_AGENCIES_TOPICS
          + ORDER_BY_TOPIC,
      nativeQuery = true)
  List<Integer> findAllAgenciesTopics(Long tenantId);

  /** A topic of a centre that may be on offer; its legal texts are still to be checked. */
  interface AvailableTopic {
    Long getTenantId();

    Long getAgencyId();

    Long getTopicId();
  }

  /**
   * Topics of the online, non-deleted agencies the current tenant may see. Leaves out centres where
   * one of the three legal texts is stored nowhere (ORISO-Frontend#3068). A stored text can still be
   * a draft or have no wording, so {@code AgencyLegalPublicationGate} must decide on the rest.
   */
  @Query("select a.tenantId as tenantId, a.id as agencyId, t.topicId as topicId "
      + "from Agency a join a.agencyTopics t left join t.dpp d left join t.imprint i "
      + "where a.offline = false and a.deleteDate is null "
      + "and (a.contentDpp is not null or t.contentDpp is not null or d.content is not null) "
      + "and (a.consentText is not null or t.consentText is not null or d.consentText is not null) "
      + "and (a.contentImprint is not null or t.contentImprint is not null or i.content is not null) "
      + "order by a.id, t.topicId")
  List<AvailableTopic> findAvailableAgencyTopics();

  /** The centres behind {@link #findAvailableAgencyTopics()}, with their full legal texts. */
  @Query("select distinct a from Agency a left join fetch a.agencyTopics t "
      + "left join fetch t.dpp left join fetch t.imprint where a.id in :agencyIds")
  List<Agency> findForLegalCheck(@Param("agencyIds") Collection<Long> agencyIds);

  Optional<Agency> findByIdAndDeleteDateNull(Long agencyId);

  @EntityGraph(attributePaths = {"agencyTopics", "agencyTopics.dpp", "agencyTopics.imprint"})
  List<Agency> findByIdIn(List<Long> agencyIds);

  @EntityGraph(attributePaths = {"agencyTopics", "agencyTopics.dpp", "agencyTopics.imprint"})
  List<Agency> findByConsultingTypeId(int consultingTypeId);

  Optional<Agency> findById(Long agencyIds);

  /** Serialize topic-replacing saves before reading their current department membership. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Agency a where a.id = :agencyId")
  Optional<Agency> findLockedById(@Param("agencyId") Long agencyId);

  List<Agency> findAllByDeleteDateNotNull();

  /** What the effective case sharing model of a centre is resolved from (#2056). */
  interface CaseSharingInput {
    Long getId();

    Long getTenantId();

    String getSettings();

    boolean isTeamAgency();
  }

  @Query("select a.id as id, a.tenantId as tenantId, a.settings as settings, "
      + "a.teamAgency as teamAgency from Agency a where a.deleteDate is null order by a.id")
  List<CaseSharingInput> findCaseSharingInputs();

  /** Recipients of a Träger's "all Beratungsstellen" forward (ORISO-AgencyService#303). */
  List<Agency> findByTenantIdAndDeleteDateNullOrderByIdAsc(Long tenantId);

  Agency save(Agency agency);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("UPDATE Agency a SET a.offline = :offline, a.updateDate = :updateDate "
      + "WHERE a.id = :agencyId")
  int updateOfflineStatus(
      @Param("agencyId") Long agencyId,
      @Param("offline") boolean offline,
      @Param("updateDate") java.time.LocalDateTime updateDate);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("UPDATE Agency a SET a.matrixUserId = :matrixUserId, a.matrixAccountProvisioned = true "
      + "WHERE a.id = :agencyId AND a.matrixUserId IS NULL AND a.matrixPassword IS NULL "
      + "AND a.matrixAccountProvisioned = false")
  int recordMatrixIdentity(
      @Param("agencyId") Long agencyId, @Param("matrixUserId") String matrixUserId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("UPDATE Agency a SET a.matrixUserId = :matrixUserId, a.matrixPassword = :matrixPassword, "
      + "a.matrixAccountProvisioned = true WHERE a.id = :agencyId")
  int updateMatrixCredentials(
      @Param("agencyId") Long agencyId,
      @Param("matrixUserId") String matrixUserId,
      @Param("matrixPassword") String matrixPassword);
}
