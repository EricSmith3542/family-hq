package org.familyhq.email;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Lets people connect and disconnect their own email. */
@RestController
@RequestMapping("/api/email")
class MailboxController {

	private static final Duration TIME_TO_ANSWER = Duration.ofMinutes(10);

	private final Mailboxes mailboxes;

	private final GoogleConnections connections;

	private final GoogleClient google;

	private final SecureRandom random = new SecureRandom();

	/** Devices that are at Google's page now, by a secret that comes back with them. */
	private final Map<String, Visit> visits = new ConcurrentHashMap<>();

	private record Visit(SignedIn device, Instant expiresAt) {
	}

	MailboxController(Mailboxes mailboxes, GoogleConnections connections, GoogleClient google) {
		this.mailboxes = mailboxes;
		this.connections = connections;
		this.google = google;
	}

	/** @param address only for Gmail */
	record MailboxStatus(Mailboxes.Kind kind, String address, boolean canConnect) {
	}

	@GetMapping("/mailbox")
	MailboxStatus status(@AuthenticationPrincipal Jwt token) {
		UUID memberId = memberId(token);
		return new MailboxStatus(mailboxes.kindFor(memberId), connections.address(memberId).orElse(null),
				connections.canConnect());
	}

	/** Where to send the person to give permission. */
	@GetMapping("/google/sign-in")
	Map<String, String> signIn(@AuthenticationPrincipal Jwt token) {
		if (!connections.canConnect()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT);
		}
		visits.values().removeIf(visit -> visit.expiresAt().isBefore(Instant.now()));
		byte[] secret = new byte[32];
		random.nextBytes(secret);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
		visits.put(state, new Visit(SignedIn.from(token), Instant.now().plus(TIME_TO_ANSWER)));
		return Map.of("url", google.signInUrl(state));
	}

	record Answer(@NotBlank String code, @NotBlank String state) {
	}

	@PostMapping("/google/connect")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void connect(@Valid @RequestBody Answer answer, @AuthenticationPrincipal Jwt token) {
		Visit visit = visits.remove(answer.state());
		// The same person must start and finish, on the same device. Otherwise, someone
		// could be tricked into connecting one person's email to another's account.
		if (visit == null || !visit.device().equals(SignedIn.from(token)) || visit.expiresAt().isBefore(Instant.now())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		try {
			if (!connections.connect(visit.device().memberId(), answer.code())) {
				throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
			}
		}
		catch (MailboxException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, null, ex);
		}
	}

	@PostMapping("/google/disconnect")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void disconnect(@AuthenticationPrincipal Jwt token) {
		connections.disconnect(memberId(token));
	}

	private static UUID memberId(Jwt token) {
		return SignedIn.from(token).memberId();
	}

}
