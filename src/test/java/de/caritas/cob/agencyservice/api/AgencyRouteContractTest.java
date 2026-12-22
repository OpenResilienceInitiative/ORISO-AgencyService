package de.caritas.cob.agencyservice.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.caritas.cob.agencyservice.AgencyServiceApplication;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencyAdminSearchService;
import de.caritas.cob.agencyservice.api.admin.service.agency.AgencySearchFilter;
import de.caritas.cob.agencyservice.api.model.Sort;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

@SpringBootTest(classes = AgencyServiceApplication.class)
@ActiveProfiles("testing")
@AutoConfigureTestDatabase
@AutoConfigureMockMvc
class AgencyRouteContractTest {
  private static final String SEARCH = "/agencyadmin/agencies";
  private static final Set<String> VERBS =
      Set.of("get", "post", "put", "patch", "delete", "head", "options", "trace");

  // Only service-to-service endpoints and operational metadata live outside the consumer APIs.
  private static final Set<String> EXCEPTIONS = Set.of(
      "POST /internal/agencies/match",
      "GET /internal/agencies/{agencyId}/contact-details",
      "GET /internal/agencies/{agencyId}/matrix-service-account",
      "POST /internal/agencies/{agencyId}/matrix-service-account",
      "GET /internal/deletion-audit-outbox",
      "POST /internal/deletion-audit-outbox/acknowledgements",
      "GET /version", "GET /version/info");

  @Value("${springfox.docuPath}") String docPath;
  @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;
  @Autowired MockMvc mvc;
  @MockitoBean JwtDecoder decoder;
  @MockitoBean AgencyAdminSearchService search;
  @Value("${csrf.header.property}") String csrfHeader;
  @Value("${csrf.cookie.property}") String csrfCookie;

  @ParameterizedTest
  @CsvSource({"GET, false, 401", "POST, false, 401", "GET, true, 403", "POST, true, 403"})
  void statelessServiceDeniesLogoutWithoutRedirecting(String verb, boolean authenticated,
      int expected) throws Exception {
    // A valid CSRF pair lets even an anonymous POST reach the route authorization rule.
    var call = request(HttpMethod.valueOf(verb), "/logout")
        .cookie(new Cookie(csrfCookie, "test")).header(csrfHeader, "test");
    if (authenticated) {
      when(decoder.decode(anyString())).thenReturn(token("agency-admin"));
      call.header("Authorization", "Bearer test-token");
    }

    mvc.perform(call).andExpect(status().is(expected)).andExpect(header().doesNotExist("Location"));
  }

  @Test
  void documentationIsReadOnlyAndRequiresAgencyAdministration() throws Exception {
    mvc.perform(get(docPath)).andExpect(status().isUnauthorized());
    when(decoder.decode("ordinary")).thenReturn(token("user"));
    when(decoder.decode("operator")).thenReturn(token("agency-admin"));
    mvc.perform(get(docPath).header("Authorization", "Bearer ordinary"))
        .andExpect(status().isForbidden());
    mvc.perform(get(docPath).header("Authorization", "Bearer operator"))
        .andExpect(status().is3xxRedirection());
    mvc.perform(request(HttpMethod.POST, docPath).header("Authorization", "Bearer operator"))
        .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Location"));
  }

  @Test
  void documentationAssetsAndSpecificationsRequireAdministration() throws Exception {
    when(decoder.decode("ordinary")).thenReturn(token("user"));
    when(decoder.decode("operator")).thenReturn(token("agency-admin"));
    var asset = docPath + "/oriso-docs-contract.txt";
    for (var path : List.of(asset, docPath + "/swagger-ui.html", "/v2/api-docs", "/v3/api-docs")) {
      mvc.perform(get(path)).andExpect(status().isUnauthorized());
      mvc.perform(get(path).header("Authorization", "Bearer ordinary"))
          .andExpect(status().isForbidden());
    }
    mvc.perform(get(asset).header("Authorization", "Bearer operator"))
        .andExpect(status().isOk())
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
            .string("documentation test asset"));
  }

  @Test
  void registeredOperationsAndProviderContractsAgreeInBothDirections() throws IOException {
    var registered = new TreeSet<String>();
    mappings.getHandlerMethods().forEach((mapping, handler) -> {
      if (handler.getBeanType().getPackageName().startsWith("de.caritas.cob.agencyservice.")) {
        var methods = mapping.getMethodsCondition().getMethods();
        for (String path : mapping.getPatternValues()) {
          if (methods.isEmpty()) {
            registered.add("* " + path);
          }
          methods.forEach(method -> registered.add(method + " " + path));
        }
      }
    });

    var expected = new TreeSet<>(EXCEPTIONS);
    expected.add("GET " + docPath);
    for (String spec : List.of("agencyservice.yaml", "agencyadminservice.yaml")) {
      paths(spec).forEach((path, operations) -> operations.keySet().stream()
          .filter(VERBS::contains)
          .forEach(verb -> expected.add(verb.toUpperCase(Locale.ROOT) + " " + path)));
    }
    assertThat(registered).containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  @SuppressWarnings("unchecked")
  void searchDocumentsTheEnforcedLimitForClients() throws IOException {
    var searchGet = (Map<String, Object>) paths("agencyadminservice.yaml").get(SEARCH).get("get");
    var parameters = (List<Map<String, Object>>) searchGet.get("parameters");
    var perPage = parameters.stream().filter(p -> "perPage".equals(p.get("name")))
        .findFirst().orElseThrow();
    var schema = (Map<String, Object>) perPage.get("schema");
    assertThat(schema.getOrDefault("maximum", schema.get("x-server-maximum"))).isEqualTo(10000);
  }

  @Test
  void adminSearchBoundsThePageSizeWhileAllowingExistingAgencyPickers() throws Exception {
    when(decoder.decode(anyString())).thenReturn(token("agency-admin"));
    mvc.perform(get(SEARCH).param("page", "1").param("perPage", "10001")
            .header("Authorization", "Bearer test-token"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(search);
    mvc.perform(get(SEARCH).param("page", "1").param("perPage", "10000")
            .header("Authorization", "Bearer test-token"))
        .andExpect(status().isOk());
  }

  @Test
  void pageSizeValidationNeverBypassesAuthenticationOrRoleChecks() throws Exception {
    mvc.perform(get(SEARCH).param("page", "1").param("perPage", "10001"))
        .andExpect(status().isUnauthorized());
    when(decoder.decode(anyString())).thenReturn(token("user"));
    mvc.perform(get(SEARCH).param("page", "1").param("perPage", "10001")
            .header("Authorization", "Bearer test-token"))
        .andExpect(status().isForbidden());
    verifyNoInteractions(search);
  }

  @Test
  void pagedAgencyClientCanRequestAnExplicitIdOrder() throws Exception {
    when(decoder.decode(anyString())).thenReturn(token("agency-admin"));
    mvc.perform(get(SEARCH).param("page", "2").param("perPage", "100")
            .param("field", "id").param("order", "ASC")
            .header("Authorization", "Bearer test-token"))
        .andExpect(status().isOk());

    verify(search).searchAgencies(null, 2, 100,
        new Sort().field(Sort.FieldEnum.ID).order(Sort.OrderEnum.ASC), AgencySearchFilter.none());
  }

  private static Jwt token(String role) {
    return Jwt.withTokenValue("test-token").header("alg", "none").subject("caller")
        .claim("username", "caller").claim("realm_access", Map.of("roles", List.of(role)))
        .build();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Map<String, Object>> paths(String name) throws IOException {
    Map<String, Object> spec = new Yaml().load(Files.readString(Path.of("api", name)));
    return (Map<String, Map<String, Object>>) spec.get("paths");
  }
}
