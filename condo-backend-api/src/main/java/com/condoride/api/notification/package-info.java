/**
 * Templates (Amharic and English), preferences, inbox, push and SMS dispatch and delivery tracking.
 * Owns the {@code notification} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Notifications")
package com.condoride.api.notification;

import org.springframework.modulith.ApplicationModule;
