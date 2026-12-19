package de.caritas.cob.agencyservice.api.admin.service.agency;

import com.google.common.collect.Maps;
import de.caritas.cob.agencyservice.api.model.TopicDTO;
import de.caritas.cob.agencyservice.api.repository.agency.Agency;
import de.caritas.cob.agencyservice.api.repository.agencytopic.AgencyTopic;
import de.caritas.cob.agencyservice.api.service.TopicService;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class AgencyTopicEnrichmentService {

  private final @NonNull TopicService topicService;

  @Value("${multitenancy.enabled:false}")
  private boolean multitenancy;

  @Value("${feature.multitenancy.with.single.domain.enabled:false}")
  private boolean singleDomain;

  /** Topics are per tenant: resolve them in the agency's tenant, not the caller's. */
  public Agency enrichAgencyWithTopics(Agency agency) {
    log.debug("Enriching agency with topics");
    var availableTopics = toTopicMap(topicsOfTenant(agency.getTenantId()));
    enrichAgency(agency, availableTopics);
    return agency;
  }

  /**
   * Display enrichment is optional. A failed catalogue only costs the topics of its own tenants;
   * the other agencies on the page keep theirs.
   */
  public void enrichAgenciesWithTopics(List<Agency> agencies) {
    var linked = agencies.stream()
        .filter(agency -> agency.getAgencyTopics() != null && !agency.getAgencyTopics().isEmpty())
        .map(Agency::getTenantId).collect(Collectors.toSet());
    Map<Long, List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>> topics;
    try {
      topics = catalogues(linked, false);
    } catch (RuntimeException exception) {
      log.warn("Could not load topic catalogues ({})", exception.getClass().getSimpleName());
      return;
    }
    enrichAgenciesWithResolvedTopics(agencies, topics);
  }

  Map<Long, List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>>
      catalogues(Set<Long> tenantIds, boolean required) {
    Map<Long, List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>>
        result = new HashMap<>();
    if (tenantIds.isEmpty()) {
      return result;
    }
    if (!multitenancy || singleDomain) {
      var shared = required ? topicsOfTenantForSearch(null) : topicsOfTenant(null);
      tenantIds.forEach(id -> result.put(id, shared));
      return result;
    }
    result.putAll(topicService.searchCatalogues(tenantIds, required));
    var missing = tenantIds.stream().filter(id -> !result.containsKey(id))
        .sorted(Comparator.nullsFirst(Long::compareTo)).toList();
    if (required) {
      missing.forEach(id -> result.put(id, topicsOfTenantForSearch(id)));
      return result;
    }
    readPerTenant(missing, result);
    return result;
  }

  /**
   * Best-effort per-tenant fallback. An invalid catalogue only empties its own tenant. The first
   * transport or access failure means the owner is unavailable: the remaining tenants stay empty
   * instead of each waiting for the same failure.
   */
  private void readPerTenant(List<Long> tenantIds,
      Map<Long, List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>>
          result) {
    boolean ownerUnavailable = false;
    for (int index = 0; index < tenantIds.size(); index++) {
      Long id = tenantIds.get(index);
      List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO> topics =
          List.of();
      if (!ownerUnavailable) {
        try {
          topics = topicsOfTenantForSearch(id);
        } catch (IllegalStateException invalid) {
          log.warn("Could not use the topics of tenant {} ({})", id,
              invalid.getClass().getSimpleName());
        } catch (RuntimeException failure) {
          log.warn("Could not load the topics of tenant {} ({}); skipping {} more tenants", id,
              failure.getClass().getSimpleName(), tenantIds.size() - index - 1);
          ownerUnavailable = true;
        }
      }
      result.put(id, topics);
    }
  }

  /** Best effort: an unreachable ConsultingTypeService yields no topics instead of failing. */
  public List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>
      topicsOfTenant(Long tenantId) {
    try {
      return topicsOfTenantForSearch(tenantId);
    } catch (RuntimeException exception) {
      log.warn("Could not load the topics of tenant {} ({})", tenantId,
          exception.getClass().getSimpleName());
      return List.of();
    }
  }

  /** Required filtering metadata: transport failures must fail the entire search. */
  public List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>
      topicsOfTenantForSearch(Long tenantId) {
    // Helm disables multitenancy for ConsultingTypeService in single-domain mode.
    var topics = !multitenancy || singleDomain || tenantId == null
        || tenantId.equals(TenantContext.getCurrentTenant())
        ? topicService.getAllTopics() : topicService.getAllTopicsOfTenant(tenantId);
    if (topics == null) {
      throw new IllegalStateException("Topic owner returned no response");
    }
    return topics;
  }

  /** Reuses the same complete catalog that determined matching before paging. */
  public void enrichAgenciesWithResolvedTopics(List<Agency> agencies,
      Map<Long, List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO>> topics) {
    Map<Long, Map<Long, TopicDTO>> available = new HashMap<>();
    agencies.forEach(agency -> enrichAgency(agency, available.computeIfAbsent(
        agency.getTenantId(), tenantId -> toTopicMap(topics.get(tenantId)))));
  }

  private void enrichAgency(Agency agency, Map<Long, TopicDTO> availableTopics) {
    var agencyTopics = agency.getAgencyTopics();
    if (agencyTopics == null) {
      return;
    }
    log.debug("Enriching agency with {} with information about the topics", agency.getId());
    log.debug("Available topics list has size: {} ", availableTopics.size());
    for (AgencyTopic agencyTopic : agencyTopics) {
      enrichSingleAgencyTopic(availableTopics, agencyTopic);
    }
  }

  private Map<Long, TopicDTO> toTopicMap(
      List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO> allTopics) {
    return isEmptyOrNull(allTopics) ? Maps.newHashMap() : getAvailableTopicsMap(allTopics);
  }

  private void enrichSingleAgencyTopic(Map<Long, TopicDTO> availableTopics,
      AgencyTopic agencyTopic) {
    var topicData = availableTopics.get(agencyTopic.getTopicId());
    if (topicData != null) {
      log.debug("Enriching agency with {} with topicData {}", agencyTopic.getAgency(), topicData);
      agencyTopic.setTopicData(topicData);
    } else {
      log.warn("Did not find matching topic for id: {} in the available topic list",
          agencyTopic.getTopicId());
    }
  }

  private Map<Long, TopicDTO> getAvailableTopicsMap(
      List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO> allTopics) {
    return allTopics.stream()
        .collect(Collectors.toMap(
            de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO::getId,
            this::convertToAgencyServiceTopicViewDTO,
            (first, duplicate) -> first));
  }

  private boolean isEmptyOrNull(
      List<de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO> allTopics) {
    return allTopics == null || allTopics.isEmpty();
  }

  private TopicDTO convertToAgencyServiceTopicViewDTO(
      de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO source) {
    return new TopicDTO().id(source.getId())
        .name(source.getName())
        .description(source.getDescription())
        .internalIdentifier(source.getInternalIdentifier())
        .status(source.getStatus());
  }
}
