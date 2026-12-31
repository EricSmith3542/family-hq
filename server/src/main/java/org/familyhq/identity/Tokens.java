package org.familyhq.identity;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Issues the short-lived tokens that prove who someone is, to this server and to
 * PowerSync. The signing key lasts until the server restarts. Devices then fetch a
 * new token by themselves.
 */
@Component
class Tokens {

	private static final String ISSUER = "family-hq";

	private static final String AUDIENCE = "family-hq";

	private static final Duration LIFETIME = Duration.ofMinutes(10);

	private final RSAKey key;

	private final Devices devices;

	Tokens(Devices devices) throws NoSuchAlgorithmException {
		this.devices = devices;
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		KeyPair pair = generator.generateKeyPair();
		this.key = new RSAKey.Builder((RSAPublicKey) pair.getPublic())
				.privateKey((RSAPrivateKey) pair.getPrivate())
				.keyID(UUID.randomUUID().toString())
				.keyUse(KeyUse.SIGNATURE)
				.algorithm(JWSAlgorithm.RS256)
				.build();
	}

	String issue(SignedIn device) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(ISSUER)
				.audience(List.of(AUDIENCE))
				.subject(device.memberId().toString())
				.claim(SignedIn.DEVICE_CLAIM, device.deviceId().toString())
				.issuedAt(now)
				.expiresAt(now.plus(LIFETIME))
				.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build();
		return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
				.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	/** The half of the key that checks tokens. It cannot create them. */
	JWKSet publicKeys() {
		return new JWKSet(key.toPublicJWK());
	}

	@Bean
	JwtDecoder jwtDecoder() throws Exception {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(ISSUER), new JwtAudienceValidator(AUDIENCE),
				this::checkStillSignedIn));
		return decoder;
	}

	/** Runs on every request, so signing a device out takes effect at once. */
	private OAuth2TokenValidatorResult checkStillSignedIn(Jwt token) {
		return devices.isSignedIn(SignedIn.from(token)) ? OAuth2TokenValidatorResult.success()
				: OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Signed out", null));
	}

}
