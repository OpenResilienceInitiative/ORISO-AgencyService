package de.caritas.cob.agencyservice.api.repository.agency;

import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.repository.agencytopic.PublicationStatus;
import de.caritas.cob.agencyservice.api.repository.legaltext.LegalText;
import de.caritas.cob.agencyservice.api.service.legal.AgencyLegalPublicationGate;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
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

  interface AvailableTopic {
    Long getTenantId();

    Long getTopicId();

    String getAgencyDpp();

    String getAgencyConsent();

    String getAgencyImprint();

    String getTopicDpp();

    String getTopicDppStatus();

    String getTopicConsent();

    String getTopicImprint();

    String getTopicImprintStatus();

    Long getSharedDppId();

    String getSharedDpp();

    String getSharedDppStatus();

    String getSharedConsent();

    Long getSharedImprintId();

    String getSharedImprint();

    String getSharedImprintStatus();

    /** Whether the centre published its own three legal texts for the topic (Frontend#3068). */
    default boolean isLegallyReleased() {
      return AgencyLegalPublicationGate.isReleased(AgencyTopic.builder()
          .topicId(getTopicId())
          .agency(Agency.builder().name("").consultingTypeId(0).contentDpp(getAgencyDpp())
              .consentText(getAgencyConsent()).contentImprint(getAgencyImprint()).build())
          .contentDpp(getTopicDpp()).consentText(getTopicConsent())
          .publicationStatus(statusOf(getTopicDppStatus()))
          .contentImprint(getTopicImprint())
          .publicationStatusImprint(statusOf(getTopicImprintStatus()))
          .dpp(getSharedDppId() == null ? null : LegalText.builder().content(getSharedDpp())
              .consentText(getSharedConsent())
              .publicationStatus(statusOf(getSharedDppStatus())).build())
          .imprint(getSharedImprintId() == null ? null : LegalText.builder()
              .content(getSharedImprint())
              .publicationStatus(statusOf(getSharedImprintStatus())).build())
          .build());
    }

    private static PublicationStatus statusOf(String status) {
      return status == null ? PublicationStatus.DRAFT : PublicationStatus.valueOf(status);
    }
  }

  /**
   * Topics of the online, non-deleted agencies the current tenant may see, with what {@link
   * AvailableTopic#isLegallyReleased()} needs. A long text certainly has wording, so a marker stands
   * in for it: the list must not load every centre's full documents.
   */
  @Query("select a.tenantId as tenantId, t.topicId as topicId, "
      + "case when length(a.contentDpp) > 1000 then 'long' else a.contentDpp end as agencyDpp, "
      + "case when length(a.consentText) > 1000 then 'long' else a.consentText end as agencyConsent, "
      + "case when length(a.contentImprint) > 1000 then 'long' else a.contentImprint end as agencyImprint, "
      + "case when length(t.contentDpp) > 1000 then 'long' else t.contentDpp end as topicDpp, "
      + "cast(t.publicationStatus as string) as topicDppStatus, "
      + "case when length(t.consentText) > 1000 then 'long' else t.consentText end as topicConsent, "
      + "case when length(t.contentImprint) > 1000 then 'long' else t.contentImprint end as topicImprint, "
      + "cast(t.publicationStatusImprint as string) as topicImprintStatus, d.id as sharedDppId, "
      + "case when length(d.content) > 1000 then 'long' else d.content end as sharedDpp, "
      + "cast(d.publicationStatus as string) as sharedDppStatus, "
      + "case when length(d.consentText) > 1000 then 'long' else d.consentText end as sharedConsent, "
      + "i.id as sharedImprintId, "
      + "case when length(i.content) > 1000 then 'long' else i.content end as sharedImprint, "
      + "cast(i.publicationStatus as string) as sharedImprintStatus "
      + "from Agency a join a.agencyTopics t left join t.dpp d left join t.imprint i "
      + "where a.offline = false and a.deleteDate is null")
  List<AvailableTopic> findAvailableAgencyTopics();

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
