package com.condoride.api.platform.realtime;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration(proxyBeanMethods = false)
class RedisListenerConfig {

	/** One thread hands the messages on, so they reach the phones in the order in which they were sent. */
	@Bean
	RedisMessageListenerContainer realtimeListener(RedisConnectionFactory connections, RedisRealtime realtime) {
		ExecutorService inOrder = Executors
			.newSingleThreadExecutor(Thread.ofPlatform().name("realtime-receiver").daemon().factory());
		RedisMessageListenerContainer container = new RedisMessageListenerContainer() {
			@Override
			public void destroy() throws Exception {
				super.destroy();
				inOrder.shutdown();
			}
		};
		container.setConnectionFactory(connections);
		container.setTaskExecutor(inOrder);
		container.addMessageListener(realtime, new ChannelTopic(RedisRealtime.CHANNEL));
		return container;
	}

}
