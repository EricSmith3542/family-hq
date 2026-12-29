package org.familyhq.email;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jsoup.Jsoup;

import org.springframework.http.MediaType;

/** Reads one person's Gmail. */
class GmailMailbox implements Mailbox {

	private static final int PAGE_SIZE = 100;

	private final GoogleClient google;

	private final String accessToken;

	GmailMailbox(GoogleClient google, String accessToken) {
		this.google = google;
		this.accessToken = accessToken;
	}

	private record Profile(String emailAddress) {
	}

	private record Page(List<Reference> messages, String nextPageToken) {
	}

	private record Reference(String id) {
	}

	private record Message(String id, long internalDate, Part payload) {
	}

	private record Part(String mimeType, List<Header> headers, Body body, List<Part> parts) {

		private String header(String name) {
			return headers == null ? ""
					: headers.stream()
							.filter(header -> header.name().equalsIgnoreCase(name))
							.map(Header::value)
							.findFirst()
							.orElse("");
		}

		/** This part and everything inside it. */
		private Stream<Part> all() {
			return Stream.concat(Stream.of(this), parts == null ? Stream.empty() : parts.stream().flatMap(Part::all));
		}

		private String content() {
			if (body == null || body.data() == null) {
				return "";
			}
			return new String(Base64.getUrlDecoder().decode(body.data()), charset());
		}

		private Charset charset() {
			try {
				Charset stated = MediaType.parseMediaType(header("Content-Type")).getCharset();
				return stated == null ? StandardCharsets.UTF_8 : stated;
			}
			catch (IllegalArgumentException ex) { // Missing, or not one Java knows.
				return StandardCharsets.UTF_8;
			}
		}

	}

	private record Header(String name, String value) {
	}

	private record Body(String data) {
	}

	static String address(GoogleClient google, String accessToken) {
		return google.get(accessToken, "/users/me/profile", Profile.class).emailAddress();
	}

	@Override
	public Stream<String> search(Collection<String> phrases, Instant since) {
		// Braces mean "any of these" in a Gmail search.
		String query = phrases.stream().map(phrase -> '"' + phrase + '"').collect(Collectors.joining(" ", "{", "}"))
				+ " after:" + since.getEpochSecond();
		return Stream.iterate(page(query, null), Objects::nonNull,
				page -> page.nextPageToken() == null ? null : page(query, page.nextPageToken()))
				.filter(page -> page.messages() != null)
				.flatMap(page -> page.messages().stream())
				.map(Reference::id);
	}

	private Page page(String query, String pageToken) {
		String path = "/users/me/messages?maxResults={size}&q={query}";
		return pageToken == null ? google.get(accessToken, path, Page.class, PAGE_SIZE, query)
				: google.get(accessToken, path + "&pageToken={page}", Page.class, PAGE_SIZE, query, pageToken);
	}

	@Override
	public Email open(String id) {
		Message message = google.get(accessToken, "/users/me/messages/{id}?format=full", Message.class, id);
		return new Email(id, address(message.payload().header("From")), message.payload().header("Subject"),
				Instant.ofEpochMilli(message.internalDate()), text(message.payload()));
	}

	/** Prefers HTML, because the plain version of a receipt often leaves out the details. */
	private static String text(Part payload) {
		String html = join(payload, "text/html");
		return html.isBlank() ? join(payload, "text/plain") : Jsoup.parse(html).text();
	}

	private static String join(Part payload, String mimeType) {
		return payload.all()
				.filter(part -> mimeType.equalsIgnoreCase(part.mimeType()))
				.map(Part::content)
				.collect(Collectors.joining("\n"));
	}

	/** Takes the address out of a header such as "Streamly" &lt;billing@streamly.example>. */
	private static String address(String from) {
		int start = from.lastIndexOf('<');
		int end = from.lastIndexOf('>');
		return (start >= 0 && end > start ? from.substring(start + 1, end) : from).replaceAll("\\p{Cntrl}", "")
				.strip()
				.toLowerCase(Locale.ROOT);
	}

}
