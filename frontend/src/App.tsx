import { useRef, useState } from "react";
import type { ChangeEvent } from "react";
import { analyzeImage, ApiError, findMunicipality, findRecipient } from "./api";
import type { Analysis, DevicePosition, Position } from "./api";
import { isRoadCategory, PRIVATE_ROAD_NOTE, recipientLabel } from "./recipient";
import type { Recipient } from "./recipient";
import type { Case, CaseDraft, Reporter } from "./cases";
import { formatDateTime } from "./format";
import { devicePosition } from "./geolocation";
import PinMap from "./PinMap";
import Receipt from "./Receipt";
import ReporterFields from "./ReporterFields";
import SendCase from "./SendCase";
import "./App.css";

// The display names of se.kommunfix.ai.Category in the backend.
const CATEGORIES = [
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
const ACCEPT = "image/jpeg,image/png,image/webp,image/heic";
const GOTHENBURG: Position = { latitude: 57.7089, longitude: 11.9746 };

const EMPTY_FIELDS = { when: "", category: "", title: "", description: "" };
const NO_REPORTER: Reporter = { firstName: "", lastName: "", email: "", phone: "", address: "" };

type Image = { file: File; preview: string | null; device: DevicePosition | null };

type Upload =
  | { step: "idle" | "locating" | "resizing" | "analyzing" }
  | { step: "done"; analysis: Analysis }
  | { step: "failed"; message: string; canRetry: boolean };

type Place = { position: Position; source: string };

type Municipality =
  | { step: "idle" | "loading" | "none" }
  | { step: "found"; name: string }
  | { step: "failed"; message: string };

/** Some browsers do not know the type of a HEIC or DNG file and leave it empty. */
const isImage = (file: File) =>
  file.type.startsWith("image/") || (file.type === "" && /\.(hei[cf]|dng)$/i.test(file.name));

const messageOf = (error: unknown) =>
  error instanceof ApiError ? error : new ApiError("Något gick fel. Försök igen.", true);

function sourceText({ source, accuracyMeters }: Analysis["location"]): string {
  if (source === "EXIF") return "Från bilden";
  return accuracyMeters === null
    ? "Från din enhet"
    : `Från din enhet (± ${Math.round(accuracyMeters)} m)`;
}

/** Aborts the previous request when a new one starts, so an old answer is never shown. */
function useLatest() {
  const current = useRef<AbortController | null>(null);
  return (start = true) => {
    current.current?.abort();
    current.current = start ? new AbortController() : null;
    return current.current?.signal ?? AbortSignal.abort();
  };
}

/**
 * @param reporter fills in "Dina uppgifter" (login will pass the user's profile). The fields stay
 *     editable, and they are kept for the next report.
 */
function App({ reporter: initialReporter = NO_REPORTER }: { reporter?: Reporter } = {}) {
  const [image, setImage] = useState<Image | null>(null);
  const [upload, setUpload] = useState<Upload>({ step: "idle" });
  const [fields, setFields] = useState(EMPTY_FIELDS);
  const [place, setPlace] = useState<Place | null>(null);
  const [mapOpen, setMapOpen] = useState(false);
  const [municipality, setMunicipality] = useState<Municipality>({ step: "idle" });
  const [sent, setSent] = useState<Case | null>(null);
  const [reporter, setReporter] = useState<Reporter>(initialReporter);
  const latestUpload = useLatest();
  const latestLookup = useLatest();
  // Only for road categories: Trafikverket on a state road (docs/api-road-owners.md).
  const [roadRecipient, setRoadRecipient] = useState<Recipient | null>(null);
  const latestRecipient = useLatest();

  const busy =
    upload.step === "locating" || upload.step === "resizing" || upload.step === "analyzing";
  const analysis = upload.step === "done" ? upload.analysis : null;

  function reset() {
    latestUpload(false);
    latestLookup(false);
    if (image?.preview) URL.revokeObjectURL(image.preview);
    setImage(null);
    setUpload({ step: "idle" });
    setFields(EMPTY_FIELDS);
    setPlace(null);
    setMapOpen(false);
    setMunicipality({ step: "idle" });
    setSent(null);
    latestRecipient(false);
    setRoadRecipient(null);
  }

  function setField(event: ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) {
    const { id, value } = event.target;
    setFields((current) => ({ ...current, [id]: value }));
    if (id === "category" && place) void lookUpRecipient(place.position, value);
  }

  /** Who a road case goes to; for other categories the municipality, without asking. */
  async function lookUpRecipient(position: Position, category: string) {
    setRoadRecipient(null);
    if (!isRoadCategory(category)) {
      latestRecipient(false);
      return;
    }
    const signal = latestRecipient();
    const found = await findRecipient(position, category, signal);
    if (!signal.aborted) setRoadRecipient(found);
  }

  async function lookUp(position: Position) {
    const signal = latestLookup();
    setMunicipality({ step: "loading" });
    try {
      const name = await findMunicipality(position, signal);
      if (signal.aborted) return;
      setMunicipality(name === null ? { step: "none" } : { step: "found", name });
      if (name === null) setMapOpen(true);
    } catch (error) {
      if (!signal.aborted) setMunicipality({ step: "failed", message: messageOf(error).message });
    }
  }

  function choosePlace(position: Position, source: string, category = fields.category) {
    setPlace({ position, source });
    void lookUp(position);
    void lookUpRecipient(position, category);
  }

  function showAnalysis(result: Analysis) {
    const { capturedAt, location, suggestion } = result;
    setUpload({ step: "done", analysis: result });
    setFields({
      when: capturedAt?.slice(0, 16) ?? "",
      category: suggestion?.category ?? "",
      title: suggestion?.title ?? "",
      description: suggestion?.description ?? "",
    });
    if (location.latitude !== null && location.longitude !== null) {
      const position = { latitude: location.latitude, longitude: location.longitude };
      choosePlace(position, sourceText(location), suggestion?.category ?? "");
    } else {
      setMapOpen(true);
    }
  }

  async function send(file: File, device: DevicePosition | null, signal: AbortSignal) {
    setUpload({ step: "resizing" });
    try {
      // Over 10 MB, or a format the backend refuses (DNG): a smaller JPEG. Loaded only when an
      // image is chosen, so the EXIF libraries do not slow down the first page.
      const { prepareUpload } = await import("./resize");
      const upload = await prepareUpload(file);
      if (signal.aborted) return;
      setUpload({ step: "analyzing" });
      const result = await analyzeImage(upload, device, signal);
      if (!signal.aborted) showAnalysis(result);
    } catch (error) {
      if (signal.aborted) return;
      const { message, canRetry } = messageOf(error);
      setUpload({ step: "failed", message, canRetry });
    }
  }

  async function chooseImage(event: ChangeEvent<HTMLInputElement>, fromCamera: boolean) {
    const file = event.target.files?.[0];
    event.target.value = ""; // so that the same image can be chosen again
    if (!file) return;
    if (!isImage(file)) {
      alert("Välj en bildfil.");
      return;
    }
    reset();
    const signal = latestUpload();
    const chosen: Image = { file, preview: URL.createObjectURL(file), device: null };
    setImage(chosen);
    if (fromCamera) {
      setUpload({ step: "locating" });
      chosen.device = await devicePosition();
      if (signal.aborted) return;
    }
    await send(file, chosen.device, signal);
  }

  function hidePreview() {
    if (image?.preview) URL.revokeObjectURL(image.preview);
    setImage((current) => current && { ...current, preview: null });
  }

  // HEIC can only be shown by Safari: elsewhere the stored JPEG is shown when it is ready.
  const preview = image?.preview ?? (image && analysis && `/api/images/${analysis.objectKey}`);

  // "När" is not part of the case API (docs/api-cases.md), so it is not sent.
  const { title, category, description } = fields;
  const draft: CaseDraft | null =
    analysis && place && !busy
      ? {
          title,
          category,
          description,
          ...place.position,
          imageKey: analysis.objectKey,
          reporter,
        }
      : null;

  const header = (
    <header className="header">
      <span className="logo">KommunFix</span>
      <span className="badge">Demo</span>
    </header>
  );

  if (sent) {
    return (
      <div className="app">
        {header}
        <main>
          <Receipt initial={sent} />
          <button type="button" className="button new-report" onClick={reset}>
            Skapa en ny felanmälan
          </button>
        </main>
      </div>
    );
  }

  return (
    <div className="app">
      {header}

      <main>
        <h1>Ny felanmälan</h1>
        <p className="intro">Ta en bild på felet. Vi föreslår resten, och du kan ändra allt.</p>

        <form onSubmit={(event) => event.preventDefault()}>
          <section className="card">
            <h2>Bild</h2>
            {preview && (
              <img
                className="preview"
                src={preview}
                alt="Förhandsvisning"
                onError={image?.preview ? hidePreview : undefined}
              />
            )}
            {busy && !preview && <p className="hint">Den här bilden kan inte visas här än.</p>}
            <div className="buttons">
              <label className="button primary">
                Ta foto
                <input
                  type="file"
                  accept={ACCEPT}
                  capture="environment"
                  onChange={(event) => void chooseImage(event, true)}
                />
              </label>
              <label className="button">
                Välj bild
                <input
                  type="file"
                  accept={ACCEPT}
                  onChange={(event) => void chooseImage(event, false)}
                />
              </label>
            </div>
            <div aria-live="polite">
              {busy && (
                <p className="working">
                  <span className="spinner" aria-hidden="true" />
                  {upload.step === "locating"
                    ? "Hämtar din position…"
                    : upload.step === "resizing"
                      ? "Förminskar bilden…"
                      : "AI:n tittar på bilden. Det kan ta upp till en minut."}
                </p>
              )}
              {analysis && !analysis.suggestion && (
                <p className="notice">
                  AI:n kunde inte ge något förslag. Fyll i kategori, rubrik och beskrivning själv.
                </p>
              )}
              {analysis?.suggestion?.isIssue === false && (
                <p className="notice">
                  AI:n ser inget fel på bilden. Välj en annan bild, eller beskriv felet själv.
                </p>
              )}
            </div>
            {upload.step === "failed" && (
              <div className="error" role="alert">
                <p>{upload.message}</p>
                {upload.canRetry && image && (
                  <button
                    type="button"
                    className="button"
                    onClick={() => void send(image.file, image.device, latestUpload())}
                  >
                    Försök igen
                  </button>
                )}
              </div>
            )}
          </section>

          <fieldset disabled={busy}>
            <section className="card">
              <h2>Var</h2>
              {place ? (
                <p>
                  <strong>{place.source}</strong>
                  <span className="hint coordinates">
                    {place.position.latitude.toFixed(5)}, {place.position.longitude.toFixed(5)}
                  </span>
                </p>
              ) : (
                <p className="hint">
                  {analysis
                    ? "Vi vet inte var bilden är tagen. Tryck på kartan där felet finns."
                    : "Platsen hämtas från bilden, eller så väljer du den på kartan."}
                </p>
              )}
              {municipality.step === "none" && (
                <p className="error" role="alert">
                  Platsen ligger inte i någon svensk kommun. Tryck på kartan där felet finns.
                </p>
              )}
              {mapOpen ? (
                <PinMap
                  center={place?.position ?? image?.device ?? GOTHENBURG}
                  position={place?.position ?? null}
                  onChange={(position) => choosePlace(position, "Vald på kartan")}
                />
              ) : (
                <button type="button" className="button" onClick={() => setMapOpen(true)}>
                  {place ? "Ändra på kartan" : "Välj på kartan"}
                </button>
              )}
            </section>

            <section className="card">
              <h2>
                <label htmlFor="when">När</label>
              </h2>
              <input id="when" type="datetime-local" value={fields.when} onChange={setField} />
              <p className="hint">
                {formatDateTime(fields.when) ||
                  (analysis
                    ? "Bilden saknar tid. Ange när du såg felet."
                    : "Tiden hämtas från bilden.")}
              </p>
            </section>

            <section className="card">
              <h2>Vad</h2>
              <label htmlFor="category">Kategori</label>
              <select id="category" value={fields.category} onChange={setField}>
                <option value="">Välj kategori</option>
                {CATEGORIES.map((category) => (
                  <option key={category} value={category}>
                    {category}
                  </option>
                ))}
              </select>

              <label htmlFor="title">Rubrik</label>
              <input
                id="title"
                value={fields.title}
                onChange={setField}
                maxLength={100}
                placeholder="Till exempel: Potthål i körbanan"
              />

              <label htmlFor="description">Beskrivning</label>
              <textarea
                id="description"
                value={fields.description}
                onChange={setField}
                maxLength={1000}
                rows={5}
                placeholder="Vad är fel, och var på platsen?"
              />
            </section>
          </fieldset>

          <ReporterFields value={reporter} onChange={setReporter} />

          <section className="card" role="group" aria-labelledby="recipient">
            <h2 id="recipient">Skickas till</h2>
            <div aria-live="polite">
              {municipality.step === "found" && (
                <>
                  <p className="recipient">
                    <strong>
                      {roadRecipient ? recipientLabel(roadRecipient) : municipality.name}
                    </strong>{" "}
                    <span className="badge">Testadress</span>
                  </p>
                  {roadRecipient?.roadOwner === "PRIVATE" && (
                    <p className="hint">{PRIVATE_ROAD_NOTE}</p>
                  )}
                  <p className="hint">
                    Det här är en demo. Ärendet går till en testbrevlåda, inte till{" "}
                    {roadRecipient?.roadOwner === "STATE" ? "Trafikverket" : "kommunen"}.
                  </p>
                </>
              )}
              {municipality.step === "loading" && <p className="hint">Söker kommun…</p>}
              {(municipality.step === "idle" || municipality.step === "none") && (
                <p className="hint">Kommunen visas när platsen är vald.</p>
              )}
            </div>
            {municipality.step === "failed" && place && (
              <div className="error" role="alert">
                <p>{municipality.message}</p>
                <button
                  type="button"
                  className="button"
                  onClick={() => void lookUp(place.position)}
                >
                  Försök igen
                </button>
              </div>
            )}
          </section>

          <SendCase draft={draft} onSent={setSent} />
          {image && (
            <button type="button" className="button new-report" onClick={reset}>
              Skapa en ny felanmälan
            </button>
          )}
        </form>
      </main>
    </div>
  );
}

export default App;
