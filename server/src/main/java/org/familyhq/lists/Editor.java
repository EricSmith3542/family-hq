package org.familyhq.lists;

import java.util.UUID;

/** The person making a change, and the device they made it on. */
record Editor(UUID memberId, UUID deviceId) {

	Stamp stamp(int version) {
		return new Stamp(version, memberId, deviceId);
	}

}
