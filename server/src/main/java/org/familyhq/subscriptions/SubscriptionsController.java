package org.familyhq.subscriptions;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What people decide about a subscription. Devices receive the list itself by syncing. */
@RestController
@RequestMapping("/api/subscriptions/{id}")
@ResponseStatus(HttpStatus.NO_CONTENT)
class SubscriptionsController {

	private final Subscriptions subscriptions;

	SubscriptionsController(Subscriptions subscriptions) {
		this.subscriptions = subscriptions;
	}

	/** @param version the one the person was looking at */
	record Seen(@NotNull Integer version) {
	}

	record Sharing(@NotNull Integer version, @NotNull Boolean shared) {
	}

	@PostMapping("/confirm")
	void confirm(@PathVariable UUID id, @Valid @RequestBody Seen seen, @AuthenticationPrincipal Jwt token) {
		subscriptions.confirm(id, seen.version(), memberId(token));
	}

	@PostMapping("/remove")
	void remove(@PathVariable UUID id, @Valid @RequestBody Seen seen, @AuthenticationPrincipal Jwt token) {
		subscriptions.remove(id, seen.version(), memberId(token));
	}

	@PostMapping("/restore")
	void restore(@PathVariable UUID id, @Valid @RequestBody Seen seen, @AuthenticationPrincipal Jwt token) {
		subscriptions.restore(id, seen.version(), memberId(token));
	}

	@PostMapping("/share")
	void share(@PathVariable UUID id, @Valid @RequestBody Sharing sharing, @AuthenticationPrincipal Jwt token) {
		subscriptions.share(id, sharing.version(), memberId(token), sharing.shared());
	}

	private static UUID memberId(Jwt token) {
		return UUID.fromString(token.getSubject());
	}

}
