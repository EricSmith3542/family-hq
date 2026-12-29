package org.familyhq.email;

import java.time.Instant;
import java.util.Collection;
import java.util.stream.Stream;

/** One person's email. It can only be read, never changed. */
public interface Mailbox {

	/**
	 * The ids of emails containing any of the words or phrases, newest first. More are
	 * fetched as the stream is read.
	 */
	Stream<String> search(Collection<String> phrases, Instant since);

	Email open(String id);

}
