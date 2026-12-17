import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import Root from "./Root";

vi.mock("./PinMap", () => ({ default: () => <div /> }));

type Handler = (init: RequestInit | undefined) => Response | Promise<Response>;
let routes: Record<string, Handler>;
const fetchMock = vi.fn<typeof fetch>(async (url, init) => {
  const key = `${init?.method ?? "GET"} ${String(url)}`;
  const handler = routes[key];
  if (!handler) throw new Error(`unexpected ${key}`);
  return handler(init);
});
const problem = (status: number, body: object) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });
const notLoggedIn = () => problem(401, { title: "Inte inloggad" });

function at(path: string) {
  window.history.replaceState(null, "", path);
  return render(<Root />);
}
/** The top bar as it is now: pages may replace it when the login state arrives. */
const bar = () => screen.getByRole("banner");
const calls = (key: string) =>
  fetchMock.mock.calls.filter(([url, init]) => `${init?.method ?? "GET"} ${String(url)}` === key);

const needsAttention = [
  {
    id: "11111111-1111-4111-8111-111111111111",
    title: "Trasig gatlykta",
    category: "Gatubelysning",
    municipality: { code: "1480", name: "Göteborg" },
    createdAt: "2026-12-06T10:00:00Z",
    attemptsStarted: 5,
    lastEventAt: "2026-12-06T12:41:12Z",
    reason: "DELIVERY_GAVE_UP",
  },
  {
    id: "22222222-2222-4222-8222-222222222222",
    title: "Översvämmad gångväg",
    category: "Vatten och avlopp",
    municipality: null,
    createdAt: "2026-12-03T17:05:00Z",
    attemptsStarted: 0,
    lastEventAt: "2026-12-03T17:05:00Z",
    reason: "NO_MUNICIPALITY",
  },
];

beforeEach(() => {
  routes = { "GET /api/auth/csrf": () => new Response(null, { status: 204 }) };
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
  vi.stubGlobal("scrollTo", vi.fn());
});
afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState(null, "", "/");
});

describe("the top bar", () => {
  it("offers Logga in to someone who is not logged in", async () => {
    routes["GET /api/me"] = notLoggedIn;
    at("/");

    await waitFor(() =>
      expect(within(bar()).getByRole("link", { name: "Logga in" })).toHaveAttribute(
        "href",
        "/logga-in",
      ),
    );
  });

  it("offers Mina ärenden and Logga ut to a citizen", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "anna@example.se", role: "CITIZEN" });
    at("/");

    await waitFor(() =>
      expect(within(bar()).getByRole("link", { name: "Mina ärenden" })).toBeInTheDocument(),
    );
    expect(within(bar()).getByRole("button", { name: "Logga ut" })).toBeInTheDocument();
    expect(within(bar()).getByRole("button", { name: "Meny" })).toHaveAttribute(
      "aria-expanded",
      "false",
    );
    expect(within(bar()).queryByText("Personal")).not.toBeInTheDocument();
  });

  it("is the dark staff bar with the Personal tag for staff", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "staff@example.se", role: "STAFF" });
    routes["GET /api/staff/cases/needs-attention"] = () => Response.json([]);
    at("/personal");

    await screen.findByRole("heading", { name: "Ärenden som behöver åtgärd" });
    expect(within(bar()).getByRole("link", { name: "Personal" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(bar()).toHaveClass("kf-topbar--staff");
    expect(within(bar()).getByText("Personal", { selector: ".kf-stafftag" })).toBeInTheDocument();
  });

  it("logs out and goes back to the report form", async () => {
    let loggedIn = true;
    routes["GET /api/me"] = () =>
      loggedIn ? Response.json({ email: "anna@example.se", role: "CITIZEN" }) : notLoggedIn();
    routes["GET /api/me/cases"] = () => Response.json([]);
    routes["POST /api/auth/logout"] = () => {
      loggedIn = false;
      return new Response(null, { status: 204 });
    };
    at("/mina-arenden");
    await screen.findByText("Du har inga ärenden ännu");

    fireEvent.click(within(bar()).getByRole("button", { name: "Logga ut" }));

    await waitFor(() =>
      expect(within(bar()).getByRole("link", { name: "Logga in" })).toBeInTheDocument(),
    );
    expect(window.location.pathname).toBe("/");
    expect(calls("POST /api/auth/logout")).toHaveLength(1);
  });
});

describe("Logga in", () => {
  function logIn(role: "CITIZEN" | "STAFF") {
    let loggedIn = false;
    routes["GET /api/me"] = () =>
      loggedIn ? Response.json({ email: "anna@example.se", role }) : notLoggedIn();
    routes["POST /api/auth/login"] = () => {
      loggedIn = true;
      return Response.json({ email: "anna@example.se", role });
    };
    routes["GET /api/me/cases"] = () => Response.json([]);
    routes["GET /api/staff/cases/needs-attention"] = () => Response.json([]);
  }

  async function fillIn() {
    fireEvent.change(await screen.findByLabelText("E-post"), {
      target: { value: "anna@example.se" },
    });
    fireEvent.change(screen.getByLabelText("Lösenord"), {
      target: { value: "korrekt häst batteri" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Logga in" }));
  }

  it("takes a citizen to Mina ärenden, as /api/me says", async () => {
    logIn("CITIZEN");
    at("/logga-in");
    await fillIn();

    expect(await screen.findByRole("heading", { name: "Mina ärenden" })).toBeInTheDocument();
    expect(window.location.pathname).toBe("/mina-arenden");
  });

  it("takes staff to the staff list", async () => {
    logIn("STAFF");
    at("/logga-in");
    await fillIn();

    expect(
      await screen.findByRole("heading", { name: "Ärenden som behöver åtgärd" }),
    ).toBeInTheDocument();
    expect(window.location.pathname).toBe("/personal");
  });

  it("says only that the email or password is wrong", async () => {
    routes["GET /api/me"] = notLoggedIn;
    routes["POST /api/auth/login"] = () => problem(401, { title: "Inloggningen misslyckades" });
    at("/logga-in");
    await fillIn();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Fel e-post eller lösenord. Efter 5 misslyckade försök låses kontot i 15 minuter.",
    );
    expect(window.location.pathname).toBe("/logga-in");
  });

  it("sends the CSRF token", async () => {
    document.cookie = "XSRF-TOKEN=token-1";
    logIn("CITIZEN");
    at("/logga-in");
    await fillIn();
    await screen.findByRole("heading", { name: "Mina ärenden" });

    const [, init] = calls("POST /api/auth/login")[0];
    expect(init?.headers).toMatchObject({ "X-XSRF-TOKEN": "token-1" });
    document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
  });

  it("shows and hides the password", async () => {
    routes["GET /api/me"] = notLoggedIn;
    at("/logga-in");
    const password = await screen.findByLabelText("Lösenord");
    const show = screen.getByRole("button", { name: "Visa lösenordet" });

    fireEvent.click(show);
    expect(password).toHaveAttribute("type", "text");
    expect(show).toHaveAttribute("aria-pressed", "true");
    fireEvent.click(show);
    expect(password).toHaveAttribute("type", "password");
  });
});

describe("Skapa konto", () => {
  it("logs the new citizen in and shows the empty Mina ärenden", async () => {
    let registered = false;
    routes["GET /api/me"] = () =>
      registered ? Response.json({ email: "ny@example.se", role: "CITIZEN" }) : notLoggedIn();
    routes["POST /api/auth/register"] = () => {
      registered = true;
      return Response.json({ email: "ny@example.se", role: "CITIZEN" }, { status: 201 });
    };
    routes["GET /api/me/cases"] = () => Response.json([]);
    at("/skapa-konto");

    fireEvent.change(await screen.findByLabelText("E-post"), { target: { value: "ny@example.se" } });
    const create = screen.getByRole("button", { name: "Skapa konto" });
    fireEvent.change(screen.getByLabelText("Lösenord"), { target: { value: "för kort" } });
    expect(screen.getByText("8 av minst 12 tecken")).toBeInTheDocument();
    expect(create).toBeDisabled();
    fireEvent.change(screen.getByLabelText("Lösenord"), {
      target: { value: "korrekt häst batteri" },
    });
    fireEvent.click(create);

    expect(await screen.findByText("Du har inga ärenden ännu")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Gör en felanmälan" })).toHaveAttribute("href", "/");
  });

  it("says when the email already has an account", async () => {
    routes["GET /api/me"] = notLoggedIn;
    routes["POST /api/auth/register"] = () =>
      problem(409, { title: "E-postadressen används redan" });
    at("/skapa-konto");

    fireEvent.change(await screen.findByLabelText("E-post"), { target: { value: "a@example.se" } });
    fireEvent.change(screen.getByLabelText("Lösenord"), {
      target: { value: "korrekt häst batteri" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Skapa konto" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("E-postadressen används redan");
  });
});

describe("Mina ärenden", () => {
  it("lists the citizen's cases with their status", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "anna@example.se", role: "CITIZEN" });
    routes["GET /api/me/cases"] = () =>
      Response.json([
        {
          id: "33333333-3333-4333-8333-333333333333",
          title: "Potthål i vägbanan",
          category: "Gator och vägar",
          description: "Ett hål.",
          latitude: 57.7,
          longitude: 11.9,
          imageKey: "00000000-0000-4000-8000-000000000001",
          status: "SENT",
          createdAt: "2026-12-16T13:12:00Z",
          municipality: { code: "1480", name: "Göteborg" },
          recipient: { name: "Göteborg", roadOwner: "MUNICIPAL", roadNumber: null },
        },
      ]);
    at("/mina-arenden");

    const list = await screen.findByRole("list", { name: "Dina ärenden" });
    expect(within(list).getByText("Potthål i vägbanan")).toBeInTheDocument();
    expect(within(list).getByText("Skickat till kommunen")).toBeInTheDocument();
    expect(within(list).getByText(/Göteborg · 16 dec/)).toBeInTheDocument();
  });

  it("sends someone who is not logged in to Logga in", async () => {
    routes["GET /api/me"] = notLoggedIn;
    at("/mina-arenden");

    expect(await screen.findByRole("heading", { name: "Logga in" })).toBeInTheDocument();
    expect(window.location.pathname).toBe("/logga-in");
  });

  it("is not for staff", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "staff@example.se", role: "STAFF" });
    routes["GET /api/staff/cases/needs-attention"] = () => Response.json([]);
    at("/mina-arenden");

    await screen.findByRole("heading", { name: "Ärenden som behöver åtgärd" });
    expect(calls("GET /api/me/cases")).toHaveLength(0);
  });
});

describe("Personal", () => {
  beforeEach(() => {
    routes["GET /api/me"] = () => Response.json({ email: "staff@example.se", role: "STAFF" });
    routes["GET /api/staff/cases/needs-attention"] = () => Response.json(needsAttention);
  });

  const row = async (title: string) =>
    (await screen.findByText(title)).closest("tr") as HTMLElement;

  it("lists the cases that need attention, with why", async () => {
    at("/personal");

    const gaveUp = await row("Trasig gatlykta");
    expect(within(gaveUp).getByText("Göteborg")).toBeInTheDocument();
    expect(within(gaveUp).getByText("Leveransen misslyckades efter 5 försök.")).toBeInTheDocument();
    const noMunicipality = await row("Översvämmad gångväg");
    expect(within(noMunicipality).getByText("Saknas")).toBeInTheDocument();
  });

  it("sends a case again only after the confirmation, and removes it", async () => {
    routes[`POST /api/staff/cases/${needsAttention[0].id}/resend`] = () =>
      Response.json({ id: needsAttention[0].id, status: "SUBMITTED" });
    at("/personal");

    fireEvent.click(
      within(await row("Trasig gatlykta")).getByRole("button", { name: /Skicka igen/ }),
    );
    const dialog = screen.getByRole("dialog", { name: "Skicka ärendet igen?" });
    expect(calls(`POST /api/staff/cases/${needsAttention[0].id}/resend`)).toHaveLength(0);
    expect(within(dialog).getByRole("button", { name: "Skicka igen" })).toHaveFocus();

    fireEvent.click(within(dialog).getByRole("button", { name: "Skicka igen" }));

    await waitFor(() => expect(screen.queryByText("Trasig gatlykta", { selector: "span" })).toBeNull());
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(calls(`POST /api/staff/cases/${needsAttention[0].id}/resend`)).toHaveLength(1);
    expect(screen.getByText(/skickas på nytt/)).toBeInTheDocument();
  });

  it("does nothing when the confirmation is cancelled", async () => {
    at("/personal");

    fireEvent.click(
      within(await row("Trasig gatlykta")).getByRole("button", { name: /Skicka igen/ }),
    );
    fireEvent.click(screen.getByRole("button", { name: "Avbryt" }));

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(fetchMock.mock.calls.some(([url]) => String(url).endsWith("/resend"))).toBe(false);
  });

  it("closes the confirmation with Escape", async () => {
    at("/personal");
    fireEvent.click(
      within(await row("Trasig gatlykta")).getByRole("button", { name: /Skicka igen/ }),
    );

    act(() => {
      fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
    });

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("says why a case without a municipality cannot be sent", async () => {
    routes[`POST /api/staff/cases/${needsAttention[1].id}/resend`] = () =>
      problem(409, { title: "Ärendet kan inte skickas igen", reason: "NO_MUNICIPALITY" });
    at("/personal");

    const noMunicipality = await row("Översvämmad gångväg");
    fireEvent.click(within(noMunicipality).getByRole("button", { name: /Skicka igen/ }));
    fireEvent.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "Skicka igen" }),
    );

    expect(await within(noMunicipality).findByRole("alert")).toHaveTextContent(
      "Ärendet saknar kommun och kan inte skickas.",
    );
  });

  it("is not for citizens", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "anna@example.se", role: "CITIZEN" });
    routes["GET /api/me/cases"] = () => Response.json([]);
    at("/personal");

    await screen.findByRole("heading", { name: "Mina ärenden" });
    expect(calls("GET /api/staff/cases/needs-attention")).toHaveLength(0);
  });
});

describe("the report form", () => {
  it("fills in a citizen's email; the code step still confirms it", async () => {
    routes["GET /api/me"] = () => Response.json({ email: "anna@example.se", role: "CITIZEN" });
    at("/");

    const details = () => screen.getByRole("group", { name: "Dina uppgifter" });
    await waitFor(() =>
      expect(within(details()).getByLabelText("E-post")).toHaveValue("anna@example.se"),
    );
    expect(within(details()).getByLabelText("Förnamn")).toHaveValue("");
  });

  it("keeps what was filled in while the login state was loading", async () => {
    let answer: (response: Response) => void = () => {};
    routes["GET /api/me"] = () => new Promise<Response>((resolve) => (answer = resolve));
    at("/");
    const details = () => screen.getByRole("group", { name: "Dina uppgifter" });
    fireEvent.change(within(details()).getByLabelText("Förnamn"), { target: { value: "Anna" } });

    await waitFor(() => expect(calls("GET /api/me")).toHaveLength(1));
    await act(async () => answer(Response.json({ email: "anna@example.se", role: "CITIZEN" })));

    await waitFor(() =>
      expect(within(details()).getByLabelText("E-post")).toHaveValue("anna@example.se"),
    );
    expect(within(details()).getByLabelText("Förnamn")).toHaveValue("Anna");
  });

  it("does not replace an email the user typed while the login state was loading", async () => {
    let answer: (response: Response) => void = () => {};
    routes["GET /api/me"] = () => new Promise<Response>((resolve) => (answer = resolve));
    at("/");
    const details = () => screen.getByRole("group", { name: "Dina uppgifter" });
    fireEvent.change(within(details()).getByLabelText("E-post"), {
      target: { value: "annan@example.se" },
    });

    await waitFor(() => expect(calls("GET /api/me")).toHaveLength(1));
    await act(async () => answer(Response.json({ email: "anna@example.se", role: "CITIZEN" })));

    await waitFor(() => expect(within(bar()).getByRole("button", { name: "Logga ut" })).toBeVisible());
    expect(within(details()).getByLabelText("E-post")).toHaveValue("annan@example.se");
  });

  it("answers an unknown path with a page that says so", async () => {
    routes["GET /api/me"] = notLoggedIn;
    at("/finns-inte");

    expect(await screen.findByRole("heading", { name: "Sidan finns inte." })).toBeInTheDocument();
  });
});
