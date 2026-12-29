package org.familyhq.lists;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Messages for one person. PowerSync sends them to that person's devices. */
@Component
class Notices {

	private final JdbcClient jdbc;

	Notices(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Tells someone that the item they deleted was kept, because another change needs it. */
	void itemKept(UUID deletedBy, String title, UUID editedBy) {
		jdbc.sql("""
				INSERT INTO notice (id, member_id, kind, item_title, other_name)
				SELECT ?, ?, 'KEPT', ?, name FROM household_member WHERE id = ?
				""").params(UUID.randomUUID(), deletedBy, title, editedBy).update();
	}

	/** Tells everyone else that an item was deleted, so they have a chance to keep it. */
	void itemDeleted(ListItem item) {
		jdbc.sql("""
				INSERT INTO notice (id, member_id, kind, item_title, other_name, item_id, item_done, item_version)
				SELECT gen_random_uuid(), other.id, 'DELETED', ?, deleter.name, ?, ?, ?
				FROM household_member other, household_member deleter
				WHERE deleter.id = ? AND other.id <> deleter.id
				""").params(item.title(), item.id(), item.done(), item.version(), item.deletedBy()).update();
	}

	/** Withdraws those messages once the item is back. */
	void itemIsBack(UUID itemId) {
		jdbc.sql("UPDATE notice SET dismissed_at = now() WHERE item_id = ? AND kind = 'DELETED' AND dismissed_at IS NULL")
				.param(itemId)
				.update();
	}

	/** Tells someone that a change could not be saved, so it does not vanish silently. */
	void changeRejected(UUID memberId, String title) {
		jdbc.sql("INSERT INTO notice (id, member_id, kind, item_title) VALUES (?, ?, 'REJECTED', ?)")
				.params(UUID.randomUUID(), memberId, title)
				.update();
	}

	void dismiss(UUID noticeId, UUID memberId) {
		jdbc.sql("UPDATE notice SET dismissed_at = now() WHERE id = ? AND member_id = ? AND dismissed_at IS NULL")
				.params(noticeId, memberId)
				.update();
	}

}
