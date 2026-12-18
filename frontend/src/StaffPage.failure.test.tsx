import { fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import Root from "./Root";

// Personal shows why each case's last delivery failed ("Senaste fel"): the backend stores a short
// code (docs/api-cases.md), the Swedish text is here.
vi.mock("./PinMap", () => ({ default: () => <div /> }));

const found = (number: number, title: string, lastFailure: string | null | undefined, extra = {}) => ({
  id: `${number}${number}${number}${number}${number}${number}${number}${number}-1111-4111-8111-111111111111`,
  title,
  category: "Gatubelysning",
  municipality: { code: "1480", name: "Göteborg" },
  createdAt: "2026-12-06T10:00:00Z",
  attemptsStarted: 1,
  lastEventAt: "2026-12-06T12:41:12Z",
  reason: "DELIVERY_GAVE_UP",
  ...(lastFailure === undefined ? {} : { lastFailure }),
  ...extra,
});
const cases = [
  found(1, "Potthål i körbanan på Storgatan", "RECIPIENT_REJECTED"),
  found(2, "Trasig gatlykta vid Möllevångstorget", "ATTEMPTS_EXHAUSTED", { attemptsStarted: 5 }),
  found(3, "Nedfallet träd över cykelbanan", "IMAGE_MISSING"),
  found(4, "Översvämmad gångväg vid hamnen", "NO_MUNICIPALITY", {
    municipality: null,
    attemptsStarted: 0,
    reason: "NO_MUNICIPALITY",
  }),
  found(5, "Klotter på busskuren", "DELIVERY_REJECTED"),
  found(6, "Skylt som lutar", "SOMETHING_NEW"),
  found(7, "Äldre ärende", null),
  found(8, "Ännu äldre ärende", undefined),
];

let routes: Record<string, () => Response>;
beforeEach(() => {
  routes = {
    "GET /api/auth/csrf": () => new Response(null, { status: 204 }),
    "GET /api/me": () => Response.json({ email: "staff@example.se", role: "STAFF" }),
    "GET /api/staff/cases/needs-attention": () => Response.json(cases),
  };
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(async (url, init) => {
      const handler = routes[`${init?.method ?? "GET"} ${String(url)}`];
      if (!handler) throw new Error(`unexpected ${String(url)}`);
      return handler();
    }),
  );
  vi.stubGlobal("scrollTo", vi.fn());
  window.history.replaceState(null, "", "/personal");
});
afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

const row = async (title: string) => (await screen.findByText(title)).closest("tr") as HTMLElement;
const failure = (within_: HTMLElement) => within(within_).queryByText("Senaste fel")?.parentElement;

it.each([
  ["Potthål i körbanan på Storgatan", "Mottagaren avvisade adressen."],
  ["Trasig gatlykta vid Möllevångstorget", "Alla automatiska försök misslyckades."],
  ["Nedfallet träd över cykelbanan", "Bilden saknas i lagringen."],
  ["Översvämmad gångväg vid hamnen", "Ingen kommun hittades för platsen."],
  ["Klotter på busskuren", "Mottagarens e-postserver avvisade meddelandet."],
  ["Skylt som lutar", "Okänt fel."],
])("shows the last failure of %s in Swedish", async (title, text) => {
  render(<Root />);

  expect(failure(await row(title))).toHaveTextContent(`Senaste fel${text}`);
});

it("never shows the code itself", async () => {
  render(<Root />);
  await row("Skylt som lutar");

  expect(document.body).not.toHaveTextContent(/RECIPIENT_REJECTED|IMAGE_MISSING|SOMETHING_NEW/);
});

it.each(["Äldre ärende", "Ännu äldre ärende"])(
  "shows no last failure for %s, a case from before the reasons were stored",
  async (title) => {
    render(<Root />);
    const old = await row(title);

    expect(failure(old)).toBeUndefined();
    expect(within(old).getByText("Leveransen misslyckades efter 1 försök.")).toBeInTheDocument();
  },
);

it("says that the case without a municipality cannot be sent again (409)", async () => {
  routes[`POST /api/staff/cases/${cases[3].id}/resend`] = () =>
    new Response(
      JSON.stringify({ title: "Ärendet kan inte skickas igen", reason: "NO_MUNICIPALITY" }),
      { status: 409, headers: { "Content-Type": "application/problem+json" } },
    );
  render(<Root />);
  const nowhere = await row("Översvämmad gångväg vid hamnen");

  fireEvent.click(within(nowhere).getByRole("button", { name: /Skicka igen/ }));
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", { name: "Skicka igen" }),
  );

  expect(await within(nowhere).findByRole("alert")).toHaveTextContent(
    "Ärendet saknar kommun och kan inte skickas.",
  );
});
