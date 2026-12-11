package de.caritas.cob.agencyservice.api.util;

import com.fasterxml.jackson.annotation.JsonIgnore;
import de.caritas.cob.agencyservice.api.authorization.Authority;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import lombok.Setter;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

import static java.util.Objects.nonNull;

/**
 * Representation of the via Keyclcoak authentificated user
 */
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
public class AuthenticatedUser {

  private String userId;

  @NonNull
  private String username;

  @NonNull
  private String accessToken;

  private Set<String> roles;

  private Long tenantId;

  /**
   * The person's display name from the Keycloak profile claims, for audit logs (ORISO-Admin#1368).
   * Null for technical principals and whenever no name is known; never the login or an e-mail
   * address, see {@link ActorDisplayName}.
   */
  private String displayName;

  /** True for technical and task service identities, i.e. not a person (ORISO-Admin#1368). */
  private boolean serviceAccount;

  @JsonIgnore
  public boolean isRestrictedAgencyAdmin() {
    return nonNull(roles) && roles.contains(Authority.RESTRICTED_AGENCY_ADMIN.getRoleName());
  }

  @JsonIgnore
  public boolean isAgencyAdmin() {
    return nonNull(roles) && roles.contains(Authority.AGENCY_ADMIN.getRoleName());
  }

  @JsonIgnore
  public boolean isTenantSuperAdmin() {
    return nonNull(roles) && roles.contains(Authority.TENANT_ADMIN.getRoleName());
  }

  @JsonIgnore
  public boolean hasRestrictedAgencyPriviliges() {
    return isRestrictedAgencyAdmin() && !isAgencyAdmin();
  }

  /** Same definition as the UserService: tenant 0 alone is not enough to see every tenant. */
  @JsonIgnore
  public boolean isPlatformAdmin() {
    return Long.valueOf(0L).equals(tenantId) && isAgencyAdmin() && isTenantSuperAdmin();
  }

  @JsonIgnore
  public boolean isTechnicalUser() {
    return nonNull(roles) && roles.contains(Authority.TECHNICAL_USER.getRoleName());
  }

  /**
   * Returns the domain user id for operations scoped to a concrete agency administrator.
   * Platform and tenant administrators are not guaranteed to have this custom Keycloak claim.
   */
  @JsonIgnore
  public String requireUserId() {
    if (userId == null || userId.isBlank()) {
      throw new AccessDeniedException("Domain user id is required for this operation");
    }
    return userId;
  }


}
