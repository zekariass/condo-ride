package com.condoride.api.demand;

import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;

import org.springframework.stereotype.Component;

/** Counts the statements of the current thread, to prove that reads do not grow with the number of rows. */
@Component
public class QueryCount implements ExecuteListenerProvider {

	private final ThreadLocal<Integer> statements = ThreadLocal.withInitial(() -> 0);

	public interface Action {

		void run() throws Exception;

	}

	public int of(Action action) throws Exception {
		int before = statements.get();
		action.run();
		return statements.get() - before;
	}

	@Override
	public ExecuteListener provide() {
		return ExecuteListener.onExecuteStart((ExecuteContext context) -> statements.set(statements.get() + 1));
	}

}
