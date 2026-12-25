package com.condoride.api.driver;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.springframework.test.web.servlet.ResultActions;

/** Sends requests at the same moment and collects their HTTP status codes. */
final class Race {

	private Race() {
	}

	@SafeVarargs
	static List<Integer> run(Callable<ResultActions>... requests) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(requests.length)) {
			List<Future<Integer>> running = new ArrayList<>();
			for (Callable<ResultActions> request : requests) {
				running.add(threads.submit(() -> {
					start.await();
					return request.call().andReturn().getResponse().getStatus();
				}));
			}
			start.countDown();
			List<Integer> results = new ArrayList<>();
			for (Future<Integer> future : running) {
				results.add(future.get());
			}
			return results;
		}
	}

}
