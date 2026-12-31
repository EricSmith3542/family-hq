package org.familyhq.lists;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.familyhq.identity.HouseholdMembers;
import org.springframework.data.jdbc.core.JdbcAggregateTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves changes from people's devices, following decision 0004: keep data someone still
 * uses. Devices may have been offline, so each change says which version it was based on.
 */
@Service
class ChangeService {

	private final ListItemRepository items;

	private final JdbcAggregateTemplate template;

	private final HouseholdMembers members;

	private final Notices notices;

	private final JdbcClient jdbc;

	ChangeService(ListItemRepository items, JdbcAggregateTemplate template, HouseholdMembers members, Notices notices,
			JdbcClient jdbc) {
		this.items = items;
		this.template = template;
		this.members = members;
		this.notices = notices;
		this.jdbc = jdbc;
	}

	/** Saves all of the changes, in order, or none of them. */
	@Transactional
	void save(List<Change> changes, Editor editor) {
		for (Change change : changes) {
			if (isNew(change, editor)) {
				save(change, editor);
			}
		}
	}

	/** Also records who made the change, and from which device. */
	private boolean isNew(Change change, Editor editor) {
		return jdbc.sql("INSERT INTO saved_change (id, member_id, device_id, type, target_id) VALUES (?, ?, ?, ?, ?) "
				+ "ON CONFLICT DO NOTHING")
				.params(change.id(), editor.memberId(), editor.deviceId(), change.type().name(), change.targetId())
				.update() == 1;
	}

	private void save(Change change, Editor editor) {
		if (!isValid(change) || isAnothersPrivateItem(change, editor)) {
			notices.changeRejected(editor.memberId(), readable(change.title()));
			return;
		}
		switch (change.type()) {
			case CREATE -> create(change, editor);
			case EDIT -> edit(change, editor);
			case DELETE -> delete(change, editor);
			case RESTORE -> restore(change, editor);
			case DISMISS_NOTICE -> notices.dismiss(change.targetId(), editor.memberId());
		}
	}

	/** The app never offers this, so it takes someone deliberately misusing the server. */
	private boolean isAnothersPrivateItem(Change change, Editor editor) {
		return change.type() != Change.Type.DISMISS_NOTICE
				&& items.findById(change.targetId()).filter(item -> !item.isVisibleTo(editor.memberId())).isPresent();
	}

	private void create(Change change, Editor editor) {
		if (items.findById(change.targetId()).isEmpty()) {
			template.insert(ListItem.create(change.targetId(), change.title(), Boolean.TRUE.equals(change.done()), 1,
					editor, Boolean.TRUE.equals(change.isPrivate())));
		}
	}

	private void edit(Change change, Editor editor) {
		Optional<ListItem> found = findTarget(change, editor);
		if (found.isEmpty()) {
			recreate(change, editor);
			return;
		}

		ListItem item = found.get();
		if (item.isDeleted()) {
			bringBack(item, change, editor);
			return;
		}

		UUID other = item.clashingMember(change.title(), change.done(), editor, change.seenVersion());
		if (other == null) {
			apply(change, item, editor);
			template.update(item);
			return;
		}

		ListItem copy = item.copyFor(editor, change.seenVersion());
		copy.edit(change.title(), change.done(), editor);
		copy.labelWith(nameOf(editor.memberId()));
		template.insert(copy);
		item.labelWith(nameOf(other));
		template.update(item);
	}

	private void delete(Change change, Editor editor) {
		ListItem item = findTarget(change, editor).orElse(null);
		if (item == null || item.isDeleted()) {
			return;
		}
		Stamp unseen = item.unseenChange(editor, change.seenVersion());
		if (unseen != null) {
			notices.itemKept(editor.memberId(), item.title(), unseen.memberId());
			return;
		}
		item.delete(editor.memberId());
		template.update(item);
		if (!item.isPrivate()) {
			notices.itemDeleted(item);
		}
	}

	/** Someone was told that an item was deleted, and chose to keep it. */
	private void restore(Change change, Editor editor) {
		ListItem item = items.findById(change.targetId()).orElse(null);
		if (item == null) {
			recreate(change, editor);
		}
		else if (item.isDeleted()) {
			bringBack(item, change, editor);
		}
	}

	private static void apply(Change change, ListItem item, Editor editor) {
		item.edit(change.title(), change.done(), editor);
		if (Boolean.TRUE.equals(change.share())) {
			item.share(editor);
		}
	}

	private void bringBack(ListItem item, Change change, Editor editor) {
		UUID deletedBy = item.deletedBy();
		item.restore(editor);
		apply(change, item, editor);
		template.update(item);
		notices.itemIsBack(item.id());
		notices.itemKept(deletedBy, item.title(), editor.memberId());
	}

	/**
	 * The item was permanently removed while this device was offline. Someone still uses
	 * it, so bring it back from the device's copy.
	 */
	private void recreate(Change change, Editor editor) {
		template.insert(ListItem.create(change.targetId(), change.fullItem().title(), change.fullItem().done(),
				change.seenVersion() + 1, editor, change.fullItem().isPrivate()));
		notices.itemIsBack(change.targetId());
	}

	/**
	 * The item a change is about. If an earlier change by this person, based on the same
	 * version, had to be copied, that is their copy. The original is locked first either
	 * way, so two devices cannot both make a copy.
	 */
	private Optional<ListItem> findTarget(Change change, Editor editor) {
		Optional<ListItem> original = items.findById(change.targetId());
		Optional<ListItem> copy = items.findByCopyOfAndCopiedByAndCopiedFromVersion(change.targetId(),
				editor.memberId(), change.seenVersion());
		return copy.isPresent() ? copy : original;
	}

	private String nameOf(UUID memberId) {
		return members.findById(memberId).orElseThrow().name();
	}

	/**
	 * The app prevents invalid changes. This is a safety net: failing instead would make
	 * the device send the same change forever, and hold back everything after it.
	 */
	private static boolean isValid(Change change) {
		return switch (change.type()) {
			case CREATE -> isValidTitle(change.title());
			case EDIT -> (change.title() == null || isValidTitle(change.title())) && change.fullItem() != null
					&& isValidTitle(change.fullItem().title());
			case RESTORE -> change.fullItem() != null && isValidTitle(change.fullItem().title());
			case DELETE, DISMISS_NOTICE -> true;
		};
	}

	private static boolean isValidTitle(String title) {
		return title != null && !title.isBlank() && title.length() <= ListItem.MAX_TITLE_LENGTH
				&& title.indexOf('\0') < 0;
	}

	private static String readable(String title) {
		if (title == null) {
			return "";
		}
		String clean = title.replace("\0", "").strip();
		return clean.substring(0, Math.min(clean.length(), ListItem.MAX_TITLE_LENGTH));
	}

}
