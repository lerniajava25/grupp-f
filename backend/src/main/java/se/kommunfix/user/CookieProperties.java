package se.kommunfix.user;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for every cookie the backend sets (session, CSRF token, case key).
 *
 * @param secure send cookies over HTTPS only. On by default ({@code KOMMUNFIX_COOKIE_SECURE}), so
 *     production cannot forget it; Chrome and Firefox accept Secure cookies on http://localhost.
 */
@ConfigurationProperties("kommunfix.cookie")
public record CookieProperties(boolean secure) {}
