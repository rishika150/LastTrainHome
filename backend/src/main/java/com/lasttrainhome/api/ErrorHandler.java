package com.lasttrainhome.api;

import com.lasttrainhome.groups.GroupProblem;
import com.lasttrainhome.security.BodyTooLargeException;
import com.lasttrainhome.security.TooManyRequestsException;
import com.lasttrainhome.timetable.TimetableUnavailableException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every failure into the same kind of response: a problem document with a code that a program
 * can act on, a sentence for a person and the request ID.
 */
@RestControllerAdvice
class ErrorHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorHandler.class);

    private final MeterRegistry metrics;

    ErrorHandler(MeterRegistry metrics) {
        this.metrics = metrics;
    }

    /** One value that was not accepted. */
    record FieldProblem(String field, String message) {
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(GroupProblem problem) {
        HttpStatus status = switch (problem.reason()) {
            case NO_ACCESS -> HttpStatus.UNAUTHORIZED;
            case HOST_ONLY, OTHER_MEMBER, INVITATION_INVALID -> HttpStatus.FORBIDDEN;
            case MEMBER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case GROUP_EXPIRED -> HttpStatus.GONE;
            case GROUP_CLOSED, GROUP_FULL, NAME_TAKEN, ALREADY_JOINED, STALE_REVISION, TOO_FEW_MEMBERS,
                    STATION_NOT_IN_TIMETABLE -> HttpStatus.CONFLICT;
            case INVALID_VALUE -> HttpStatus.BAD_REQUEST;
            case PLANNER_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        if (problem.field() != null) {
            return invalid(List.of(new FieldProblem(problem.field(), problem.getMessage())));
        }
        return respond(status, problem.reason().name(), problem.getMessage(), new HttpHeaders());
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(TimetableUnavailableException problem) {
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "TIMETABLE_UNAVAILABLE", problem.getMessage(), new HttpHeaders());
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(TooManyRequestsException problem) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(problem.secondsToWait()));
        return respond(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", problem.getMessage(), headers);
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(AuthenticationException problem) {
        return respond(HttpStatus.UNAUTHORIZED, "NO_ACCESS", "You need to join this group first", new HttpHeaders());
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(AccessDeniedException problem) {
        return problem instanceof CsrfException
                ? respond(HttpStatus.FORBIDDEN, "CSRF_TOKEN_INVALID",
                        "The CSRF token is missing or wrong. Get one from /api/csrf and send it as X-XSRF-TOKEN", new HttpHeaders())
                : respond(HttpStatus.FORBIDDEN, "FORBIDDEN", "This is not allowed", new HttpHeaders());
    }

    /** The database cannot be reached, or something else keeps it busy for too long. Trying again can help. */
    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class, TransientDataAccessException.class})
    ResponseEntity<Object> handleDatabase(Exception problem) {
        LOG.atError().addKeyValue("cause", NestedExceptionUtils.getMostSpecificCause(problem).getClass().getSimpleName())
                .log("The database did not answer in time");
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE",
                "Plans cannot be read or saved right now. Try again in a minute", new HttpHeaders());
    }

    /** The checks before saving find these first, so this is only a last defence. */
    @ExceptionHandler
    ResponseEntity<Object> handle(DataIntegrityViolationException problem) {
        LOG.atWarn().addKeyValue("cause", NestedExceptionUtils.getMostSpecificCause(problem).getClass().getSimpleName())
                .log("The database refused a change");
        return respond(HttpStatus.CONFLICT, "CONFLICT", "This change conflicts with the current state of the group", new HttpHeaders());
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(Exception problem) {
        LOG.error("Unexpected failure", problem);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Something went wrong. Quote the request ID if you report it", new HttpHeaders());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException problem,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(problem.getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage())).toList());
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException problem,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(problem.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldProblem(result.getMethodParameter().getParameterName(), error.getDefaultMessage())))
                .toList());
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException problem,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (NestedExceptionUtils.getMostSpecificCause(problem) instanceof BodyTooLargeException tooLarge) {
            return respond(HttpStatus.CONTENT_TOO_LARGE, "BODY_TOO_LARGE", tooLarge.getMessage(), new HttpHeaders());
        }
        return respond(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST",
                "The body must be valid JSON with only the documented fields and types", new HttpHeaders());
    }

    /** Everything that Spring itself refuses, such as an unknown address or a method that is not allowed. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception problem, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        if (problem instanceof MissingRequestHeaderException missing && missing.getHeaderName().equals(HttpHeaders.IF_MATCH)) {
            return respond(HttpStatus.PRECONDITION_REQUIRED, "REVISION_REQUIRED",
                    "Send the revision you are changing in the If-Match header", new HttpHeaders());
        }
        HttpStatus known = HttpStatus.valueOf(status.value());
        return respond(known, known.name(), known.getReasonPhrase(), headers);
    }

    private ResponseEntity<Object> invalid(List<FieldProblem> fields) {
        ProblemDetail detail = detail(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Some values are not valid");
        detail.setProperty("fields", fields);
        return ResponseEntity.badRequest().body(detail);
    }

    private ResponseEntity<Object> respond(HttpStatus status, String code, String message, HttpHeaders headers) {
        return ResponseEntity.status(status).headers(headers).body(detail(status, code, message));
    }

    private ProblemDetail detail(HttpStatus status, String code, String message) {
        metrics.counter("requests.refused", "code", code).increment();
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
        detail.setProperty("code", code);
        detail.setProperty("requestId", MDC.get(RequestLogFilter.REQUEST_ID));
        return detail;
    }
}
