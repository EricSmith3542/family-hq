package org.familyhq.lists;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Embedded;

/** One entry on a household list. */
class ListItem {

	static final int MAX_TITLE_LENGTH = 500;

	@Id
	private final UUID id;

	private String title;

	private boolean done;

	private int version;

	@Embedded.Empty(prefix = "title_")
	private Stamp titleStamp;

	@Embedded.Empty(prefix = "done_")
	private Stamp doneStamp;

	/** Set when someone brings the item back after it was deleted, or shares it. */
	@Embedded.Nullable(prefix = "kept_")
	private Stamp keptStamp;

	/** The only person who can see it, or null when it is shared. */
	private UUID privateTo;

	private UUID addedBy;

	private UUID changedBy;

	private Instant changedAt;

	private Instant deletedAt;

	private UUID deletedBy;

	private UUID copyOf;

	private UUID copiedBy;

	private Integer copiedFromVersion;

	ListItem(UUID id, String title, boolean done, int version, Stamp titleStamp, Stamp doneStamp) {
		this.id = id;
		this.title = title;
		this.done = done;
		this.version = version;
		this.titleStamp = titleStamp;
		this.doneStamp = doneStamp;
	}

	static ListItem create(UUID id, String title, boolean done, int version, Editor editor, boolean isPrivate) {
		Stamp stamp = editor.stamp(version);
		ListItem item = new ListItem(id, title, done, version, stamp, stamp);
		item.privateTo = isPrivate ? editor.memberId() : null;
		item.addedBy = editor.memberId();
		item.recordChange(editor);
		return item;
	}

	private void recordChange(Editor editor) {
		changedBy = editor.memberId();
		changedAt = Instant.now();
	}

	/** A separate item holding one person's version, when two people's edits clash. */
	ListItem copyFor(Editor editor, int seenVersion) {
		ListItem copy = create(UUID.randomUUID(), title, done, 1, editor, isPrivate());
		copy.copyOf = id;
		copy.copiedBy = editor.memberId();
		copy.copiedFromVersion = seenVersion;
		return copy;
	}

	/** Applies the given fields. Null means "not changed". */
	void edit(String newTitle, Boolean newDone, Editor editor) {
		boolean titleChanges = newTitle != null && !newTitle.equals(title);
		boolean doneChanges = newDone != null && newDone != done;
		if (!titleChanges && !doneChanges) {
			return;
		}
		version++;
		if (titleChanges) {
			title = newTitle;
			titleStamp = editor.stamp(version);
		}
		if (doneChanges) {
			done = newDone;
			doneStamp = editor.stamp(version);
		}
		recordChange(editor);
	}

	/** Adds a name to the title. Not a change by a person, so the stamp stays as it is. */
	void labelWith(String name) {
		String label = " (" + name + ")";
		if (title.endsWith(label)) {
			return;
		}
		title = title.substring(0, Math.min(title.length(), MAX_TITLE_LENGTH - label.length())) + label;
		version++;
	}

	void delete(UUID memberId) {
		deletedAt = Instant.now();
		deletedBy = memberId;
		version++;
	}

	/** Brings the item back. This counts as using it, even if nothing else changes. */
	void restore(Editor editor) {
		deletedAt = null;
		deletedBy = null;
		version++;
		keptStamp = editor.stamp(version);
		recordChange(editor);
	}

	/**
	 * Lets everyone see a private item. This counts as using it, so a late deletion from
	 * another of the owner's devices does not take it away again.
	 */
	void share(Editor editor) {
		if (isPrivate()) {
			privateTo = null;
			version++;
			keptStamp = editor.stamp(version);
			recordChange(editor);
		}
	}

	/**
	 * The other person whose change to one of these fields the editor had not seen, or
	 * null if there is none or both chose the same value.
	 */
	UUID clashingMember(String newTitle, Boolean newDone, Editor editor, int seenVersion) {
		if (newTitle != null && !newTitle.equals(title) && changedByAnotherMember(titleStamp, editor, seenVersion)) {
			return titleStamp.memberId();
		}
		if (newDone != null && newDone != done && changedByAnotherMember(doneStamp, editor, seenVersion)) {
			return doneStamp.memberId();
		}
		return null;
	}

	private static boolean changedByAnotherMember(Stamp stamp, Editor editor, int seenVersion) {
		return stamp.version() > seenVersion && !stamp.memberId().equals(editor.memberId());
	}

	/**
	 * The latest change the editor's device had not seen, or null. A device's own
	 * changes do not count, so editing and then deleting while offline still deletes.
	 */
	Stamp unseenChange(Editor editor, int seenVersion) {
		return Stream.of(titleStamp, doneStamp, keptStamp)
				.filter(Objects::nonNull)
				.filter(stamp -> stamp.version() > seenVersion)
				.filter(stamp -> !Objects.equals(stamp.deviceId(), editor.deviceId()))
				.max((a, b) -> Integer.compare(a.version(), b.version()))
				.orElse(null);
	}

	boolean isPrivate() {
		return privateTo != null;
	}

	boolean isVisibleTo(UUID memberId) {
		return privateTo == null || privateTo.equals(memberId);
	}

	boolean isDeleted() {
		return deletedAt != null;
	}

	UUID id() {
		return id;
	}

	String title() {
		return title;
	}

	boolean done() {
		return done;
	}

	int version() {
		return version;
	}

	UUID deletedBy() {
		return deletedBy;
	}

	UUID copyOf() {
		return copyOf;
	}

}
