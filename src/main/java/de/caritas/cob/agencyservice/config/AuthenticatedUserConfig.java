package de.caritas.cob.agencyservice.config;

import com.google.common.collect.Lists;
import de.caritas.cob.agencyservice.api.exception.KeycloakException;
import de.caritas.cob.agencyservice.api.util.ActorDisplayName;
import de.caritas.cob.agencyservice.api.util.AuthenticatedUser;
import de.caritas.cob.agencyservice.config.security.TechnicalServiceIdentity;
import de.caritas.cob.agencyservice.config.security.TaskServiceIdentity;
import org.apache.commons.codec.binary.Base32;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Configuration for the {@link AuthenticatedUser}.
 */
@Configuration
public class AuthenticatedUserConfig {
  private final TaskServiceIdentity taskIdentity;

  private final TechnicalServiceIdentity technicalServiceIdentity;

  public AuthenticatedUserConfig(TechnicalServiceIdentity technicalServiceIdentity, TaskServiceIdentity taskIdentity) {
    this.technicalServiceIdentity = technicalServiceIdentity;
    this.taskIdentity = taskIdentity;
  }

  private static final String CLAIM_NAME_USER_ID = "userId";
  private static final String CLAIM_NAME_SUBJECT = "sub";
  private static final String CLAIM_NAME_USERNAME = "username";
  private static final String CLAIM_NAME_TENANT_ID = "tenantId";

  /**
   * Returns the currently authenticated user.
   *
   * @return {@link AuthenticatedUser}
   */
  @Bean
  @Scope(scopeName = WebApplicationContext.SCOPE_REQUEST, proxyMode = ScopedProxyMode.TARGET_CLASS)
  public AuthenticatedUser getAuthenticatedUser() {

    JwtAuthenticationToken authenticationToken = (JwtAuthenticationToken) getRequest().getUserPrincipal();
    technicalServiceIdentity.requireValidIfTechnical(authenticationToken.getToken());

    Map<String, Object> claimMap = authenticationToken.getToken().getClaims();
    AuthenticatedUser authenticatedUser = new AuthenticatedUser();
    authenticatedUser.setAccessToken(authenticationToken.getToken().getTokenValue());
    if (taskIdentity.isTaskToken(authenticationToken.getToken())) {
      if (!taskIdentity.allowsAnyTask(authenticationToken)) {
        throw new KeycloakException("Task service identity does not match its binding");
      }
      authenticatedUser.setUserId(authenticationToken.getToken().getSubject());
      authenticatedUser.setUsername("service:" + authenticationToken.getToken().getClaimAsString("azp"));
      authenticatedUser.setTenantId(0L);
      authenticatedUser.setServiceAccount(true);
    } else if (technicalServiceIdentity.allows(authenticationToken.getToken())) {
      authenticatedUser.setUserId(authenticationToken.getToken().getSubject());
      // This is a service identifier, not a fallback for a missing human username.
      authenticatedUser.setUsername(authenticationToken.getToken().getClaimAsString("azp"));
      authenticatedUser.setTenantId(0L);
      authenticatedUser.setServiceAccount(true);
    } else {
      authenticatedUser.setUserId(resolveUserId(claimMap));
      authenticatedUser.setUsername(decodeUsername(getUserAttribute(claimMap, CLAIM_NAME_USERNAME)));
      authenticatedUser.setTenantId(getTenantId(claimMap));
      authenticatedUser.setDisplayName(
          ActorDisplayName.fromClaims(claimMap, authenticatedUser.getUsername()));
    }
    authenticatedUser.setRoles(extractRealmRoles(authenticationToken.getToken()).stream().collect(
        Collectors.toSet()));
    return authenticatedUser;

  }

  public Collection<String> extractRealmRoles(Jwt jwt) {
    if (taskIdentity.isTaskToken(jwt)) {
      return java.util.List.of();
    }
    Map<String, Object> realmAccess = (Map<String, Object>) jwt.getClaims().get("realm_access");
    if (realmAccess != null) {
      var roles = (List<String>) realmAccess.get("roles");
      if (roles != null) {
        return roles;
      }
    }
    return Lists.newArrayList();
  }

  private String decodeUsername(String username) {
    if (!username.startsWith("enc.")) {
      return username;
    }
    return new String(new Base32().decode(
        username.substring(4).toUpperCase(Locale.ROOT).replace(".", "=")),
        StandardCharsets.UTF_8);
  }

  private String getUserAttribute(Map<String, Object> claimMap, String claimValue) {
    if (!claimMap.containsKey(claimValue)) {
      throw new KeycloakException("Keycloak user attribute '" + claimValue + "' not found.");
    }
    return claimMap.get(claimValue).toString();
  }

  /**
   * The domain user id comes from the custom {@code userId} claim. That claim is only present
   * while the Keycloak user still carries the {@code userId} attribute, and a profile update that
   * replaced the attribute map (UserService) has been observed to drop it. For every account the
   * UserService creates, the domain id IS the Keycloak id, so the token subject is an exact
   * substitute — fall back to it instead of answering 403 to an admin whose claim went missing.
   */
  private String resolveUserId(Map<String, Object> claimMap) {
    var claimed = getOptionalUserAttribute(claimMap, CLAIM_NAME_USER_ID);
    if (claimed != null && !claimed.isBlank()) {
      return claimed;
    }
    return getOptionalUserAttribute(claimMap, CLAIM_NAME_SUBJECT);
  }

  private String getOptionalUserAttribute(Map<String, Object> claimMap, String claimValue) {
    Object value = claimMap.get(claimValue);
    return value == null ? null : value.toString();
  }

  private Long getTenantId(Map<String, Object> claimMap) {
    Object value = claimMap.get(CLAIM_NAME_TENANT_ID);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    if (value instanceof String stringValue) {
      try {
        return Long.parseLong(stringValue);
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }

  private HttpServletRequest getRequest() {
    return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
        .getRequest();
  }
}
