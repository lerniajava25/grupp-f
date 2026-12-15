import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import ReporterFields from "./ReporterFields";
import type { Reporter } from "./cases";

const empty: Reporter = { firstName: "", lastName: "", email: "", phone: "", address: "" };
const anna: Reporter = {
  firstName: "Anna",
  lastName: "Andersson",
  email: "anna.andersson@example.se",
  phone: "070-123 45 67",
  address: "Storgatan 1",
};

it("has the required and the optional fields, with the right keyboards", () => {
  render(<ReporterFields value={empty} onChange={vi.fn()} />);

  expect(screen.getByLabelText("Förnamn")).toBeRequired();
  expect(screen.getByLabelText("Efternamn")).toBeRequired();
  expect(screen.getByLabelText("E-post")).toBeRequired();
  expect(screen.getByLabelText("E-post")).toHaveAttribute("type", "email");
  expect(screen.getByLabelText("E-post")).toHaveAttribute("autocomplete", "email");
  expect(screen.getByLabelText("Telefon (valfritt)")).not.toBeRequired();
  expect(screen.getByLabelText("Telefon (valfritt)")).toHaveAttribute("type", "tel");
  expect(screen.getByLabelText("Adress (valfritt)")).not.toBeRequired();
});

it("shows values given from outside, so login can fill them in", () => {
  render(<ReporterFields value={anna} onChange={vi.fn()} />);

  expect(screen.getByLabelText("Förnamn")).toHaveValue("Anna");
  expect(screen.getByLabelText("Efternamn")).toHaveValue("Andersson");
  expect(screen.getByLabelText("E-post")).toHaveValue("anna.andersson@example.se");
  expect(screen.getByLabelText("Telefon (valfritt)")).toHaveValue("070-123 45 67");
  expect(screen.getByLabelText("Adress (valfritt)")).toHaveValue("Storgatan 1");
});

it("hands over every change", () => {
  const onChange = vi.fn();
  render(<ReporterFields value={anna} onChange={onChange} />);
  fireEvent.change(screen.getByLabelText("E-post"), { target: { value: "anna@example.se" } });

  expect(onChange).toHaveBeenCalledWith({ ...anna, email: "anna@example.se" });
});

it("says where the details go, and that a code is mailed", () => {
  render(<ReporterFields value={empty} onChange={vi.fn()} />);

  expect(screen.getByText(/bara till kommunen/)).toBeInTheDocument();
  expect(screen.getByText(/inte till AI:n/)).toBeInTheDocument();
  expect(screen.getByText(/kod till din e-post/)).toBeInTheDocument();
});

it("keeps to the backend's limits", () => {
  render(<ReporterFields value={empty} onChange={vi.fn()} />);

  expect(screen.getByLabelText("Förnamn")).toHaveAttribute("maxlength", "100");
  expect(screen.getByLabelText("Efternamn")).toHaveAttribute("maxlength", "100");
  expect(screen.getByLabelText("E-post")).toHaveAttribute("maxlength", "254");
  expect(screen.getByLabelText("Telefon (valfritt)")).toHaveAttribute("maxlength", "30");
  expect(screen.getByLabelText("Adress (valfritt)")).toHaveAttribute("maxlength", "200");
});
