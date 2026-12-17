import { afterEach, describe, expect, it } from "vitest";
import { csrfToken, withCsrf } from "./csrf";

const setCookie = (value: string) => (document.cookie = value);
afterEach(() => setCookie("XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/"));

describe("the CSRF token", () => {
  it("is read from the XSRF-TOKEN cookie at the moment of the request", () => {
    setCookie("XSRF-TOKEN=first");
    expect(csrfToken()).toBe("first");
    setCookie("XSRF-TOKEN=second");
    expect(csrfToken()).toBe("second");
  });

  it("goes as X-XSRF-TOKEN on an unsafe request, next to the other headers", () => {
    setCookie("XSRF-TOKEN=abc");

    expect(
      withCsrf({ method: "POST", headers: { "Content-Type": "application/json" } }).headers,
    ).toEqual({ "Content-Type": "application/json", "X-XSRF-TOKEN": "abc" });
  });

  it("is not sent on a GET", () => {
    setCookie("XSRF-TOKEN=abc");

    expect(withCsrf({}).headers).toBeUndefined();
  });

  it("leaves the request as it was when there is no token", () => {
    const init = { method: "POST" };

    expect(withCsrf(init)).toBe(init);
  });
});
