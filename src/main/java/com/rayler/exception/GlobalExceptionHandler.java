package com.rayler.exception;

import com.rayler.util.MessageUtil;
import jakarta.validation.ConstraintViolationException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * Error payloads follow FastAPI's public contract: {"detail": "..."}.
 * This keeps clients portable between the Python and Java backends.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final MessageUtil messageUtil;

    public GlobalExceptionHandler(MessageUtil messageUtil) {
        this.messageUtil = messageUtil;
    }

    @ExceptionHandler(InvalidOtpException.class)
    public ResponseEntity<?> invalidOtp(InvalidOtpException e) {
        return detail(e.getMessage(), HttpStatus.BAD_REQUEST);
    }

    /** Translates every error code into its Persian message from messages.properties. */
    private String localized(String code) {
        if (code == null || code.isBlank()) return messageUtil.get("error.request-failed");
        return messageUtil.resolveDynamic(code);
    }

    @ExceptionHandler(CooldownOtpException.class)
    public ResponseEntity<?> cooldown(CooldownOtpException e) {
        return detail(e.getMessage(), HttpStatus.TOO_MANY_REQUESTS);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<?> credentials(InvalidCredentialsException e) {
        return detail(e.getMessage(), HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(RegistrationFailedException.class)
    public ResponseEntity<?> registration(RegistrationFailedException e) {
        return detail(e.getMessage(), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(ResetPasswordException.class)
    public ResponseEntity<?> reset(ResetPasswordException e) {
        return detail(e.getMessage(), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<?> conflict(ConflictException e) {
        return detail(e.getMessage(), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<?> notFound(NotFoundException e) {
        return detail(e.getMessage(), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<?> forbidden(ForbiddenException e) {
        return detail(e.getMessage(), HttpStatus.FORBIDDEN);
    }

    /** Ban messages are fully localized at throw time (reason/expiry included) — pass through untouched. */
    @ExceptionHandler(AccountBannedException.class)
    public ResponseEntity<Map<String, String>> banned(AccountBannedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("detail", e.getMessage()));
    }

    @ExceptionHandler(LicenseException.class)
    public ResponseEntity<?> license(LicenseException e) {
        return detail(e.getMessage(), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> dataConflict() {
        return detail("error.resource-already-exists", HttpStatus.CONFLICT);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> uploadTooLarge() {
        return detail("error.upload-too-large", HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @ExceptionHandler(AuthorizationDeniedException.class)
    public ResponseEntity<?> miraDenied(AuthorizationDeniedException e) {
        return detail("error.forbidden", HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(InternalServerException.class)
    public ResponseEntity<?> internal() {
        return detail(messageUtil.get("error.internal-server-error"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> validation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst().map(FieldError::getDefaultMessage).orElse(messageUtil.get("error.validation-failed"));
        return detail(message, HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @ExceptionHandler({ConstraintViolationException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<?> malformed() {
        return detail("error.invalid-request", HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> responseStatus(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        return detail(exception.getReason() != null ? exception.getReason() : exception.getMessage(), status);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> badArgument(IllegalArgumentException exception) {
        String message = exception.getMessage() == null ? "error.invalid-request" : exception.getMessage();
        return detail(message, HttpStatus.BAD_REQUEST);
    }
    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleUnexpectedException(
            Exception exception
    ) {
        log.error(
                "Unhandled server exception: {}",
                exception.getMessage(),
                exception
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("detail", messageUtil.get("error.internal-server-error")));
    }

    private ResponseEntity<Map<String, String>> detail(String code, HttpStatus status) {
        return ResponseEntity.status(status).body(Map.of("detail", localized(code)));
    }
}
