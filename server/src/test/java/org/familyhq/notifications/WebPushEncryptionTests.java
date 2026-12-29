package org.familyhq.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.security.KeyPair;
import java.util.Base64;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;

import org.junit.jupiter.api.Test;

/** Uses the worked example in RFC 8291, section 5 and appendix A. */
class WebPushEncryptionTests {

	private static final byte[] DEVICE_KEY = decode(
			"BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4");

	private static final byte[] AUTH = decode("BTBZMqHH6r4Tts7J_aSIgg");

	@Test
	void matchesTheExampleInTheStandard() throws Exception {
		byte[] senderKey = decode(
				"BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8");
		byte[] salt = decode("DGv6ra1nlYgDCS1FRnbzlw");

		byte[] body = WebPushEncryption.encrypt("When I grow up, I want to be a watermelon".getBytes(), DEVICE_KEY,
				AUTH, keyPair(senderKey, "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw"), salt);

		assertThat(Base64.getUrlEncoder().withoutPadding().encodeToString(body)).isEqualTo(
				"DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6Tlz"
						+ "AC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
	}

	@Test
	void neverEncryptsTheSameMessageTheSameWay() throws Exception {
		byte[] message = "Hello".getBytes();
		assertThat(WebPushEncryption.encrypt(message, DEVICE_KEY, AUTH))
				.isNotEqualTo(WebPushEncryption.encrypt(message, DEVICE_KEY, AUTH));
	}

	@Test
	void refusesMessagesThatPushServicesMayNotAccept() throws Exception {
		assertThat(WebPushEncryption.encrypt(new byte[3993], DEVICE_KEY, AUTH)).hasSize(4096);
		assertThatIllegalArgumentException()
				.isThrownBy(() -> WebPushEncryption.encrypt(new byte[3994], DEVICE_KEY, AUTH));
	}

	private static KeyPair keyPair(byte[] point, String privateKey) throws Exception {
		var publicKey = WebPushEncryption.decodePoint(point);
		ECKey key = new ECKey.Builder(Curve.P_256, publicKey).d(new Base64URL(privateKey)).build();
		return new KeyPair(publicKey, key.toECPrivateKey());
	}

	private static byte[] decode(String base64) {
		return Base64.getUrlDecoder().decode(base64);
	}

}
