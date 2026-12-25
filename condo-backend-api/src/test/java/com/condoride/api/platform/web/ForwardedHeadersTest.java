package com.condoride.api.platform.web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.stream.Stream;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The client address behind a load balancer (application.yaml {@code server.forward-headers-strategy: native},
 * {@code condoride.network.trusted-proxies}). MockMvc skips Tomcat's valves, so this starts a real embedded Tomcat
 * with the application's own configuration file and a servlet that echoes {@code getRemoteAddr()}.
 */
class ForwardedHeadersTest {

	@Test
	void xForwardedForIsIgnoredWhenNoProxyIsTrusted() throws Exception {
		try (ConfigurableApplicationContext app = start()) {
			assertThat(remoteAddr(app, "203.0.113.7")).isEqualTo("127.0.0.1");
		}
	}

	@Test
	void aTrustedProxyPassesOnTheClientAddress() throws Exception {
		try (ConfigurableApplicationContext app = start("condoride.network.trusted-proxies=127.0.0.0/8")) {
			assertThat(remoteAddr(app, "203.0.113.7")).isEqualTo("203.0.113.7");
			// A client cannot prepend a made-up address: the nearest hop that is not a trusted proxy counts.
			assertThat(remoteAddr(app, "198.51.100.9, 203.0.113.7")).isEqualTo("203.0.113.7");
		}
	}

	@Test
	void anUntrustedPeerCannotSpoofTheHeader() throws Exception {
		try (ConfigurableApplicationContext app = start("condoride.network.trusted-proxies=10.0.0.0/8")) {
			assertThat(remoteAddr(app, "203.0.113.7")).isEqualTo("127.0.0.1");
		}
	}

	/** Command-line arguments, so they override application.yaml (a random port, never the usual 8095). */
	private static ConfigurableApplicationContext start(String... properties) {
		String[] args = Stream.concat(Stream.of("server.port=0"), Stream.of(properties))
			.map(property -> "--" + property)
			.toArray(String[]::new);
		return new SpringApplicationBuilder(EchoApp.class).web(WebApplicationType.SERVLET).run(args);
	}

	private static String remoteAddr(ConfigurableApplicationContext app, String forwardedFor)
			throws IOException, InterruptedException {
		int port = ((WebServerApplicationContext) app).getWebServer().getPort();
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo"))
				.header("X-Forwarded-For", forwardedFor)
				.build();
			return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
		}
	}

	/** Not a {@code @SpringBootConfiguration}: integration tests in this package must keep finding the real one. */
	@Configuration(proxyBeanMethods = false)
	@ImportAutoConfiguration(TomcatServletWebServerAutoConfiguration.class)
	static class EchoApp {

		@Bean
		ServletRegistrationBean<HttpServlet> echo() {
			return new ServletRegistrationBean<>(new HttpServlet() {

				@Override
				protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
					response.getWriter().write(request.getRemoteAddr());
				}

			}, "/echo");
		}

	}

}
