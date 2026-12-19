package de.caritas.cob.agencyservice.api.admin.service.agency;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

@Builder
@Data
public class AgencyAdminSearch {

  private String keyword;
  private int pageNumber;
  private int pageSize;
  private String sortField;
  private boolean ascending;

  private boolean excludeDeleted;

  /** Requested tenant (Träger); null = every tenant in the caller's scope. */
  private Long tenantId;

  /** Resolved once before paging; reused by the result and count predicates. */
  @Builder.Default
  private List<TokenMatches> tokenMatches = List.of();

  /** Request-local permissions. Only the authenticated subject can populate this snapshot. */
  @Getter(AccessLevel.NONE)
  @EqualsAndHashCode.Exclude
  @ToString.Exclude
  private final Map<String, List<Long>> assignments = new HashMap<>();

  List<Long> assignedAgencies(String userId, Function<String, List<Long>> load) {
    return assignments.computeIfAbsent(userId, id -> List.copyOf(load.apply(id)));
  }

  public record TokenMatches(String token, Set<Long> tenantIds,
      Map<Long, Set<Long>> topicIdsByTenant) {
    public TokenMatches {
      tenantIds = Set.copyOf(tenantIds);
      // Single-tenant installations can have a null tenant ID.
      Map<Long, Set<Long>> copy = new HashMap<>();
      topicIdsByTenant.forEach((tenant, ids) -> copy.put(tenant, Set.copyOf(ids)));
      topicIdsByTenant = Collections.unmodifiableMap(copy);
    }
  }
}
