package com.trailrescue.api.common;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(ApiException.class)
	ResponseEntity<ApiError> handleApiException(ApiException exception, HttpServletRequest request) {
		return ResponseEntity.status(exception.getStatus())
				.body(new ApiError(
						exception.getCode(),
						exception.getMessage(),
						request.getRequestURI(),
						Instant.now(),
						Map.of()));
	}

	/**
	 * Deadlock victims, lock timeouts and serialization failures are safe to retry; never surface a 500.
	 */
	@ExceptionHandler(PessimisticLockingFailureException.class)
	ResponseEntity<ApiError> handleConcurrentUpdate(PessimisticLockingFailureException exception,
			HttpServletRequest request) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(new ApiError(
						"CONCURRENT_UPDATE",
						"The resource was updated concurrently. Refresh and retry.",
						request.getRequestURI(),
						Instant.now(),
						Map.of()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
		Map<String, String> details = new LinkedHashMap<>();
		for (FieldError error : exception.getBindingResult().getFieldErrors()) {
			details.putIfAbsent(error.getField(), error.getDefaultMessage());
		}
		return ResponseEntity.badRequest()
				.body(new ApiError(
						"VALIDATION_FAILED",
						"Request validation failed.",
						request.getRequestURI(),
						Instant.now(),
						details));
	}

	@ExceptionHandler({
			MissingRequestHeaderException.class,
			MethodArgumentTypeMismatchException.class,
			HttpMessageNotReadableException.class
	})
	ResponseEntity<ApiError> handleMalformedRequest(Exception exception, HttpServletRequest request) {
		return ResponseEntity.badRequest()
				.body(new ApiError(
						"VALIDATION_FAILED",
						"Request validation failed.",
						request.getRequestURI(),
						Instant.now(),
						Map.of()));
	}

	public record ApiError(
			String code,
			String message,
			String path,
			Instant timestamp,
			Map<String, String> details) {
	}
}
