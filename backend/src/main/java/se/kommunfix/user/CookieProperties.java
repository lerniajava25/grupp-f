package se.kommunfix.user;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings for every cookie the backend sets (session, CSRF token, case key).
 *
 * @param secure send cookies over HTTPS only. On by default ({@code KOMMUNFIX_COOKIE_SECURE}), so
 *     production cannot forget it; Chrome and Firefox accept Secure cookies on http://localhost.
 * @param caseKeyMaxAge how long an anonymous reporter's case-key cookie lives (D2: 30 days)
 */
@Validated
@ConfigurationProperties("kommunfix.cookie")
public record CookieProperties(boolean secure, @NotNull Duration caseKeyMaxAge) {}
