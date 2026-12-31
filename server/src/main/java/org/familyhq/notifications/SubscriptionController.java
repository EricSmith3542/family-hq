package org.familyhq.notifications;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.familyhq.identity.SignedIn;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Turns notifications on and off for the device making the request. */
@RestController
@RequestMapping("/api/notifications")
class SubscriptionController {

	private final PushKey key;

	private final PushServices services;

	private final JdbcClient jdbc;

	SubscriptionController(PushKey key, PushServices services, JdbcClient jdbc) {
		this.key = key;
		this.services = services;
		this.jdbc = jdbc;
	}

	/** What a browser's PushSubscription.toJSON() produces. */
	record Subscription(@NotNull @Size(max = 2000) String endpoint, @NotNull @Valid Keys keys) {
	}

	record Keys(@NotNull @Size(max = 200) String p256dh, @NotNull @Size(max = 100) String auth) {
	}

	record Endpoint(@NotNull String endpoint) {
	}

	@GetMapping("/key")
	Map<String, String> key() {
		return Map.of("publicKey", key.publicKey());
	}

	@PostMapping("/turn-on")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void turnOn(@Valid @RequestBody Subscription subscription, @AuthenticationPrincipal Jwt token) {
		byte[] deviceKey = decode(subscription.keys().p256dh());
		byte[] auth = decode(subscription.keys().auth());
		if (!isAllowed(subscription.endpoint()) || !isPoint(deviceKey)
				|| auth.length != WebPushEncryption.AUTH_BYTES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		SignedIn device = SignedIn.from(token);
		// One browser has one address, so it belongs to whoever turned it on last.
		jdbc.sql("""
				INSERT INTO push_subscription (id, member_id, device_id, endpoint, device_key, auth)
				VALUES (?, ?, ?, ?, ?, ?)
				ON CONFLICT (endpoint) DO UPDATE SET member_id = EXCLUDED.member_id,
					device_id = EXCLUDED.device_id, device_key = EXCLUDED.device_key, auth = EXCLUDED.auth
				""").params(UUID.randomUUID(), device.memberId(), device.deviceId(), subscription.endpoint(), deviceKey, auth)
				.update();
	}

	@PostMapping("/turn-off")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void turnOff(@Valid @RequestBody Endpoint request, @AuthenticationPrincipal Jwt token) {
		jdbc.sql("DELETE FROM push_subscription WHERE endpoint = ? AND member_id = ?")
				.params(request.endpoint(), SignedIn.from(token).memberId())
				.update();
	}

	private boolean isAllowed(String endpoint) {
		try {
			return services.isAllowed(new URI(endpoint));
		}
		catch (URISyntaxException ex) {
			return false;
		}
	}

	private static boolean isPoint(byte[] deviceKey) {
		try {
			WebPushEncryption.decodePoint(deviceKey);
			return true;
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

	private static byte[] decode(String base64) {
		try {
			return Base64.getUrlDecoder().decode(base64);
		}
		catch (IllegalArgumentException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
	}

}
