package com.natives.api.controllers;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Gives every API error the same JSON body, {"status": 400, "message": "..."}, so the
 * frontend always gets a readable message. Spring's default error page hides it.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

	public record ApiError(int status, String message) {}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<ApiError> handleStatus(ResponseStatusException e) {
		HttpStatusCode status = e.getStatusCode();
		return ResponseEntity.status(status).body(new ApiError(status.value(), e.getReason()));
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
		return badRequest("parameter '" + e.getName() + "' has an invalid value");
	}

	@ExceptionHandler(MissingServletRequestParameterException.class)
	public ResponseEntity<ApiError> handleMissingParameter(MissingServletRequestParameterException e) {
		return badRequest("parameter '" + e.getParameterName() + "' is required");
	}

	private static ResponseEntity<ApiError> badRequest(String message) {
		return ResponseEntity.badRequest().body(new ApiError(HttpStatus.BAD_REQUEST.value(), message));
	}
}
