package com.condoride.api.notification.application;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeTexts.Part;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.notification.infrastructure.MessageStore;
import com.condoride.api.notification.infrastructure.MessageStore.Position;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.notification.tables.records.MessagesRecord;
import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A user's own messages, written in the language and time display they use now (API specification §3.13). */
@Service
public class MessageInbox {

	private final MessageStore messages;

	private final Recipients recipients;

	private final NoticeTexts texts;

	private final NoticeJson json;

	private final Clock clock;

	MessageInbox(MessageStore messages, Recipients recipients, NoticeTexts texts, NoticeJson json, Clock clock) {
		this.messages = messages;
		this.recipients = recipients;
		this.texts = texts;
		this.json = json;
		this.clock = clock;
	}

	public MessagePage page(UUID userId, String cursor, Integer requestedLimit) {
		Recipient reader = recipients.find(userId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
		int limit = Cursors.limit(requestedLimit);
		List<MessagesRecord> rows = messages.page(userId, position(cursor), limit + 1);
		List<MessagesRecord> page = rows.subList(0, Math.min(limit, rows.size()));
		String next = rows.size() <= limit ? null
				: Cursors.encode(page.getLast().getCreatedAt().toString(), page.getLast().getId().toString());
		return new MessagePage(page.stream().map(row -> view(row, reader)).toList(), next, messages.unread(userId));
	}

	/** @param upTo the newest message the user has seen; it and all older ones are read now */
	@Transactional
	public void markRead(UUID userId, UUID upTo) {
		Position newest = messages.position(userId, upTo).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		messages.markRead(userId, newest, clock.instant());
	}

	/** They have seen what these messages told them about, without opening them. */
	@Transactional
	public void markReadAbout(UUID userId, TargetKind kind, UUID id) {
		messages.markReadAbout(userId, kind.name(), id, clock.instant());
	}

	private Message view(MessagesRecord row, Recipient reader) {
		NoticeType type = NoticeType.valueOf(row.getType());
		Map<String, Param> params = json.params(row.getParams().data());
		Target target = json.target(row.getTarget() == null ? null : row.getTarget().data());
		return new Message(row.getId(), type, type.category(), texts.render(type, Part.TITLE, params, reader),
				texts.render(type, Part.BODY, params, reader),
				target == null ? null
						: new MessageTarget(target.kind(), target.id(), target.query().isEmpty() ? null : target.query()),
				row.getCreatedAt(), row.getReadAt() != null);
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	/** @param unread of all messages, not only of this page */
	@Schema(name = "MessagePage")
	public record MessagePage(List<Message> items, @Schema(types = { "string", "null" }) String nextCursor, int unread) {
	}

	@Schema(name = "Message")
	public record Message(UUID id, NoticeType type, NoticeCategory category, String title, String body,
			@Schema(nullable = true) MessageTarget target, Instant createdAt, boolean read) {
	}

	/** What a tap opens. */
	@Schema(name = "MessageTarget")
	public record MessageTarget(TargetKind kind, UUID id,
			@Schema(types = { "object", "null" }) Map<String, String> query) {
	}

}
