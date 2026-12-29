package org.familyhq.notifications;

import java.nio.ByteBuffer;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Reads a notification the way a browser does. Written separately from the sending side. */
final class DeviceDecryption {

	static String decrypt(byte[] body, KeyPair device, byte[] auth) throws Exception {
		ByteBuffer buffer = ByteBuffer.wrap(body);
		byte[] salt = new byte[16];
		buffer.get(salt);
		buffer.getInt();
		byte[] senderKey = new byte[buffer.get()];
		buffer.get(senderKey);
		byte[] encrypted = new byte[buffer.remaining()];
		buffer.get(encrypted);

		KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
		agreement.init(device.getPrivate());
		agreement.doPhase(WebPushEncryption.decodePoint(senderKey), true);
		byte[] deviceKey = WebPushEncryption.encodePoint((ECPublicKey) device.getPublic());
		byte[] secret = hmac(hmac(auth, agreement.generateSecret()), "WebPush: info\0".getBytes(), deviceKey,
				senderKey, new byte[] { 1 });
		byte[] mixed = hmac(salt, secret);
		byte[] key = hmac(mixed, "Content-Encoding: aes128gcm\0".getBytes(), new byte[] { 1 });
		byte[] nonce = hmac(mixed, "Content-Encoding: nonce\0".getBytes(), new byte[] { 1 });

		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, 0, 16, "AES"), new GCMParameterSpec(128, nonce, 0, 12));
		byte[] message = cipher.doFinal(encrypted);
		return new String(message, 0, message.length - 1, UTF_8);
	}

	private static byte[] hmac(byte[] key, byte[]... parts) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		for (byte[] part : parts) {
			mac.update(part);
		}
		return mac.doFinal();
	}

}
