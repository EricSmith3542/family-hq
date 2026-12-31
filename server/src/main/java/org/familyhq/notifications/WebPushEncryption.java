package org.familyhq.notifications;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;

import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Encrypts a notification so that only the device can read it. Google, Apple and others
 * deliver it, but see only its size and timing. Follows RFC 8291 step by step, using
 * Java's own cryptography, and is tested against the example in that standard.
 */
final class WebPushEncryption {

	/** The largest encrypted message every push service must accept. */
	private static final int RECORD_SIZE = 4096;

	private static final int COORDINATE_BYTES = 32;

	/** 1 marker byte, then the point's two coordinates. */
	static final int POINT_BYTES = 1 + 2 * COORDINATE_BYTES;

	static final int AUTH_BYTES = 16;

	private WebPushEncryption() {
	}

	static byte[] encrypt(byte[] message, byte[] deviceKey, byte[] auth) throws GeneralSecurityException {
		// A new key and salt for every message.
		KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
		generator.initialize(new ECGenParameterSpec("secp256r1"));
		byte[] salt = new byte[16];
		new SecureRandom().nextBytes(salt);
		return encrypt(message, deviceKey, auth, generator.generateKeyPair(), salt);
	}

	/** Takes the random parts as arguments so that a test can repeat the standard's example. */
	static byte[] encrypt(byte[] message, byte[] deviceKey, byte[] auth, KeyPair oneTime, byte[] salt)
			throws GeneralSecurityException {
		byte[] oneTimeKey = encodePoint((ECPublicKey) oneTime.getPublic());

		KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
		agreement.init(oneTime.getPrivate());
		agreement.doPhase(decodePoint(deviceKey), true);

		KDF hkdf = KDF.getInstance("HKDF-SHA256");
		byte[] keyInfo = join("WebPush: info\0".getBytes(US_ASCII), deviceKey, oneTimeKey);
		byte[] secret = derive(hkdf, auth, agreement.generateSecret(), keyInfo, 32);
		byte[] key = derive(hkdf, salt, secret, "Content-Encoding: aes128gcm\0".getBytes(US_ASCII), 16);
		byte[] nonce = derive(hkdf, salt, secret, "Content-Encoding: nonce\0".getBytes(US_ASCII), 12);

		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
		// 2 marks the last (and only) part of the message.
		byte[] encrypted = cipher.doFinal(join(message, new byte[] { 2 }));

		byte[] header = ByteBuffer.allocate(salt.length + 5)
				.put(salt).putInt(RECORD_SIZE).put((byte) oneTimeKey.length).array();
		byte[] body = join(header, oneTimeKey, encrypted);
		if (body.length > RECORD_SIZE) {
			throw new IllegalArgumentException("Notification is too long");
		}
		return body;
	}

	private static byte[] derive(KDF hkdf, byte[] salt, byte[] input, byte[] info, int length)
			throws GeneralSecurityException {
		return hkdf.deriveData(HKDFParameterSpec.ofExtract().addSalt(salt).addIKM(input).thenExpand(info, length));
	}

	static byte[] encodePoint(ECPublicKey key) {
		return join(new byte[] { 4 }, coordinate(key.getW().getAffineX()), coordinate(key.getW().getAffineY()));
	}

	/** Fails unless the bytes are a real point on the P-256 curve. */
	static ECPublicKey decodePoint(byte[] point) {
		if (point.length != POINT_BYTES || point[0] != 4) {
			throw new IllegalArgumentException("Not a device key");
		}
		try {
			return new ECKey.Builder(Curve.P_256,
					Base64URL.encode(Arrays.copyOfRange(point, 1, 1 + COORDINATE_BYTES)),
					Base64URL.encode(Arrays.copyOfRange(point, 1 + COORDINATE_BYTES, POINT_BYTES)))
					.build().toECPublicKey();
		}
		catch (JOSEException | IllegalStateException ex) {
			throw new IllegalArgumentException("Not a device key", ex);
		}
	}

	/** Exactly 32 bytes, adding leading zeros or dropping Java's sign byte. */
	private static byte[] coordinate(BigInteger value) {
		byte[] bytes = value.toByteArray();
		byte[] result = new byte[COORDINATE_BYTES];
		int length = Math.min(bytes.length, COORDINATE_BYTES);
		System.arraycopy(bytes, bytes.length - length, result, COORDINATE_BYTES - length, length);
		return result;
	}

	private static byte[] join(byte[]... parts) {
		ByteArrayOutputStream joined = new ByteArrayOutputStream();
		for (byte[] part : parts) {
			joined.writeBytes(part);
		}
		return joined.toByteArray();
	}

}
