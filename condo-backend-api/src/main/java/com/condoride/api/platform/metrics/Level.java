package com.condoride.api.platform.metrics;

import java.util.function.Supplier;

/**
 * Something that waits or runs at this moment, read from the database, for example the outbox events that nobody has
 * handled. A module declares it as a bean; {@link Levels} reads it. Every instance reports the same value, so charts and
 * alerts take the greatest and not the sum.
 *
 * @param name as in {@link Tally}: lower case with dots
 * @param reading cheap, as it runs every few seconds: an indexed count or minimum
 */
public record Level(String name, String description, Supplier<? extends Number> reading) {
}
