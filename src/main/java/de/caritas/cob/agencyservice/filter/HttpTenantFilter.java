package de.caritas.cob.agencyservice.filter;

import de.caritas.cob.agencyservice.api.tenant.TenantContext;
import de.caritas.cob.agencyservice.api.tenant.TenantResolverService;
import java.io.IOException;
import java.util.Set;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;


/**
 * Sets tenantId for current thread needed for tenant feature.
 */
@Component
@ConditionalOnExpression("${multitenancy.enabled:true}")
@RequiredArgsConstructor
public class HttpTenantFilter extends OncePerRequestFilter {

  private static final Set<String> GLOBAL_PATHS = Set.of(
      "/actuator/health", "/swagger-ui.html", "/favicon.ico");

  private final TenantResolverService tenantResolverService;

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    TenantContext.clear();
    try {
      if (!isGlobalPath(request)) {
        try {
          TenantContext.setCurrentTenant(tenantResolverService.resolve(request));
        } catch (AccessDeniedException denied) {
          response.setStatus(HttpServletResponse.SC_FORBIDDEN);
          return;
        }
      }
      filterChain.doFilter(request, response);
    } finally {
      TenantContext.clear();
    }
  }

  private static boolean isGlobalPath(HttpServletRequest request) {
    // A nested path or a similarly named route still needs a tenant.
    String path = request.getRequestURI();
    String context = request.getContextPath();
    if (context != null && !context.isEmpty()) {
      if (!path.startsWith(context + "/")) {
        return false;
      }
      path = path.substring(context.length());
    }
    return GLOBAL_PATHS.contains(path) || path.startsWith("/actuator/health/");
  }
}
