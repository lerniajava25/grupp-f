package se.kommunfix.user;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Who may call which endpoint (docs/security.md). Every endpoint that existed before login stays
 * open to anonymous callers; everything not listed is denied.
 *
 * <p>CSRF: Spring's protection with the single-page-app token handling ({@code XSRF-TOKEN} cookie,
 * {@code X-XSRF-TOKEN} header), required where the browser sends a credential by itself: every
 * unsafe request to {@code /api/auth/**} (login CSRF) and every unsafe request that carries the
 * session cookie. A request without any cookie carries no authority an attacker could borrow, so
 * anonymous reporting works without a token. The case-key cookie relies on {@code SameSite=Strict}.
 *
 * <p>No form login, no HTTP Basic and no request cache: an anonymous request never creates a
 * session. Has no repository dependencies, so controller slice tests can import it. Only in a
 * servlet web application (a non-web start, e.g. KommunFixApplicationTest, has no HttpSecurity).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {

    /** The session cookie's name ({@code server.servlet.session.cookie.name}). */
    public static final String SESSION_COOKIE = "KF_SESSION";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(requests ->
                        requests.requestMatchers("/error")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/api/health")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/actuator/health")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/v3/api-docs",
                                        "/v3/api-docs/**",
                                        "/swagger-ui.html",
                                        "/swagger-ui/**")
                                .permitAll()
                                .requestMatchers("/api/images/**")
                                .permitAll()
                                .requestMatchers("/api/municipalities/**")
                                .permitAll()
                                .requestMatchers("/api/cases", "/api/cases/**")
                                .permitAll()
                                .anyRequest()
                                .denyAll())
                .csrf(csrf -> csrf.spa().requireCsrfProtectionMatcher(csrfRequired()))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .requestCache(cache -> cache.requestCache(new NullRequestCache()));
        return http.build();
    }

    /** A request the firewall refuses gets a 400 problem response that never echoes the path. */
    @Bean
    RequestRejectedHandler requestRejectedHandler() {
        return new ProblemRequestRejectedHandler();
    }

    /** Unsafe method, and either an auth endpoint or a request that carries the session cookie. */
    public static RequestMatcher csrfRequired() {
        return request ->
                !SAFE_METHODS.contains(request.getMethod())
                        && (request.getRequestURI().startsWith("/api/auth/")
                                || carriesSessionCookie(request));
    }

    private static boolean carriesSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie cookie : cookies) {
            if (SESSION_COOKIE.equals(cookie.getName())) {
                return true;
            }
        }
        return false;
    }
}
