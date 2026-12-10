package com.trailrescue.api.auth;

import java.util.List;
import java.util.UUID;

import com.trailrescue.api.users.UserRole;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/auth")
public class AuthController {

	private final AuthService authService;

	public AuthController(AuthService authService) {
		this.authService = authService;
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
		return authService.register(request);
	}

	@PostMapping("/login")
	public AuthResponse login(@Valid @RequestBody LoginRequest request) {
		return authService.login(request);
	}

	@PostMapping("/refresh")
	public AuthResponse refresh(@Valid @RequestBody RefreshRequest request) {
		return authService.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody RefreshRequest request) {
		authService.logout(request.refreshToken());
	}

	@PostMapping("/forgot-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
		authService.forgotPassword(request.email());
	}

	@PostMapping("/reset-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
		authService.resetPassword(request.token(), request.password());
	}

	public record RegisterRequest(
			@NotNull UserRole role,
			@NotBlank @Email @Size(max = 320) String email,
			@NotBlank @Size(min = 12, max = 128) String password,
			@NotBlank @Size(max = 120) String fullName,
			@Size(max = 32) String phone,
			@Size(max = 160) String businessName,
			@Size(max = 16) String regionCode) {
	}

	public record LoginRequest(
			@NotBlank @Email @Size(max = 320) String email,
			@NotBlank @Size(max = 128) String password) {
	}

	public record RefreshRequest(@NotBlank String refreshToken) {
	}

	public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 320) String email) {
	}

	public record ResetPasswordRequest(
			@NotBlank String token,
			@NotBlank @Size(min = 12, max = 128) String password) {
	}

	public record AuthResponse(
			String accessToken,
			String refreshToken,
			long expiresInSeconds,
			UserResponse user) {
	}

	public record UserResponse(UUID id, String email, String fullName, List<UserRole> roles) {
	}
}
