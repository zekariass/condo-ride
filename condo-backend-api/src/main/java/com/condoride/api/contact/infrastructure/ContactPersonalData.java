package com.condoride.api.contact.infrastructure;

import java.util.UUID;

import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.jooq.contact.tables.records.MessagesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.contact.Tables.MESSAGES;

/**
 * Nothing is erased with the account: whoever threatens somebody could delete what they wrote. All messages go after the
 * same time (technical design §20.3).
 */
@Repository
class ContactPersonalData implements PersonalData {

	private final DSLContext db;

	ContactPersonalData(DSLContext db) {
		this.db = db;
	}

	/** Both sides: what somebody was told was meant for them. */
	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var chats = copy.table(Chapter.CHATS, "at", "from", "text");
		db.selectFrom(MESSAGES)
			.where(MESSAGES.PASSENGER_ID.eq(userId).or(MESSAGES.DRIVER_ID.eq(userId)))
			.orderBy(MESSAGES.SENT_AT, MESSAGES.ID)
			.forEach(message -> chats.row(message.getSentAt(), new Word(author(message, userId)), message.getText()));
	}

	private static String author(MessagesRecord message, UUID reader) {
		UUID author = message.getByDriver() ? message.getDriverId() : message.getPassengerId();
		return author.equals(reader) ? "ME" : message.getByDriver() ? "DRIVER" : "PASSENGER";
	}

}
