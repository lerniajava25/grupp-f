import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import SendCase from "./SendCase";
import type { CaseDraft } from "./cases";

const draft: CaseDraft = {
  title: "Trasig gatlykta",
  category: "Gatubelysning",
  description: "Lyktan lyser inte.",
  latitude: 57.7066,
  longitude: 11.9668,
  imageKey: "00000000-0000-4000-8000-000000000001",
  reporter: {
    firstName: "Anna",
    lastName: "Andersson",
    email: "anna.andersson@example.se",
    phone: "070-123 45 67",
    address: "Storgatan 1",
  },
};
const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const stored = (status: string, caseId = id) => ({
  ...draft,
  id: caseId,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const problem = (status: number, body: object) =>
  new Response(JSON.stringify({ status, detail: "secret detail", ...body }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

type Answer = () => Promise<Response>;
let create: Answer;
let codeMail: Answer;
let submit: Answer;
const fetchMock = vi.fn<typeof fetch>((url) => {
  if (url === "/api/cases") return create();
  if (url === `/api/cases/${id}/verification`) return codeMail();
  return submit(); // /api/cases/{id}/verification/confirm
});
const calls = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);

beforeEach(() => {
  create = async () => Response.json(stored("DRAFT"), { status: 201 });
  codeMail = async () => new Response(null, { status: 202 });
  submit = async () => Response.json(stored("SUBMITTED"));
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
});
afterEach(() => vi.unstubAllGlobals());

const button = () => screen.getByRole("button", { name: /^Skicka(r…)?$/ });
const confirmUrl = `/api/cases/${id}/verification/confirm`;
const codeUrl = `/api/cases/${id}/verification`;

/** Types the code from the mail and confirms it. */
async function confirmTheCode() {
  fireEvent.change(await screen.findByLabelText("Kod från mejlet"), {
    target: { value: "042917" },
  });
  fireEvent.click(screen.getByRole("button", { name: "Bekräfta och skicka" }));
}

describe("sending a case", () => {
  it("cannot be pressed before there is an image and a place", () => {
    render(<SendCase draft={null} onSent={vi.fn()} />);
    expect(button()).toBeDisabled();
    expect(screen.getByText(/Välj en bild och en plats/)).toBeInTheDocument();
  });

  it("creates the case, approves it and hands over the approved case", async () => {
    const onSent = vi.fn();
    render(<SendCase draft={draft} onSent={onSent} />);
    fireEvent.click(button());
    await confirmTheCode();

    await waitFor(() => expect(onSent).toHaveBeenCalledWith(stored("SUBMITTED")));
    expect(JSON.parse(calls("/api/cases")[0][1]?.body as string)).toEqual(draft);
    expect(calls(codeUrl)).toHaveLength(1);
    expect(calls(confirmUrl)).toHaveLength(1);
  });

  it("is locked while sending, so a second press sends nothing", async () => {
    let answer: (response: Response) => void = () => {};
    create = () => new Promise((resolve) => (answer = resolve));
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    fireEvent.click(button());
    fireEvent.click(button());

    expect(button()).toBeDisabled();
    expect(button()).toHaveTextContent("Skickar…");
    await act(async () => answer(Response.json(stored("DRAFT"), { status: 201 })));
    await waitFor(() => expect(calls(codeUrl)).toHaveLength(1));
    expect(calls("/api/cases")).toHaveLength(1);
  });

  it("approves the same case again after a network error, without a second case", async () => {
    const onSent = vi.fn();
    codeMail = async () => {
      throw new TypeError("Failed to fetch");
    };
    render(<SendCase draft={draft} onSent={onSent} />);
    fireEvent.click(button());
    expect(await screen.findByRole("alert")).toHaveTextContent(/Ingen kontakt med servern/);
    expect(button()).toBeEnabled();

    codeMail = async () => new Response(null, { status: 202 });
    fireEvent.click(button());
    await confirmTheCode();
    await waitFor(() => expect(onSent).toHaveBeenCalled());
    expect(calls("/api/cases")).toHaveLength(1);
    expect(calls(codeUrl)).toHaveLength(2);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("creates a new case when the fields changed after a failed approval", async () => {
    codeMail = async () => {
      throw new TypeError("Failed to fetch");
    };
    const { rerender } = render(<SendCase draft={draft} onSent={vi.fn()} />);
    fireEvent.click(button());
    await screen.findByRole("alert");

    rerender(<SendCase draft={{ ...draft, title: "Ny rubrik" }} onSent={vi.fn()} />);
    fireEvent.click(button());
    await waitFor(() => expect(calls("/api/cases")).toHaveLength(2));
    expect(JSON.parse(calls("/api/cases")[1][1]?.body as string).title).toBe("Ny rubrik");
  });
});

describe("errors", () => {
  it("lists every invalid field in Swedish", async () => {
    create = async () =>
      problem(400, { title: "Ogiltigt ärende", fields: ["category", "title"] });
    const onSent = vi.fn();
    render(<SendCase draft={draft} onSent={onSent} />);
    fireEvent.click(button());

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Ogiltigt ärende");
    const items = within(alert).getAllByRole("listitem").map((item) => item.textContent);
    expect(items).toEqual([expect.stringMatching(/^Kategori: /), expect.stringMatching(/^Rubrik: /)]);
    expect(alert).not.toHaveTextContent(/secret|\{|fields/);
    expect(onSent).not.toHaveBeenCalled();
    expect(calls(codeUrl)).toHaveLength(0);
  });

  it("explains a place in no municipality", async () => {
    create = async () =>
      problem(400, { title: "Ogiltigt ärende", fields: ["latitude", "longitude"] });
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    fireEvent.click(button());
    expect(await screen.findByRole("alert")).toHaveTextContent(
      /Platsen ligger inte i någon svensk kommun/,
    );
  });

  it.each([
    [problem(500, { title: "Internal Server Error" }), /Något gick fel hos oss/],
    [new Response("<html>502</html>", { status: 502 }), /Något gick fel hos oss/],
    [problem(429, { title: "För många försök, vänta en stund" }), /För många försök, vänta en stund/],
  ])("explains %# in Swedish without the server's text", async (response, expected) => {
    create = async () => response;
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    fireEvent.click(button());
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(expected);
    expect(alert).not.toHaveTextContent(/secret|html|Internal/);
    expect(button()).toBeEnabled();
  });
});
