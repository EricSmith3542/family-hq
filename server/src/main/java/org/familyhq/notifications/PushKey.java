package org.familyhq.notifications;

import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The app's own key for sending notifications (RFC 8292, "VAPID"). Created once, then
 * kept in the database, because devices accept notifications only from the key they were
 * set up with.
 */
@Component
class PushKey {

	/** The standard allows 24 hours. Shorter means a leaked one is useless sooner. */
	private static final Duration LIFETIME = Duration.ofHours(1);

	private final JdbcClient jdbc;

	private final String contact;

	private KeyPair pair;

	PushKey(JdbcClient jdbc, @Value("${family-hq.push.contact}") String contact) {
		this.jdbc = jdbc;
		this.contact = contact;
	}

	/** What a browser needs when someone turns notifications on. Not secret. */
	String publicKey() {
		return base64(WebPushEncryption.encodePoint((ECPublicKey) pair().getPublic()));
	}

	/** Proves to one push service that a notification comes from this app. */
	String authorizationFor(URI endpoint) throws JOSEException {
		JWTClaimsSet claims = new JWTClaimsSet.Builder()
				.audience(endpoint.getScheme() + "://" + endpoint.getRawAuthority())
				.expirationTime(Date.from(Clock.systemUTC().instant().plus(LIFETIME)))
				.subject(contact)
				.build();
		SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), claims);
		token.sign(new ECDSASigner((ECPrivateKey) pair().getPrivate()));
		return "vapid t=" + token.serialize() + ", k=" + publicKey();
	}

	private synchronized KeyPair pair() {
		if (pair == null) {
			pair = loadOrCreate();
		}
		return pair;
	}

	private KeyPair loadOrCreate() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
			generator.initialize(new ECGenParameterSpec("secp256r1"));
			KeyPair candidate = generator.generateKeyPair();
			// Keeps the existing key if there is one.
			jdbc.sql("INSERT INTO push_key (public_key, private_key) VALUES (?, ?) ON CONFLICT DO NOTHING")
					.params(candidate.getPublic().getEncoded(), candidate.getPrivate().getEncoded())
					.update();
			Encoded saved = jdbc.sql("SELECT public_key, private_key FROM push_key").query(Encoded.class).single();
			KeyFactory factory = KeyFactory.getInstance("EC");
			return new KeyPair(factory.generatePublic(new X509EncodedKeySpec(saved.publicKey())),
					factory.generatePrivate(new PKCS8EncodedKeySpec(saved.privateKey())));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Could not prepare the notification key", ex);
		}
	}

	private static String base64(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	record Encoded(byte[] publicKey, byte[] privateKey) {
	}

}
