package com.condoride.api.platform.security;

import java.io.IOException;
import java.util.UUID;

import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.ProblemResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * While a staff member uses a temporary password, every {@code /admin/v1} call is refused except sign-in, sign-out,
 * their own profile and the password change. New endpoints are therefore closed without doing anything.
 */
class StaffPasswordGate extends OncePerRequestFilter {

	private static final RequestMatcher OPEN = new OrRequestMatcher(open(HttpMethod.GET, "/admin/v1/me"),
			open(HttpMethod.POST, "/admin/v1/me/password"), open(HttpMethod.POST, "/admin/v1/auth/**"));

	private final StaffSessionCheck staff;

	private final ProblemResponseWriter problems;

	StaffPasswordGate(StaffSessionCheck staff, ProblemResponseWriter problems) {
		this.staff = staff;
		this.problems = problems;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
				&& !OPEN.matches(request) && staff.mustChangePassword(UUID.fromString(jwt.getToken().getSubject()))) {
			problems.write(response, ErrorCode.FORBIDDEN, "problem.staff.passwordChangeRequired");
			return;
		}
		chain.doFilter(request, response);
	}

	private static RequestMatcher open(HttpMethod method, String pattern) {
		return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
	}

}
