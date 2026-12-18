import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Position } from "./api";
import Root from "./Root";

// A guest's case moves into an account: from the receipt through "Skapa konto" or "Logga in" to
// Mina ärenden (POST /api/cases/{id}/claim, docs/api-cases.md).
vi.mock("./PinMap", () => ({
  default: ({ onChange }: { onChange: (position: Position) => void }) => (
    <button type="button" onClick={() => onChange({ latitude: 59.3, longitude: 18.1 })}>
      karta
    </button>
  ),
}));

const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const CLAIM = `POST /api/cases/${id}/claim`;
const reported = (status: string) => ({
  id,
  title: "Trasig gatlykta",
  category: "Gatubelysning",
  description: "Gatlyktan lyser inte.",
  latitude: 57.7066,
  longitude: 11.9668,
  imageKey: "00000000-0000-4000-8000-000000000001",
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const problem = (status: number, body: object) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

type Handler = (init: RequestInit | undefined) => Response;
let routes: Record<string, Handler>;
let loggedIn: "CITIZEN" | "STAFF" | null;
let claimed: boolean;
const fetchMock = vi.fn<typeof fetch>(async (url, init) => {
  const key = `${init?.method ?? "GET"} ${String(url)}`;
  const handler = routes[key];
  if (!handler) throw new Error(`unexpected ${key}`);
  return handler(init);
});
const calls = (key: string) =>
  fetchMock.mock.calls.filter(([url, init]) => `${init?.method ?? "GET"} ${String(url)}` === key);

beforeEach(() => {
  loggedIn = null;
  claimed = false;
  const account = () => ({ email: "anna@example.se", role: loggedIn });
  routes = {
    "GET /api/auth/csrf": () => new Response(null, { status: 204 }),
    "GET /api/me": () => (loggedIn ? Response.json(account()) : problem(401, { title: "Inte inloggad" })),
    "POST /api/images/analyze": () =>
      Response.json({
        objectKey: "00000000-0000-4000-8000-000000000001",
        capturedAt: null,
        location: { source: "EXIF", latitude: 57.7066, longitude: 11.9668, accuracyMeters: null },
        suggestion: {
          title: "Trasig gatlykta",
          description: "Gatlyktan lyser inte.",
          category: "Gatubelysning",
          isIssue: true,
        },
      }),
    "POST /api/municipalities/lookup": () => Response.json({ code: "1480", name: "Göteborg" }),
    "POST /api/recipients/lookup": () =>
      Response.json({ name: "Göteborg", roadOwner: null, roadNumber: null }),
    "POST /api/cases": () => Response.json(reported("DRAFT"), { status: 201 }),
    [`POST /api/cases/${id}/verification`]: () => new Response(null, { status: 202 }),
    [`POST /api/cases/${id}/verification/confirm`]: () => Response.json(reported("SENT")),
    "POST /api/auth/register": () => {
      loggedIn = "CITIZEN";
      return Response.json(account(), { status: 201 });
    },
    "POST /api/auth/login": () => {
      loggedIn = "CITIZEN";
      return Response.json(account());
    },
    [CLAIM]: () => {
      claimed = true;
      return Response.json(reported("SENT"));
    },
    "GET /api/me/cases": () => Response.json(claimed ? [reported("SENT")] : []),
    "GET /api/staff/cases/needs-attention": () => Response.json([]),
  };
  fetchMock.mockClear();
  window.sessionStorage.clear();
  vi.stubGlobal("fetch", fetchMock);
  vi.stubGlobal("scrollTo", vi.fn());
  Object.assign(URL, { createObjectURL: () => "blob:photo", revokeObjectURL: vi.fn() });
  window.history.replaceState(null, "", "/");
});
afterEach(() => {
  vi.unstubAllGlobals();
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
});

/** A guest reports a case and stands on the receipt. */
async function reportAsGuest() {
  render(<Root />);
  await within(screen.getByRole("banner")).findByRole("link", { name: "Logga in" });
  fireEvent.change(screen.getByLabelText("Välj bild"), {
    target: { files: [new File(["x"], "IMG_0001.jpg", { type: "image/jpeg" })] },
  });
  await within(screen.getByRole("group", { name: "Skickas till" })).findByText("Göteborg");
  fireEvent.change(screen.getByLabelText("Förnamn"), { target: { value: "Anna" } });
  fireEvent.change(screen.getByLabelText("Efternamn"), { target: { value: "Andersson" } });
  fireEvent.change(screen.getByLabelText("E-post"), { target: { value: "anna@example.se" } });
  fireEvent.click(screen.getByRole("button", { name: "Skicka" }));
  fireEvent.change(await screen.findByLabelText("Kod från mejlet"), { target: { value: "042917" } });
  fireEvent.click(screen.getByRole("button", { name: "Bekräfta och skicka" }));
  await screen.findByRole("heading", { name: "Tack! Din felanmälan är mottagen" });
}
const offer = () => screen.getByRole("region", { name: "Spara ärendet på ditt konto" });

function fillInTheAccount() {
  fireEvent.change(screen.getByLabelText("E-post"), { target: { value: "anna@example.se" } });
  fireEvent.change(screen.getByLabelText("Lösenord"), {
    target: { value: "korrekt häst batteri" },
  });
}

describe("the guest's receipt", () => {
  it("offers Skapa konto and Logga in", async () => {
    await reportAsGuest();

    expect(within(offer()).getByRole("link", { name: "Skapa konto" })).toHaveAttribute(
      "href",
      "/skapa-konto",
    );
    expect(within(offer()).getByText(/Har du redan konto\?/)).toBeInTheDocument();
    expect(within(offer()).getByRole("link", { name: "Logga in" })).toHaveAttribute(
      "href",
      "/logga-in",
    );
  });

  it("moves the case into the new account after Skapa konto", async () => {
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Skapa konto" }));
    fillInTheAccount();
    fireEvent.click(screen.getByRole("button", { name: "Skapa konto" }));

    expect(await screen.findByText("Ärendet har lagts till på ditt konto.")).toBeInTheDocument();
    expect(window.location.pathname).toBe("/mina-arenden");
    expect(calls(CLAIM)).toHaveLength(1);
    expect(calls(CLAIM)[0][1]?.body).toBeUndefined();
    const list = await screen.findByRole("list", { name: "Dina ärenden" });
    expect(within(list).getByText("Trasig gatlykta")).toBeInTheDocument();
  });

  it("moves the case into an existing account after Logga in", async () => {
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Logga in" }));
    fillInTheAccount();
    fireEvent.click(screen.getByRole("button", { name: "Logga in" }));

    expect(await screen.findByText("Ärendet har lagts till på ditt konto.")).toBeInTheDocument();
    expect(window.location.pathname).toBe("/mina-arenden");
    expect(calls(CLAIM)).toHaveLength(1);
    const list = await screen.findByRole("list", { name: "Dina ärenden" });
    expect(within(list).getByText("Trasig gatlykta")).toBeInTheDocument();
  });

  it("carries only the case id through the login, never a key", async () => {
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Logga in" }));

    const kept = Object.keys(window.sessionStorage).map((key) => window.sessionStorage.getItem(key));
    expect(kept).toEqual([id]);
  });

  it("still logs in and says so honestly when the claim fails", async () => {
    routes[CLAIM] = () => problem(404, { title: "Ärendet finns inte" });
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Logga in" }));
    fillInTheAccount();
    fireEvent.click(screen.getByRole("button", { name: "Logga in" }));

    expect(
      await screen.findByText(
        "Du är inloggad, men ärendet kunde inte läggas till på ditt konto. Det går fortfarande att öppna i den här webbläsaren.",
      ),
    ).toBeInTheDocument();
    expect(window.location.pathname).toBe("/mina-arenden");
    expect(screen.queryByText("Ärendet har lagts till på ditt konto.")).not.toBeInTheDocument();
    expect(await screen.findByText("Du har inga ärenden ännu")).toBeInTheDocument();
  });

  it("claims once: a later login in the same tab does not claim again", async () => {
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Logga in" }));
    fillInTheAccount();
    fireEvent.click(screen.getByRole("button", { name: "Logga in" }));
    await screen.findByText("Ärendet har lagts till på ditt konto.");

    expect(Object.keys(window.sessionStorage)).toHaveLength(0);
  });

  it("does not claim for staff, who land in Personal", async () => {
    routes["POST /api/auth/login"] = () => {
      loggedIn = "STAFF";
      return Response.json({ email: "staff@example.se", role: "STAFF" });
    };
    await reportAsGuest();
    fireEvent.click(within(offer()).getByRole("link", { name: "Logga in" }));
    fillInTheAccount();
    fireEvent.click(screen.getByRole("button", { name: "Logga in" }));

    await screen.findByRole("heading", { name: "Ärenden som behöver åtgärd" });
    expect(calls(CLAIM)).toHaveLength(0);
  });
});

describe("the report form", () => {
  it("tells a logged-out user to log in first to keep the case on the account", async () => {
    render(<Root />);

    const line = await screen.findByText(/först, så sparas ärendet på ditt konto\./);
    expect(line).toHaveTextContent("Logga in först, så sparas ärendet på ditt konto.");
    expect(within(line).getByRole("link", { name: "Logga in" })).toHaveAttribute("href", "/logga-in");
  });

  it("does not say so to a logged-in citizen", async () => {
    loggedIn = "CITIZEN";
    render(<Root />);

    await waitFor(() =>
      expect(screen.getByRole("link", { name: "Mina ärenden" })).toBeInTheDocument(),
    );
    expect(screen.queryByText(/först, så sparas ärendet/)).not.toBeInTheDocument();
  });
});
