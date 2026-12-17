package se.kommunfix.user;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Who may call which endpoint (docs/security.md, docs/api-accounts.md). Every endpoint that existed
 * before login stays open to anonymous callers; everything not listed is denied.
 *
 * <p>CSRF: Spring's protection with the single-page-app token handling ({@code XSRF-TOKEN} cookie,
 * {@code X-XSRF-TOKEN} header), required where the browser sends a credential by itself: every
 * unsafe request to {@code /api/auth/**} (login CSRF) and every unsafe request that carries the
 * session cookie. A request without any cookie carries no authority an attacker could borrow, so
 * anonymous reporting works without a token. The case-key cookie relies on {@code SameSite=Strict}.
 *
 * <p>No form login, no HTTP Basic and no request cache: an anonymous request never creates a
 * session. 401, 403 and firewall refusals are problem responses with fixed text. Has no repository
 * dependencies, so controller slice tests can import it. Only in a servlet web application (a
 * non-web start, e.g. KommunFixApplicationTest, has no HttpSecurity).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import(SecurityBeans.class)
public class SecurityConfiguration {

    /** The session cookie's name ({@code server.servlet.session.cookie.name}). */
    public static final String SESSION_COOKIE = "KF_SESSION";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, CsrfTokenRepository csrfTokens, SecurityContextRepository contexts)
            throws Exception {
        http.authorizeHttpRequests(requests ->
                        requests.requestMatchers("/error")
                                .permitAll()
                                // Accounts.
                                .requestMatchers(HttpMethod.GET, "/api/auth/csrf")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/auth/register",
                                        "/api/auth/login",
                                        "/api/auth/logout")
                                .permitAll()
                                .requestMatchers("/api/staff/**")
                                .hasRole(Role.STAFF.name())
                                .requestMatchers(HttpMethod.GET, "/api/me/cases")
                                .hasRole(Role.CITIZEN.name())
                                .requestMatchers(HttpMethod.GET, "/api/me")
                                .authenticated()
                                // Everything that existed before login, as before.
                                .requestMatchers(HttpMethod.GET, "/api/health")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/actuator/health")
                                .permitAll()
                                .requestMatchers("/api/images/**")
                                .permitAll()
                                .requestMatchers("/api/municipalities/**")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/recipients/lookup")
                                .permitAll()
                                // Moving an anonymous case into an account: a citizen's own
                                // action. The case key is checked by the endpoint.
                                .requestMatchers(HttpMethod.POST, "/api/cases/*/claim")
                                .hasRole(Role.CITIZEN.name())
                                .requestMatchers("/api/cases", "/api/cases/**")
                                .permitAll()
                                // Swagger is removed (#55): open, so that these answer 404 like
                                // any path nothing serves, never a hint that they need a login.
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/swagger-ui.html",
                                        "/swagger-ui/**",
                                        "/v3/api-docs",
                                        "/v3/api-docs/**",
                                        "/v3/api-docs.yaml")
                                .permitAll()
                                // Endpoints that exist only in tests (ForwardedProtoTest); no
                                // production controller is mapped here, so it is 404 in the app.
                                .requestMatchers(HttpMethod.GET, "/test-only/**")
                                .permitAll()
                                .anyRequest()
                                .denyAll())
                .csrf(csrf ->
                        csrf.spa()
                                .csrfTokenRepository(csrfTokens)
                                .requireCsrfProtectionMatcher(csrfRequired()))
                .securityContext(context -> context.securityContextRepository(contexts))
                .exceptionHandling(errors ->
                        errors.authenticationEntryPoint(notLoggedIn())
                                .accessDeniedHandler(denied()))
                .logout(logout ->
                        logout.logoutUrl("/api/auth/logout")
                                .logoutSuccessHandler(
                                        new HttpStatusReturningLogoutSuccessHandler(
                                                HttpStatus.NO_CONTENT))
                                .deleteCookies(SESSION_COOKIE))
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

    private static AuthenticationEntryPoint notLoggedIn() {
        return (request, response, e) ->
                ProblemResponses.write(
                        response, 401, "Inte inloggad", "This endpoint needs a login.");
    }

    private static AccessDeniedHandler denied() {
        return (request, response, e) -> {
            if (e instanceof CsrfException) {
                ProblemResponses.write(
                        response,
                        403,
                        "Säkerhetstoken saknas",
                        "Send the XSRF-TOKEN cookie's value as the X-XSRF-TOKEN header.");
            } else {
                ProblemResponses.write(
                        response, 403, "Åtkomst nekad", "This account may not do this.");
            }
        };
    }
}
