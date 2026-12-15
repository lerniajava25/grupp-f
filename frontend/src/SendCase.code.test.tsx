import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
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
    phone: "",
    address: "",
  },
};
const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
const stored = (status: string) => ({
  id,
  status,
  createdAt: "2026-12-05T22:25:20.191077Z",
  municipality: { code: "1480", name: "Göteborg" },
});
const problem = (status: number, body: object, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify({ status, detail: "secret detail", ...body }), {
    status,
    headers: { "Content-Type": "application/problem+json", ...headers },
  });

type Answer = () => Promise<Response>;
let codeMail: Answer;
let confirm: Answer;
const fetchMock = vi.fn<typeof fetch>((url) => {
  if (url === "/api/cases") return Promise.resolve(Response.json(stored("DRAFT"), { status: 201 }));
  if (url === `/api/cases/${id}/verification`) return codeMail();
  if (url === `/api/cases/${id}/verification/confirm`) return confirm();
  return Promise.resolve(new Response(null, { status: 404 }));
});
const calls = (url: string) => fetchMock.mock.calls.filter(([called]) => called === url);

beforeEach(() => {
  codeMail = async () => new Response(null, { status: 202 });
  confirm = async () => Response.json(stored("SUBMITTED"));
  fetchMock.mockClear();
  vi.stubGlobal("fetch", fetchMock);
});
afterEach(() => vi.unstubAllGlobals());

const codeInput = () => screen.findByLabelText("Kod från mejlet");
const confirmButton = () => screen.getByRole("button", { name: "Bekräfta och skicka" });

async function toTheCodeStep() {
  fireEvent.click(screen.getByRole("button", { name: "Skicka" }));
  return codeInput();
}

describe("the code step", () => {
  it("says where the code went and how long it is valid", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    await toTheCodeStep();

    expect(screen.getByText(/anna\.andersson@example\.se/)).toBeInTheDocument();
    expect(screen.getByText(/10 minuter/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Skicka" })).not.toBeInTheDocument();
  });

  it("is a one-time code field for the phone's keyboard", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    const input = await toTheCodeStep();

    expect(input).toHaveAttribute("inputmode", "numeric");
    expect(input).toHaveAttribute("autocomplete", "one-time-code");
  });

  it("cannot confirm before six digits are typed", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    const input = await toTheCodeStep();
    expect(confirmButton()).toBeDisabled();

    fireEvent.change(input, { target: { value: "04291" } });
    expect(confirmButton()).toBeDisabled();
    fireEvent.change(input, { target: { value: "042917" } });
    expect(confirmButton()).toBeEnabled();
  });

  it("confirms the code and hands over the submitted case", async () => {
    const onSent = vi.fn();
    render(<SendCase draft={draft} onSent={onSent} />);
    fireEvent.change(await toTheCodeStep(), { target: { value: "042917" } });
    fireEvent.click(confirmButton());

    await waitFor(() => expect(onSent).toHaveBeenCalledWith(stored("SUBMITTED")));
    expect(JSON.parse(calls(`/api/cases/${id}/verification/confirm`)[0][1]?.body as string)).toEqual(
      { code: "042917" },
    );
  });

  it.each([
    [problem(400, { title: "Fel kod", reason: "WRONG_CODE" }), /^Fel kod\. Kontrollera koden/],
    [problem(400, { title: "Koden har gått ut", reason: "CODE_EXPIRED" }), /^Koden har gått ut/],
    [
      problem(429, { title: "För många felaktiga försök", reason: "TOO_MANY_ATTEMPTS" }),
      /^För många felaktiga försök/,
    ],
  ])("explains a rejected code %# and stays on the code step", async (response, expected) => {
    confirm = async () => response;
    const onSent = vi.fn();
    render(<SendCase draft={draft} onSent={onSent} />);
    fireEvent.change(await toTheCodeStep(), { target: { value: "042917" } });
    fireEvent.click(confirmButton());

    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent(expected);
    expect(alert).not.toHaveTextContent(/secret/);
    expect(screen.getByLabelText("Kod från mejlet")).toBeInTheDocument();
    expect(onSent).not.toHaveBeenCalled();
  });

  it("empties the code field when a new code is needed", async () => {
    confirm = async () => problem(400, { title: "Koden har gått ut", reason: "CODE_EXPIRED" });
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    const input = await toTheCodeStep();
    fireEvent.change(input, { target: { value: "042917" } });
    fireEvent.click(confirmButton());
    await screen.findByRole("alert");

    expect(screen.getByLabelText("Kod från mejlet")).toHaveValue("");
  });

  it("sends a new code for the same case", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    await toTheCodeStep();
    fireEvent.click(screen.getByRole("button", { name: "Skicka en ny kod" }));

    await waitFor(() => expect(calls(`/api/cases/${id}/verification`)).toHaveLength(2));
    expect(calls("/api/cases")).toHaveLength(1);
    expect(await screen.findByText(/En ny kod är skickad/)).toBeInTheDocument();
  });

  it("explains too many code mails with the time to wait", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    await toTheCodeStep();
    codeMail = async () =>
      problem(
        429,
        { title: "För många kodmejl, vänta en stund", reason: "TOO_MANY_CODE_MAILS" },
        { "Retry-After": "120" },
      );
    fireEvent.click(screen.getByRole("button", { name: "Skicka en ny kod" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Du har fått tre koder på kort tid. Vänta 2 minuter och försök igen.",
    );
  });

  it("goes back to the form when the fields change", async () => {
    const { rerender } = render(<SendCase draft={draft} onSent={vi.fn()} />);
    await toTheCodeStep();

    rerender(<SendCase draft={{ ...draft, title: "Ny rubrik" }} onSent={vi.fn()} />);

    expect(screen.queryByLabelText("Kod från mejlet")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Skicka" })).toBeEnabled();
  });

  it("goes back to the form with the button Ändra uppgifter", async () => {
    render(<SendCase draft={draft} onSent={vi.fn()} />);
    await toTheCodeStep();
    fireEvent.click(screen.getByRole("button", { name: "Ändra uppgifter" }));

    expect(screen.queryByLabelText("Kod från mejlet")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Skicka" })).toBeEnabled();
  });
});
