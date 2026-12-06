import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import App from "./App";

// Exactly the display names of se.kommunfix.ai.Category in the backend, same spelling and order.
// POST /api/cases rejects any other category (docs/api-cases.md).
const backendCategories = [
  "Gator och vägar",
  "Gatubelysning",
  "Parker och grönområden",
  "Träd och vegetation",
  "Klotter och skadegörelse",
  "Nedskräpning och avfall",
  "Skyltar och trafiksignaler",
  "Vatten och avlopp",
  "Snö och halka",
  "Övrigt",
];

describe("App category select", () => {
  it("offers 'Välj kategori' first, then exactly the backend's ten categories", () => {
    render(<App />);

    const options = within(screen.getByLabelText("Kategori")).getAllByRole<HTMLOptionElement>(
      "option",
    );

    expect(options.map((option) => option.textContent)).toEqual([
      "Välj kategori",
      ...backendCategories,
    ]);
    expect(options.map((option) => option.value)).toEqual(["", ...backendCategories]);
  });
});
