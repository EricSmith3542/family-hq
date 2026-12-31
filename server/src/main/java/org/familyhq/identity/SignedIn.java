package org.familyhq.identity;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

/** Who is making a request, and from which of their devices. */
public record SignedIn(UUID memberId, UUID deviceId) {

	static final String DEVICE_CLAIM = "device";

	/** Reads a token that has already been checked. */
	public static SignedIn from(Jwt token) {
		return new SignedIn(UUID.fromString(token.getSubject()),
				UUID.fromString(token.getClaimAsString(DEVICE_CLAIM)));
	}

}
