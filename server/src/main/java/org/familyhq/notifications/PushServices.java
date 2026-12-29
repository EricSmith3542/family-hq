package org.familyhq.notifications;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

/**
 * The only places the server will send notifications to. The address comes from a
 * browser, so without this check, someone could make the server send requests to any
 * address, including ones inside the home network.
 */
@Component
class PushServices {

	private static final List<String> HOSTS = List.of(
			"fcm.googleapis.com", // Chrome and Android
			"push.apple.com", // Safari and iPhone
			"push.services.mozilla.com", // Firefox
			"notify.windows.com"); // Edge

	boolean isAllowed(URI endpoint) {
		if (!"https".equals(endpoint.getScheme()) || endpoint.getHost() == null || endpoint.getUserInfo() != null
				|| (endpoint.getPort() != -1 && endpoint.getPort() != 443)) {
			return false;
		}
		String host = endpoint.getHost().toLowerCase(Locale.ROOT);
		return HOSTS.stream().anyMatch(allowed -> host.equals(allowed) || host.endsWith("." + allowed));
	}

}
