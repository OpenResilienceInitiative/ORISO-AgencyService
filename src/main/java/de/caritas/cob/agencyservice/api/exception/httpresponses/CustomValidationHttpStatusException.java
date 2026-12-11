package de.caritas.cob.agencyservice.api.exception.httpresponses;

import static java.util.Objects.nonNull;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

import de.caritas.cob.agencyservice.api.service.LogService;
import java.util.function.Consumer;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Custom validation exception for http status with reason.
 */
@Getter
public abstract class CustomValidationHttpStatusException extends RuntimeException {

  private final Consumer<Exception> loggingMethod;
  private final HttpStatusExceptionReason httpStatusExceptionReason;
  private final HttpStatus httpStatus;
  /** The request field to point at, when it depends on the request; else the reason's own. */
  private final String field;

  CustomValidationHttpStatusException(HttpStatusExceptionReason httpStatusExceptionReason) {
    super();
    this.loggingMethod = LogService::logWarning;
    this.httpStatusExceptionReason = httpStatusExceptionReason;
    this.httpStatus = BAD_REQUEST;
    this.field = null;
  }

  CustomValidationHttpStatusException(HttpStatusExceptionReason httpStatusExceptionReason,
      String field) {
    super();
    this.loggingMethod = LogService::logWarning;
    this.httpStatusExceptionReason = httpStatusExceptionReason;
    this.httpStatus = BAD_REQUEST;
    this.field = field;
  }

  CustomValidationHttpStatusException(HttpStatusExceptionReason httpStatusExceptionReason,
      HttpStatus httpStatus) {
    super();
    this.loggingMethod = LogService::logWarning;
    this.httpStatusExceptionReason = httpStatusExceptionReason;
    this.httpStatus = httpStatus;
    this.field = null;
  }

  /**
   * Executes the non null logging method.
   */
  public void executeLogging() {
    if (nonNull(this.loggingMethod)) {
      this.loggingMethod.accept(this);
    }
  }
}
