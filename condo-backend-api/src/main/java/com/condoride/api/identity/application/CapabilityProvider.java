package com.condoride.api.identity.application;

import java.util.Collection;
import java.util.UUID;

/**
 * Implemented by modules that own capability rules, for example the driver module for {@code CAN_PUBLISH_RIDES}.
 * Identity collects them for {@code /v1/me} without depending on those modules. Evaluated on every call: do not cache.
 */
public interface CapabilityProvider {

	Collection<String> capabilitiesOf(UUID userId);

}
