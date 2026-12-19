package de.caritas.cob.agencyservice.api.service;

import com.google.common.collect.Lists;
import de.caritas.cob.agencyservice.api.service.securityheader.SecurityHeaderSupplier;
import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.config.CacheManagerConfig;
import de.caritas.cob.agencyservice.config.apiclient.TopicServiceApiControllerFactory;
import de.caritas.cob.agencyservice.topicservice.generated.web.TopicControllerApi;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TenantTopicDTO;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TenantTopicsDTO;
import de.caritas.cob.agencyservice.topicservice.generated.web.model.TopicDTO;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Slf4j
public class TopicService {

  private static final int CATALOGUE_BATCH_SIZE = 100;

  private final @NonNull TopicServiceApiControllerFactory topicServiceApiControllerFactory;
  private final @NonNull SecurityHeaderSupplier securityHeaderSupplier;
  private final @NonNull TenantHeaderSupplier tenantHeaderSupplier;
  private final @NonNull AuthenticatedUser authenticatedUser;
  private final @NonNull CacheManager cacheManager;

  // Keep the five-field projection separate from complete GET /topic responses.
  private record CatalogueKey(Long tenantId, String languageOrder) {}
  private record Catalogue(List<TopicDTO> topics) {}

  /** Current and explicit tenant reads have separate entries per effective language order. */
  @Cacheable(cacheNames = CacheManagerConfig.TOPICS_CACHE, unless = "#result == null",
      key = "'current:' + T(de.caritas.cob.agencyservice.api.tenant.TenantContext).getCurrentTenant()"
          + " + ':' + #root.target.languages()")
  public List<TopicDTO> getAllTopics() {
    var headers = new HttpHeaders();
    tenantHeaderSupplier.addTenantHeader(headers);
    return readCatalogue(headers);
  }

  /** Topics of a given tenant, not the caller's: the platform admin sees every tenant. */
  @Cacheable(cacheNames = CacheManagerConfig.TOPICS_CACHE, unless = "#result == null",
      key = "'tenant:' + #tenantId + ':' + #root.target.languages()")
  public List<TopicDTO> getAllTopicsOfTenant(Long tenantId) {
    var headers = new HttpHeaders();
    if (tenantId != null) {
      headers.add("tenantId", tenantId.toString());
    }
    return readCatalogue(headers);
  }

  private List<TopicDTO> readCatalogue(HttpHeaders headers) {
    // The owner signals an empty catalogue with 204. A 200 without its array stays uncached.
    var response = client(headers).getAllTopicsWithHttpInfo();
    if (response.getStatusCode().equals(HttpStatus.NO_CONTENT)) {
      return List.of();
    }
    return response.getBody() == null ? null : validatedCatalogue(response.getBody());
  }

  /**
   * Validate before Spring can cache an ambiguous catalogue. Legacy status and the description are
   * optional: a topic without a description is still a valid, nameable topic.
   */
  private List<TopicDTO> validatedCatalogue(List<TopicDTO> topics) {
    Set<Long> seen = new HashSet<>();
    for (var topic : topics) {
      if (topic == null || topic.getId() == null || !seen.add(topic.getId())
          || topic.getName() == null) {
        throw new IllegalStateException("Topic owner returned an incomplete or duplicate topic");
      }
    }
    return List.copyOf(topics);
  }

  /**
   * Batch platform searches only. Entries absent from the returned map require a legacy GET /topic
   * read. When {@code required}, only an unsupported route permits that fallback after an attempted
   * batch and any other failure fails the caller. Otherwise (display enrichment) a failed batch only
   * affects its own tenants and the remaining batches still resolve: an invalid or unreadable batch
   * leaves them absent for a per-tenant read, a denied or failed one leaves them without topics,
   * and an unreachable owner ends the batching for every remaining tenant.
   */
  public Map<Long, List<TopicDTO>> searchCatalogues(Set<Long> tenantIds, boolean required) {
    if (!topicServiceApiControllerFactory.usesScopedEndpoint()
        || !Long.valueOf(0L).equals(TenantContext.getCurrentTenant())
        || !authenticatedUser.isPlatformAdmin() || authenticatedUser.isTechnicalUser()) {
      return Map.of();
    }
    var cache = cacheManager.getCache(CacheManagerConfig.TOPICS_CACHE);
    String languageOrder = languages();
    var results = new HashMap<Long, List<TopicDTO>>();
    var missing = new ArrayList<Long>();
    var ids = tenantIds.stream().filter(id -> id != null && id > 0).sorted().toList();
    for (Long id : ids) {
      Catalogue cached = cache.get(new CatalogueKey(id, languageOrder), Catalogue.class);
      if (cached == null) {
        missing.add(id);
      } else {
        results.put(id, cached.topics());
      }
    }
    if (ids.size() < 2) {
      return results;
    }
    var batches = Lists.partition(missing, CATALOGUE_BATCH_SIZE);
    for (int index = 0; index < batches.size(); index++) {
      var batch = batches.get(index);
      Map<Long, List<TopicDTO>> catalogues;
      try {
        var headers = new HttpHeaders();
        tenantHeaderSupplier.addTenantHeader(headers);
        catalogues = validatedBatch(batch, client(headers).getTopicsByTenantIds(batch));
      } catch (RuntimeException failure) {
        if (isUnsupportedRoute(failure)) {
          break;
        }
        if (required) {
          throw failure;
        }
        // Count and type only: the exception message may echo the owner's response body.
        log.warn("Could not load a batch of {} topic catalogues ({})", batch.size(),
            failure.getClass().getSimpleName());
        if (isOwnerUnreachable(failure)) {
          // Later batches would wait for the same outage. Not cached.
          batches.subList(index, batches.size())
              .forEach(skipped -> skipped.forEach(id -> results.put(id, List.of())));
          break;
        }
        if (statusOf(failure) != null) {
          // Denied or failed: per-tenant reads would fail the same way. Not cached.
          batch.forEach(id -> results.put(id, List.of()));
        }
        continue;
      }
      catalogues.forEach((id, topics) ->
          cache.put(new CatalogueKey(id, languageOrder), new Catalogue(topics)));
      results.putAll(catalogues);
    }
    return results;
  }

  private static boolean isUnsupportedRoute(RuntimeException failure) {
    HttpStatusCode status = statusOf(failure);
    return status != null
        && (status.equals(HttpStatus.NOT_FOUND) || status.equals(HttpStatus.METHOD_NOT_ALLOWED));
  }

  /**
   * The owner cannot answer at all right now, so reads for other tenants would fail too. A plain 500
   * may come from one tenant's data and does not count.
   */
  public static boolean isOwnerUnreachable(RuntimeException failure) {
    HttpStatusCode status = statusOf(failure);
    return failure instanceof ResourceAccessException || status != null
        && (status.value() == 502 || status.value() == 503 || status.value() == 504);
  }

  private static HttpStatusCode statusOf(RuntimeException failure) {
    if (failure instanceof ResponseStatusException response) {
      return response.getStatusCode();
    }
    if (failure instanceof RestClientResponseException response) {
      return response.getStatusCode();
    }
    return null;
  }

  private Map<Long, List<TopicDTO>> validatedBatch(List<Long> batch, List<TenantTopicsDTO> response) {
    if (response == null || response.size() != batch.size()) {
      throw new IllegalStateException("Topic owner returned an incomplete batch");
    }
    var pendingTenants = new HashSet<>(batch);
    var result = new HashMap<Long, List<TopicDTO>>();
    for (var row : response) {
      if (row == null || !pendingTenants.remove(row.getTenantId()) || row.getTopics() == null) {
        throw new IllegalStateException("Topic owner returned an invalid tenant catalogue");
      }
      result.put(row.getTenantId(), validatedTopics(row.getTopics()));
    }
    return result;
  }

  private List<TopicDTO> validatedTopics(List<TenantTopicDTO> topics) {
    var result = new ArrayList<TopicDTO>(topics.size());
    for (var topic : topics) {
      if (topic == null || topic.getStatus() == null) {
        throw new IllegalStateException("Topic owner returned an incomplete projection");
      }
      result.add(new TopicDTO().id(topic.getId()).name(topic.getName()).status(topic.getStatus())
          .description(topic.getDescription()).internalIdentifier(topic.getInternalIdentifier()));
    }
    return validatedCatalogue(result);
  }

  private TopicControllerApi client(HttpHeaders headers) {
    TopicControllerApi controllerApi = topicServiceApiControllerFactory.createControllerApi();
    headers.setBearerAuth(authenticatedUser.getAccessToken());
    headers.set(HttpHeaders.ACCEPT_LANGUAGE, languages());
    headers.forEach(
        (key, value) -> controllerApi.getApiClient().addDefaultHeader(key, value.iterator().next()));
    return controllerApi;
  }

  /** Match the topic owner's cookie, header and German fallback order without forwarding cookies. */
  public String languages() {
    Set<String> preferences = new LinkedHashSet<>();
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
      var request = attributes.getRequest();
      if (request.getCookies() != null) {
        for (var cookie : request.getCookies()) {
          if ("lang".equals(cookie.getName()) && cookie.getValue() != null
              && cookie.getValue().matches("[a-zA-Z]{2,8}")) {
            preferences.add(cookie.getValue().toLowerCase(Locale.ROOT));
            break;
          }
        }
      }
      var header = request.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
      if (header != null && !header.isBlank()) {
        try {
          Locale.LanguageRange.parse(header).stream()
              .filter(range -> range.getWeight() > 0)
              .map(range -> range.getRange().split("-", 2)[0])
              .filter(language -> !"*".equals(language))
              .forEach(preferences::add);
        } catch (IllegalArgumentException malformedHeader) {
          // A malformed browser preference cannot override a valid cookie or the default.
        }
      }
    }
    preferences.add("de");
    return String.join(",", preferences);
  }

}
