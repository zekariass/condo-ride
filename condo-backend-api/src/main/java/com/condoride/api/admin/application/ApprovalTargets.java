package com.condoride.api.admin.application;

import java.util.Collection;
import java.util.Map;

/**
 * Puts a name to what an approval request is about. A bean per target type; the module that owns the target implements
 * it. Names are looked up when a request is read, so that none are stored with it.
 */
public interface ApprovalTargets {

	String targetType();

	/** By target id; unknown ids are left out. */
	Map<String, String> labels(Collection<String> targetIds);

}
