package de.caritas.cob.agencyservice.config;

import de.caritas.cob.agencyservice.api.authorization.Authority;
import de.caritas.cob.agencyservice.api.authorization.Authority.AuthorityValue;
import de.caritas.cob.agencyservice.config.security.AuthorisationService;
import de.caritas.cob.agencyservice.config.security.JwtAuthConverter;
import de.caritas.cob.agencyservice.config.security.JwtAuthConverterProperties;
import de.caritas.cob.agencyservice.config.security.TechnicalServiceIdentity;
import de.caritas.cob.agencyservice.filter.HttpTenantFilter;
import de.caritas.cob.agencyservice.filter.StatelessCsrfFilter;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.access.expression.WebExpressionAuthorizationManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Provides the Keycloak/Spring Security configuration.
 */
@Configuration
@EnableMethodSecurity(
    prePostEnabled = true)
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

  @Value("${springfox.docuPath}")
  private String documentationPath;

  @Autowired
  AuthorisationService authorisationService;
  @Autowired
  private de.caritas.cob.agencyservice.config.security.TaskServiceIdentity taskServiceIdentity;
  @Autowired
  JwtAuthConverterProperties jwtAuthConverterProperties;

  @Autowired
  TechnicalServiceIdentity technicalServiceIdentity;


  @Value("${csrf.cookie.property}")
  private String csrfCookieProperty;

  @Value("${csrf.header.property}")
  private String csrfHeaderProperty;

  @Autowired
  private Environment environment;

  @Autowired(required = false)
  @Nullable
  private HttpTenantFilter httpTenantFilter;

  @Value("${multitenancy.enabled}")
  private boolean multitenancy;

  /**
   * Configure spring security filter chain: disable default Spring Boot CSRF token behavior and add
   * custom {@link StatelessCsrfFilter}, set all sessions to be fully stateless, define necessary
   * Keycloak roles for specific REST API paths
   */
  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {

    String[] documentation = {
        documentationPath, documentationPath + "/**", "/v2/api-docs", "/configuration/ui",
        "/swagger-resources/**", "/configuration/security", "/swagger-ui.html", "/swagger-ui/**",
        "/webjars/**", "/v3/api-docs", "/v3/api-docs/**"
    };

    var httpSecurity = http.csrf(csrf -> csrf.disable())
        // Keycloak owns sign-out. The default LogoutFilter redirects before the deny-all rule.
        .logout(logout -> logout.disable())
        .addFilterBefore(new StatelessCsrfFilter(csrfCookieProperty, csrfHeaderProperty),
            CsrfFilter.class);

    if (multitenancy) {
      httpSecurity = httpSecurity
          .addFilterAfter(httpTenantFilter, BearerTokenAuthenticationFilter.class);
    }

    httpSecurity
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
            .requestMatchers(HttpMethod.HEAD, "/actuator/health", "/actuator/health/**").permitAll()
            // Match before the public agency routes. Documentation is read-only.
            .requestMatchers(HttpMethod.GET, documentation).hasAuthority(AuthorityValue.AGENCY_ADMIN)
            .requestMatchers(HttpMethod.HEAD, documentation).hasAuthority(AuthorityValue.AGENCY_ADMIN)
            .requestMatchers(documentation).denyAll()
            // Allow public topics without auth
            .requestMatchers(HttpMethod.OPTIONS, "/service/topic/public", "/service/topic/public/**").permitAll()
            .requestMatchers(HttpMethod.GET, "/service/topic/public", "/service/topic/public/**").permitAll()
            .requestMatchers(HttpMethod.OPTIONS, "/topic/public", "/topic/public/**").permitAll()
            .requestMatchers(HttpMethod.GET, "/topic/public", "/topic/public/**").permitAll()
            .requestMatchers("/agencies").permitAll()
            .requestMatchers(HttpMethod.GET, "/agencyadmin/agencies", "/agencyadmin/agencies/")
            .hasAuthority(AuthorityValue.SEARCH_AGENCIES)
            // ORISO-Frontend#2494: the case sharing change log mirrors the agency search above, same
            // authority; the query reuses the search's tenant and restricted-admin scope.
            .requestMatchers(HttpMethod.GET, "/agencyadmin/agencies/case-sharing-changes",
                "/agencyadmin/agencies/case-sharing-changes/")
            .hasAuthority(AuthorityValue.SEARCH_AGENCIES)
            // Both variants are required: Spring Boot 4 defaults setUseTrailingSlashMatch(false),
            // and the later "/agencies/**" permitAll would otherwise let "/agencies/by-tenant/"
            // through anonymously — bypassing SEARCH_AGENCIES_WITHIN_TENANT.
            .requestMatchers("/agencies/by-tenant", "/agencies/by-tenant/")
            .hasAuthority(AuthorityValue.SEARCH_AGENCIES_WITHIN_TENANT)
            .requestMatchers("/agencyadmin/agencies/tenant/*", "/agencyadmin/agencies/tenant/*/")
            .access(new WebExpressionAuthorizationManager("hasAuthority('"
                + AuthorityValue.AGENCY_ADMIN + "') and hasAuthority('"
                + AuthorityValue.TENANT_ADMIN + "')"))
            .requestMatchers("/agencyadmin/controls", "/agencyadmin/controls/")
            .hasAuthority(AuthorityValue.GET_ALL_AGENCIES)
            // Counsellor onboarding (ORISO-Admin#998): UserService creates the invitee's
            // Beratungsstelle server-to-server as the Keycloak technical user, because the
            // invitee has no account while the wizard runs. The HTTP layer only lets that
            // identity reach the endpoint - createAgency's own @PreAuthorize is what still
            // demands a reservedAgencyId, so the technical user can complete a creation an
            // agency admin authorised and start none of its own. Without this matcher the
            // blanket /agencyadmin/** rule below answers 403 before the method-level rule is
            // ever evaluated.
            .requestMatchers(HttpMethod.POST, "/agencyadmin/agencies", "/agencyadmin/agencies/")
            .access(legacyOrTask("CONFIG_WIZARD", AuthorityValue.AGENCY_ADMIN, AuthorityValue.RESTRICTED_AGENCY_ADMIN, AuthorityValue.TECHNICAL_USER))
            // UserService releases reservations of revoked/expired invites from a scheduler as
            // the technical user (ORISO-Helm#367). The method then limits that identity to
            // reservations that were never consumed.
            .requestMatchers(HttpMethod.DELETE, "/agencyadmin/agencyids/reservations/*",
                "/agencyadmin/agencyids/reservations/*/")
            .access(legacyOrTask("INVITE_RESERVATIONS", AuthorityValue.AGENCY_ADMIN, AuthorityValue.RESTRICTED_AGENCY_ADMIN, AuthorityValue.TECHNICAL_USER))
            // UserService re-checks an invite's agency when the anonymous invitee accepts
            // (ORISO-Admin#1026); only this view carries the delete date. One agency by ID, no
            // search and no sub-resources.
            .requestMatchers(HttpMethod.GET, "/agencyadmin/agencies/{agencyId:\\d+}",
                "/agencyadmin/agencies/{agencyId:\\d+}/")
            .access(legacyOrTask("CONFIG_WIZARD", AuthorityValue.AGENCY_ADMIN, AuthorityValue.RESTRICTED_AGENCY_ADMIN, AuthorityValue.TECHNICAL_USER))
                        .requestMatchers(HttpMethod.GET, "/agencyadmin/agencyids/*/availability")
            .access(legacyOrTask("INVITE_RESERVATIONS", AuthorityValue.AGENCY_ADMIN))
            .requestMatchers(HttpMethod.POST, "/agencyadmin/agencyids/reservations")
            .access(legacyOrTask("INVITE_RESERVATIONS", AuthorityValue.AGENCY_ADMIN))
            .requestMatchers("/agencyadmin", "/agencyadmin/", "/agencyadmin/**")
            .hasAnyAuthority(AuthorityValue.AGENCY_ADMIN, AuthorityValue.RESTRICTED_AGENCY_ADMIN)
            // /agencies/topics enriches via an authenticated ConsultingTypeService call and is
            // only used by logged-in clients; anonymous access must 401 here instead of NPE-500ing
            // in the request-scoped AuthenticatedUser bean.
            .requestMatchers("/agencies/topics", "/agencies/topics/").authenticated()
            // Topic ids offered in registration (ORISO-Frontend#2926): public, read before login.
            .requestMatchers(HttpMethod.GET, "/agencies/topics/available").permitAll()
            // Statistics names (ORISO-UserService#1666): must be authenticated before the
            // "/agencies/**" permitAll below; the method rule decides reader vs. platform admin.
            .requestMatchers("/agencies/statistics/names", "/agencies/statistics/names/")
            .authenticated()
            .requestMatchers("/agencies/**").permitAll()
            .requestMatchers(HttpMethod.GET, "/internal/agencies/*/contact-details")
            .access(legacyOrTask("NOTIFICATION_DISPATCH", AuthorityValue.TECHNICAL_USER))
            .requestMatchers(HttpMethod.GET, "/internal/agencies/*/matrix-service-account")
            .access(legacyOrTask("MATRIX_AGENCY", AuthorityValue.TECHNICAL_USER))
            .requestMatchers(HttpMethod.POST, "/internal/agencies/*/matrix-service-account")
            .access(legacyOrTask("MATRIX_AGENCY_PROVISION", AuthorityValue.TECHNICAL_USER))
            .requestMatchers("/internal/agencies/**").hasAuthority(AuthorityValue.TECHNICAL_USER)
            // OBP 2.1 #130: UserService pulls finished agency purges into its deletion log. Only
            // the RUNTIME task actor (FIVE_ACTORS mode) may read or acknowledge; there is no
            // legacy technical-user fallback.
            .requestMatchers("/internal/deletion-audit-outbox",
                "/internal/deletion-audit-outbox/**")
            .access((authentication, context) ->
                new org.springframework.security.authorization.AuthorizationDecision(
                    taskServiceIdentity.allows(authentication.get(), "DELETION_AUDIT_READ")))
            .anyRequest().denyAll())
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(
            jwt -> jwt.jwtAuthenticationConverter(jwtAuthConverter())));
    return httpSecurity.build();
  }

  private org.springframework.security.authorization.AuthorizationManager<org.springframework.security.web.access.intercept.RequestAuthorizationContext> legacyOrTask(String task, String... authorities) {
    return (authentication, context) -> {
      var caller = authentication.get();
      boolean legacy = caller != null && caller.getAuthorities().stream()
          .anyMatch(granted -> java.util.Arrays.asList(authorities).contains(granted.getAuthority()));
      return new org.springframework.security.authorization.AuthorizationDecision(legacy || ("MATRIX_AGENCY_PROVISION".equals(task) ? taskServiceIdentity.allowsMatrixProvision(caller) : taskServiceIdentity.allows(caller, task)));
    };
  }

  @Bean
  public JwtAuthConverter jwtAuthConverter() {
    return new JwtAuthConverter(jwtAuthConverterProperties, authorisationService,
        technicalServiceIdentity, taskServiceIdentity);
  }



}
