// Who a case goes to (docs/api-road-owners.md): Trafikverket for a road case on a state road,
// otherwise the municipality.

export type RoadOwner = "STATE" | "MUNICIPAL" | "PRIVATE";

/** As the backend returns it: POST /api/recipients/lookup, and "recipient" on a case. */
export type Recipient = {
  name: string;
  roadOwner: RoadOwner | null;
  roadNumber: string | null;
};

// The categories the backend looks up the road for (CaseService.ROAD_CATEGORIES).
const ROAD_CATEGORIES: ReadonlySet<string> = new Set([
  "Gator och vägar",
  "Gatubelysning",
  "Skyltar och trafiksignaler",
  "Snö och halka",
]);

export const isRoadCategory = (category: string) => ROAD_CATEGORIES.has(category);

export const PRIVATE_ROAD_NOTE =
  "Vägen sköts av en enskild väghållare, till exempel en vägförening. Vi skickar ärendet till kommunen, som kan hänvisa det vidare.";

/** "40" → "väg 40"; a European road is written as on the signs: "E6.20". */
const road = (roadNumber: string) => (roadNumber.startsWith("E") ? roadNumber : `väg ${roadNumber}`);

/** "Trafikverket (väg 40)", or just the name. */
export function recipientLabel({ name, roadOwner, roadNumber }: Recipient): string {
  return roadOwner === "STATE" && roadNumber ? `${name} (${road(roadNumber)})` : name;
}

const OWNERS: ReadonlySet<unknown> = new Set(["STATE", "MUNICIPAL", "PRIVATE", null]);

/** A recipient as the backend sends it, and nothing else. */
export function isRecipient(value: unknown): value is Recipient {
  if (typeof value !== "object" || value === null) return false;
  const { name, roadOwner, roadNumber } = value as Record<string, unknown>;
  return (
    typeof name === "string" &&
    OWNERS.has(roadOwner) &&
    (typeof roadNumber === "string" || roadNumber === null)
  );
}
