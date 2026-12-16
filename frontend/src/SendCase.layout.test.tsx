import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import SendCase from "./SendCase";
import type { CaseDraft } from "./cases";

const id = "870fd6b4-b2e4-4cc6-baaf-03ba1d8c290c";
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

beforeEach(() => {
  vi.stubGlobal(
    "fetch",
    vi.fn<typeof fetch>(async (url) =>
      url === "/api/cases"
        ? Response.json({ id, status: "DRAFT" }, { status: 201 })
        : new Response(null, { status: 202 }),
    ),
  );
});
afterEach(() => vi.unstubAllGlobals());

it("keeps the three buttons of the code step together, apart from the code field", async () => {
  render(<SendCase draft={draft} onSent={vi.fn()} />);
  fireEvent.click(screen.getByRole("button", { name: "Skicka" }));
  const input = await screen.findByLabelText("Kod från mejlet");

  const confirm = screen.getByRole("button", { name: "Bekräfta och skicka" });
  const stack = confirm.parentElement!;
  expect(stack).toHaveClass("actions");
  expect([...stack.children].map((button) => button.textContent)).toEqual([
    "Bekräfta och skicka",
    "Skicka en ny kod",
    "Ändra uppgifter",
  ]);
  expect(stack).not.toContainElement(input);
});
