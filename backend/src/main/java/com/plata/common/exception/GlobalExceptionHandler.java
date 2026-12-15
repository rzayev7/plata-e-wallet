package com.plata.common.exception;

import com.plata.account.exception.AccountCannotReceiveException;
import com.plata.account.exception.AccountCannotSendException;
import com.plata.account.exception.AccountNotEmptyException;
import com.plata.account.exception.AccountNotFoundException;
import com.plata.account.exception.InsufficientFundsException;
import com.plata.account.exception.InvalidAccountStatusTransitionException;
import com.plata.account.exception.NotSameCurrencyException;
import com.plata.account.exception.SameAccountTransferException;
import com.plata.common.idempotency.IdempotencyKeyReusedException;
import com.plata.common.idempotency.OperationInProgressException;
import com.plata.customer.exception.CustomerNotActiveException;
import com.plata.customer.exception.CustomerNotFoundException;
import com.plata.customer.exception.EmailAlreadyExistsException;
import com.plata.customer.exception.InvalidCredentialsException;
import com.plata.customer.exception.InvalidRefreshTokenException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Translates exceptions into the {@link ErrorResponse} contract.
 *
 * <p>Lives in {@code common} rather than in a feature module because the advice is global: a
 * controller advice sitting inside {@code customer} would imply it only handles that module's
 * failures, which was never true.
 *
 * <p>Extends {@link ResponseEntityExceptionHandler} so the exceptions Spring raises on its own —
 * an unsupported method, an unknown path, an unparseable path variable, an unacceptable media
 * type — get the same body as a domain failure. Without that base class the catch-all at the
 * bottom would answer 500 to all of them.
 *
 * <p>Two rules are applied throughout:
 *
 * <ul>
 *   <li><b>Authentication failures say nothing specific.</b> An unknown email and a wrong
 *       password produce the same 401 with the same body, so the endpoint cannot be used to
 *       discover which addresses are registered.
 *   <li><b>Unhandled exceptions never reach the client.</b> The catch-all logs the stack trace
 *       against the correlation ID of the request and returns a generic message, so stack traces
 *       and SQL fragments stay in the logs where they belong.
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String GENERIC_AUTH_FAILURE = "Invalid email or password";

    // ---------------------------------------------------------------- customer

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ResponseEntity<ErrorResponse> handleEmailExists(
            EmailAlreadyExistsException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCredentials(
            InvalidCredentialsException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.UNAUTHORIZED, GENERIC_AUTH_FAILURE, request);
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRefreshToken(
            InvalidRefreshTokenException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    @ExceptionHandler(CustomerNotActiveException.class)
    public ResponseEntity<ErrorResponse> handleCustomerNotActive(
            CustomerNotActiveException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    /**
     * A customer that a valid token points at but the database does not have. That is either a
     * deleted row or a token signed by another environment, so it is logged at warn and reported
     * as 404 rather than being allowed to become a 500.
     */
    @ExceptionHandler(CustomerNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleCustomerNotFound(
            CustomerNotFoundException ex,
            HttpServletRequest request
    ) {
        log.warn("Authenticated request for a customer that does not exist: {}", ex.getMessage());
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    // ----------------------------------------------------------------- account

    @ExceptionHandler(AccountNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleAccountNotFound(
            AccountNotFoundException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    /**
     * Every one of these is a request that is well formed but cannot be carried out in the
     * account's current state: frozen, short of funds, mismatched currency, same account twice.
     * They are 409 rather than 400 because nothing about the payload is wrong.
     */
    @ExceptionHandler({
            AccountCannotReceiveException.class,
            AccountCannotSendException.class,
            InsufficientFundsException.class,
            NotSameCurrencyException.class,
            SameAccountTransferException.class,
            AccountNotEmptyException.class,
            InvalidAccountStatusTransitionException.class
    })
    public ResponseEntity<ErrorResponse> handleAccountStateConflict(
            RuntimeException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    // ------------------------------------------------------------ idempotency

    /**
     * Both are 409, and both tell the caller to stop rather than to retry immediately: one key is
     * being used for two different requests, or the operation behind this key has not finished.
     * Neither is a reason to send the money again.
     */
    @ExceptionHandler({
            IdempotencyKeyReusedException.class,
            OperationInProgressException.class
    })
    public ResponseEntity<ErrorResponse> handleIdempotencyConflict(
            RuntimeException ex,
            HttpServletRequest request
    ) {
        log.warn("Idempotency conflict on {}: {}", request.getRequestURI(), ex.getMessage());
        return build(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    // ------------------------------------------------------------ concurrency

    /**
     * Two requests tried to change the same account at once and this one lost.
     *
     * <p>Answered as 409 rather than 500 because nothing is broken: the caller may simply send it
     * again. Money movements take a row lock and so queue rather than fail; this is reachable
     * from the lifecycle operations, which rely on {@code @Version}.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLockingFailure(
            OptimisticLockingFailureException ex,
            HttpServletRequest request
    ) {
        log.warn("Concurrent modification on {}", request.getRequestURI(), ex);
        return build(
                HttpStatus.CONFLICT,
                "The account was modified by another request; please try again",
                request);
    }

    // ------------------------------------------------------------- persistence

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(
            DataIntegrityViolationException ex,
            HttpServletRequest request
    ) {
        // The driver's message names the constraint and often quotes the offending value, so it
        // is logged rather than returned.
        log.warn("Data integrity violation on {}", request.getRequestURI(), ex);
        return build(HttpStatus.CONFLICT, "Request conflicts with existing data", request);
    }

    // ---------------------------------------------------------------- security

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        return build(HttpStatus.FORBIDDEN, "Access denied", request);
    }

    // --------------------------------------------------------------- catch-all

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request);
    }

    // ------------------------------------------------- Spring's own exceptions

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            // Keep the first message per field: a field with several violations is still one
            // thing for the caller to fix, and listing all of them invites a client to render
            // contradictory advice.
            fieldErrors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }

        ErrorResponse body = ErrorResponse.of(
                HttpStatus.BAD_REQUEST, "Validation failed", path(request), fieldErrors);

        return handleExceptionInternal(ex, body, headers, HttpStatus.BAD_REQUEST, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        // The message produced by the parser quotes the offending input, so it is logged rather
        // than returned.
        log.debug("Unreadable request body on {}", path(request), ex);

        ErrorResponse body =
                ErrorResponse.of(HttpStatus.BAD_REQUEST, "Malformed request body", path(request));

        return handleExceptionInternal(ex, body, headers, HttpStatus.BAD_REQUEST, request);
    }

    /**
     * Body for every exception {@link ResponseEntityExceptionHandler} already knows about and
     * that is not given a body above.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request
    ) {
        Object resolved = (body instanceof ErrorResponse) ? body : describe(ex, statusCode, request);
        return super.handleExceptionInternal(ex, resolved, headers, statusCode, request);
    }

    /**
     * Spring's own web exceptions carry a sanitized, client-safe detail message ("Failed to read
     * request", "Method 'GET' is not supported."). Anything else falls back to the bare status
     * text rather than leaking an internal message.
     */
    private static ErrorResponse describe(
            Exception ex, HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String message = status.getReasonPhrase();
        if (ex instanceof org.springframework.web.ErrorResponse springError
                && springError.getBody().getDetail() != null) {
            message = springError.getBody().getDetail();
        }
        return ErrorResponse.of(status, message, path(request));
    }

    private static String path(WebRequest request) {
        return (request instanceof ServletWebRequest servletRequest)
                ? servletRequest.getRequest().getRequestURI()
                : null;
    }

    private ResponseEntity<ErrorResponse> build(
            HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity
                .status(status)
                .body(ErrorResponse.of(status, message, request.getRequestURI()));
    }
}
