package de.caritas.cob.agencyservice.api.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The resolver used to log the whole token claim map at DEBUG: e-mail, preferred_username and
 * name of the person calling. DEBUG can be switched on at runtime through the loggers endpoint, so
 * the claims must never reach the log at any level.
 */
class AccessTokenTenantResolverLoggingTest {

  private final Logger logger = (Logger) LoggerFactory.getLogger(AccessTokenTenantResolver.class);
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private Level previousLevel;

  @BeforeEach
  void captureDebugLogs() {
    previousLevel = logger.getLevel();
    logger.setLevel(Level.DEBUG);
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void restore() {
    logger.detachAppender(appender);
    logger.setLevel(previousLevel);
    SecurityContextHolder.clearContext();
  }

  @Test
  void resolve_shouldNotWriteTokenClaimsToTheLog() {
    String payload =
        "{\"tenantId\":7,\"email\":\"max.mustermann@example.org\","
            + "\"preferred_username\":\"max.mustermann\",\"name\":\"Max Mustermann\"}";
    String token =
        "e30."
            + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8))
            + ".sig";
    var request = new MockHttpServletRequest();
    request.addHeader("Authorization", "Bearer " + token);

    var tenantId = new AccessTokenTenantResolver().resolve(request);

    assertThat(tenantId).contains(7L);
    assertThat(appender.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .noneMatch(m -> m.contains("example.org") || m.contains("Mustermann"));
  }
}
