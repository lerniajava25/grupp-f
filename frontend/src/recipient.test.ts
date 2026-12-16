import { describe, expect, it } from "vitest";
import { isRoadCategory, PRIVATE_ROAD_NOTE, recipientLabel } from "./recipient";

describe("the recipient's label", () => {
  it("names Trafikverket with the road", () => {
    expect(recipientLabel({ name: "Trafikverket", roadOwner: "STATE", roadNumber: "40" })).toBe(
      "Trafikverket (väg 40)",
    );
    expect(recipientLabel({ name: "Trafikverket", roadOwner: "STATE", roadNumber: "27/40" })).toBe(
      "Trafikverket (väg 27/40)",
    );
  });

  it("writes European roads as on the signs", () => {
    expect(recipientLabel({ name: "Trafikverket", roadOwner: "STATE", roadNumber: "E6.20" })).toBe(
      "Trafikverket (E6.20)",
    );
  });

  it("is just Trafikverket for a state road without a number", () => {
    expect(recipientLabel({ name: "Trafikverket", roadOwner: "STATE", roadNumber: null })).toBe(
      "Trafikverket",
    );
  });

  it("is just the municipality otherwise, also on its own numbered road", () => {
    expect(recipientLabel({ name: "Göteborg", roadOwner: null, roadNumber: null })).toBe("Göteborg");
    expect(recipientLabel({ name: "Göteborg", roadOwner: "MUNICIPAL", roadNumber: "574" })).toBe(
      "Göteborg",
    );
    expect(recipientLabel({ name: "Göteborg", roadOwner: "PRIVATE", roadNumber: null })).toBe(
      "Göteborg",
    );
  });

  it("explains a private road in plain Swedish", () => {
    expect(PRIVATE_ROAD_NOTE).toBe(
      "Vägen sköts av en enskild väghållare, till exempel en vägförening. Vi skickar ärendet till kommunen, som kan hänvisa det vidare.",
    );
  });
});

describe("road categories", () => {
  it("are exactly the four the backend looks up roads for", () => {
    const roads = [
      "Gator och vägar",
      "Gatubelysning",
      "Skyltar och trafiksignaler",
      "Snö och halka",
    ];
    const others = [
      "Parker och grönområden",
      "Träd och vegetation",
      "Klotter och skadegörelse",
      "Nedskräpning och avfall",
      "Vatten och avlopp",
      "Övrigt",
      "",
    ];
    for (const category of roads) expect(isRoadCategory(category)).toBe(true);
    for (const category of others) expect(isRoadCategory(category)).toBe(false);
  });
});
