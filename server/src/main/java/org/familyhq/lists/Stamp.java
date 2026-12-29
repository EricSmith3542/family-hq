package org.familyhq.lists;

import java.util.UUID;

/** When a field was last changed, as an item version, and by which person and device. */
record Stamp(int version, UUID memberId, UUID deviceId) {
}
