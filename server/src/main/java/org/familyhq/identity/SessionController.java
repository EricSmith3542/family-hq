package org.familyhq.identity;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Signs this device in and out, and keeps it signed in. */
@RestController
@RequestMapping("/api/session")
class SessionController {

	private static final String COOKIE = "family-hq-device";

	/** The longest that browsers allow. It starts again each time the app is used. */
	private static final Duration COOKIE_LIFETIME = Duration.ofDays(400);

	private final Accounts accounts;

	private final Devices devices;

	private final Tokens tokens;

	SessionController(Accounts accounts, Devices devices, Tokens tokens) {
		this.accounts = accounts;
		this.devices = devices;
		this.tokens = tokens;
	}

	record SignIn(@NotNull @Size(max = 200) @Pattern(regexp = "[^\\x00]*") String name,
			@NotNull @Size(max = 200) String password,
			@NotBlank @Size(max = 60) @Pattern(regexp = "[^\\x00]*") String deviceName) {

		/** Leaves out the password, in case this is ever logged. */
		@Override
		public String toString() {
			return "SignIn[name=" + name + "]";
		}

	}

	record Account(UUID memberId, String name, UUID deviceId) {
	}

	@PostMapping("/sign-in")
	ResponseEntity<Account> signIn(@Valid @RequestBody SignIn request,
			@CookieValue(name = COOKIE, required = false) String oldKey) {
		HouseholdMember member = accounts.checkPassword(request.name(), request.password()).orElse(null);
		if (member == null) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		if (oldKey != null) {
			// Otherwise signing in again would leave this device in the list twice.
			devices.signOut(oldKey);
		}
		Devices.NewDevice device = devices.signIn(member.id(), request.deviceName().strip());
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, cookie(device.key(), COOKIE_LIFETIME))
				.body(new Account(member.id(), member.name(), device.id()));
	}

	/** Swaps the device's key for a token that works for a few minutes. */
	@PostMapping("/token")
	ResponseEntity<Map<String, String>> token(@CookieValue(name = COOKIE, required = false) String key) {
		SignedIn device = key == null ? null : devices.use(key).orElse(null);
		if (device == null) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		return ResponseEntity.ok()
				.header(HttpHeaders.SET_COOKIE, cookie(key, COOKIE_LIFETIME))
				.body(Map.of("token", tokens.issue(device)));
	}

	@PostMapping("/sign-out")
	ResponseEntity<Void> signOut(@AuthenticationPrincipal Jwt token) {
		devices.signOut(SignedIn.from(token).deviceId());
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
	}

	@ExceptionHandler
	ResponseEntity<Void> mustWait(Accounts.MustWait ex) {
		return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
				.header(HttpHeaders.RETRY_AFTER, Long.toString(ex.timeLeft().toSeconds()))
				.build();
	}

	/**
	 * HttpOnly hides it from the page's code. SameSite means other websites cannot use
	 * it. Only the addresses in this class receive it.
	 */
	private static String cookie(String key, Duration lifetime) {
		return ResponseCookie.from(COOKIE, key)
				.httpOnly(true)
				.secure(true)
				.sameSite("Strict")
				.path("/api/session")
				.maxAge(lifetime)
				.build()
				.toString();
	}

}
