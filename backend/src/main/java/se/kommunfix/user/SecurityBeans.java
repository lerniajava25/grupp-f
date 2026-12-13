package se.kommunfix.user;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/**
 * Security beans that do not need a web server, shared by the filter chain ({@link
 * SecurityConfiguration}, which imports this class, so controller slice tests get it too) and by
 * {@link LoginSessions}.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CookieProperties.class)
class SecurityBeans {

    /** The CSRF token cookie name the frontend reads; the header is {@code X-XSRF-TOKEN}. */
    static final String CSRF_COOKIE = "XSRF-TOKEN";

    /**
     * The CSRF token in a cookie the frontend can read (by design not HttpOnly), SameSite=Strict,
     * Secure by default.
     */
    @Bean
    CsrfTokenRepository csrfTokenRepository(CookieProperties cookies) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieName(CSRF_COOKIE);
        repository.setCookieCustomizer(
                cookie -> cookie.path("/").sameSite("Strict").secure(cookies.secure()));
        return repository;
    }

    /** Where a login is kept: the session (and the request, for the current request). */
    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }
}
