package com.condoride.api;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.identity.application.StaffRole;
import com.condoride.api.platform.security.AccessTokens;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.method.PreAuthorizeAuthorizationManager;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Who may call what. {@code endpoint-access.txt} says it for every endpoint, one line each, so that a change of access
 * is a line in a review; a new endpoint fails here until its line is written. The other tests send real requests.
 */
@IntegrationTest
public class EndpointAccessTests {

	private static final Path LIST = Path.of("src", "test", "resources", "endpoint-access.txt");

	private static final String EVERYBODY = "everybody";

	private static final String SIGNED_IN = "signed in";

	private static final List<String> STAFF = Arrays.stream(StaffRole.values()).map(Enum::name).toList();

	private static final List<String> USERS = List.of("PASSENGER", "DRIVER");

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	RequestMappingHandlerMapping mappings;

	private record Endpoint(String method, String path) {

		static Endpoint of(String line) {
			String[] parts = line.split(" ");
			return new Endpoint(parts[0], parts[1]);
		}

		boolean isForStaff() {
			return path.startsWith("/admin/");
		}

		@Override
		public String toString() {
			return method + " " + path;
		}

	}

	/** What the annotations say is what the list says. With {@code ENDPOINT_ACCESS=write} in the environment it is written anew. */
	@Test
	void theListIsComplete() throws Exception {
		Map<String, String> open = new TreeMap<>(listed());
		open.values().removeIf(who -> !who.equals(EVERYBODY));
		String actual = endpoints().entrySet()
			.stream()
			.map(entry -> entry.getKey() + ": "
					+ (open.containsKey(entry.getKey().toString()) ? EVERYBODY : allowed(entry.getKey(), entry.getValue())))
			.collect(Collectors.joining("\n", "", "\n"));
		if ("write".equals(System.getenv("ENDPOINT_ACCESS"))) {
			Files.writeString(LIST, actual);
		}
		assertThat(actual).isEqualTo(Files.readString(LIST));
	}

	/** Nothing but the open endpoints answers without a token, or with one of the other side. */
	@Test
	void aTokenOfTheRightSideIsNeeded() throws Exception {
		SampleRequests samples = new SampleRequests(mvc);
		String staff = new StaffTokens(db, tokens).staffToken(STAFF.toArray(String[]::new));
		String user = user(USERS);
		List<String> wrong = new ArrayList<>();
		for (Map.Entry<String, String> line : listed().entrySet()) {
			Endpoint endpoint = Endpoint.of(line.getKey());
			if (!line.getValue().equals(EVERYBODY)) {
				expect(401, samples.to(endpoint.method(), endpoint.path()), endpoint + " without a token", wrong);
				expect(401, signed(samples, endpoint, endpoint.isForStaff() ? user : staff), endpoint + " from the other side",
						wrong);
			}
		}
		assertThat(wrong).isEmpty();
	}

	/** Everybody but the listed roles, all of them together, is refused. */
	@Test
	void theOtherRolesAreRefused() throws Exception {
		SampleRequests samples = new SampleRequests(mvc);
		StaffTokens staff = new StaffTokens(db, tokens);
		Map<String, String> bearers = new TreeMap<>();
		List<String> wrong = new ArrayList<>();
		for (Map.Entry<String, String> line : listed().entrySet()) {
			Endpoint endpoint = Endpoint.of(line.getKey());
			if (line.getValue().equals(EVERYBODY) || line.getValue().equals(SIGNED_IN)) {
				continue;
			}
			List<String> others = new ArrayList<>(endpoint.isForStaff() ? STAFF : USERS);
			others.removeAll(List.of(line.getValue().split(", ")));
			if (others.isEmpty()) {
				continue;
			}
			String bearer = bearers.computeIfAbsent(others.toString(),
					roles -> endpoint.isForStaff() ? staff.staffToken(others.toArray(String[]::new)) : user(others));
			expect(403, signed(samples, endpoint, bearer), endpoint + " as " + others, wrong);
		}
		assertThat(wrong).isEmpty();
	}

	private void expect(int status, MockHttpServletRequestBuilder request, String what, List<String> wrong)
			throws Exception {
		var response = mvc.perform(request).andReturn().getResponse();
		if (response.getStatus() != status) {
			wrong.add(what + ": " + response.getStatus() + " " + response.getContentAsString(StandardCharsets.UTF_8));
		}
	}

	private static MockHttpServletRequestBuilder signed(SampleRequests samples, Endpoint endpoint, String bearer) {
		return samples.to(endpoint.method(), endpoint.path()).header(HttpHeaders.AUTHORIZATION, bearer);
	}

	private String user(List<String> roles) {
		return "Bearer " + tokens.issueForUser(UUID.randomUUID(), roles).value();
	}

	/** Method and path, and who may call it. */
	public static Map<String, String> listed() throws Exception {
		Map<String, String> lines = new TreeMap<>();
		for (String line : Files.readAllLines(LIST)) {
			String[] parts = line.split(": ");
			lines.put(parts[0], parts[1]);
		}
		return lines;
	}

	private Map<Endpoint, HandlerMethod> endpoints() {
		Map<Endpoint, HandlerMethod> found = new TreeMap<>(
				java.util.Comparator.comparing(Endpoint::path).thenComparing(Endpoint::method));
		mappings.getHandlerMethods().forEach((mapping, handler) -> {
			for (String path : mapping.getPatternValues()) {
				boolean ours = handler.getBeanType().getPackageName().startsWith("com.condoride")
						&& !path.startsWith("/v1/test/") && !path.startsWith("/dev/");
				if (ours) {
					mapping.getMethodsCondition()
						.getMethods()
						.forEach(method -> found.put(new Endpoint(method.name(), path), handler));
				}
			}
		});
		return found;
	}

	private static String allowed(Endpoint endpoint, HandlerMethod handler) {
		boolean checked = AnnotatedElementUtils.hasAnnotation(handler.getMethod(), PreAuthorize.class)
				|| AnnotatedElementUtils.hasAnnotation(handler.getBeanType(), PreAuthorize.class);
		if (!checked) {
			return SIGNED_IN;
		}
		var manager = new PreAuthorizeAuthorizationManager();
		var call = new SimpleMethodInvocation(handler.getBean(), handler.getMethod());
		return Stream.of(endpoint.isForStaff() ? STAFF : USERS).flatMap(List::stream).filter(role -> {
			var person = new TestingAuthenticationToken("somebody", "", "ROLE_" + role);
			return manager.authorize(() -> person, call).isGranted();
		}).collect(Collectors.joining(", "));
	}

}
