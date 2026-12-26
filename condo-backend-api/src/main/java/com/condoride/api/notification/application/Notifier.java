package com.condoride.api.notification.application;

/**
 * Tells users what happened (technical design §16). Called by the module that owns the event, from a listener that runs
 * after the change has been committed.
 */
public interface Notifier {

	/**
	 * Stores the message in the current transaction, which must exist, and sends it to the user's devices once that has
	 * committed. A second notice with the same key does nothing.
	 */
	void send(Notice notice);

}
