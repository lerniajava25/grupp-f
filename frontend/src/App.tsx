import { useRef, useState } from "react";
import type { ChangeEvent, ReactNode } from "react";
import {
  analyzeImage,
  ApiError,
  findMunicipality,
  findRecipient,
  ImageRejectedError,
  suggestAgain,
} from "./api";
import type { Analysis, DevicePosition, Position } from "./api";
import { isRoadCategory, PRIVATE_ROAD_NOTE, recipientLabel } from "./recipient";
import type { Recipient } from "./recipient";
import type { Case, CaseDraft, Reporter } from "./cases";
import { formatDateTime } from "./format";
import Icon from "./Icon";
import { Link, Page } from "./Layout";
import { useSession } from "./session";
import { rememberClaim } from "./claim";
import { devicePosition } from "./geolocation";
import PinMap from "./PinMap";
import Receipt from "./Receipt";
import ReporterFields from "./ReporterFields";
import SendCase from "./SendCase";
import "./App.css";
import "./polish.css";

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
  // "retrying": "Kör AI igen" is running; retryMessage: why the last retry failed.
  | { step: "done" | "retrying"; analysis: Analysis; retryMessage?: string }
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
  // The login state can arrive after the form is shown: take a citizen's email then, unless the
  // user has already typed one.
  const [givenEmail, setGivenEmail] = useState(initialReporter.email);
  if (initialReporter.email !== givenEmail) {
    setGivenEmail(initialReporter.email);
    if (!reporter.email) setReporter({ ...reporter, email: initialReporter.email });
  }
  const session = useSession();
  const latestUpload = useLatest();
  const latestLookup = useLatest();
  // Only for road categories: Trafikverket on a state road (docs/api-road-owners.md).
  const [roadRecipient, setRoadRecipient] = useState<Recipient | null>(null);
  const latestRecipient = useLatest();

  const busy =
    upload.step === "locating" ||
    upload.step === "resizing" ||
    upload.step === "analyzing" ||
    upload.step === "retrying";
  const analysis = upload.step === "done" || upload.step === "retrying" ? upload.analysis : null;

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
      if (error instanceof ImageRejectedError) return reject(error);
      const { message, canRetry } = messageOf(error);
      setUpload({ step: "failed", message, canRetry });
    }
  }

  /**
   * "Kör AI igen": a new suggestion for the stored image. It replaces only category, title and
   * description, never the place, the time or the reporter.
   */
  async function retryAi() {
    if (!analysis) return;
    const current = analysis;
    const signal = latestUpload();
    setUpload({ step: "retrying", analysis: current });
    try {
      const suggestion = await suggestAgain(current.objectKey, signal);
      if (signal.aborted) return;
      setUpload({ step: "done", analysis: { ...current, suggestion } });
      if (!suggestion) return;
      const { category, title, description } = suggestion;
      setFields((fields) => ({ ...fields, category, title, description }));
      if (place) void lookUpRecipient(place.position, category);
    } catch (error) {
      if (signal.aborted) return;
      if (error instanceof ImageRejectedError) return reject(error);
      setUpload({ step: "done", analysis: current, retryMessage: messageOf(error).message });
    }
  }

  /** The image shows a person or a licence plate: it is gone, and the user picks a new one. */
  function reject(error: ImageRejectedError) {
    reset();
    setUpload({ step: "failed", message: error.message, canRetry: false });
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

  // A suggested field keeps the AI's look until the user changes it (Beskriv-*.html).
  const suggestion = analysis?.suggestion ?? null;
  const aiState = (field: "title" | "category" | "description") =>
    !suggestion || !suggestion[field]
      ? null
      : fields[field] === suggestion[field]
        ? "ai"
        : "edited";

  // How far the report has come, shown as the design's three steps.
  const progress: Progress = {
    photo: analysis ? "done" : "current",
    describe: fields.title.trim() && fields.category ? "done" : analysis ? "current" : "todo",
    place: municipality.step === "found" ? "done" : analysis ? "current" : "todo",
  };

  if (sent) {
    return (
      <Page>
        <div className="layout layout--narrow">
          <Receipt initial={sent} />
          {session?.account === null && (
            <section className="kf-card card account-offer" aria-labelledby="account-offer">
              <h2 className="kf-h2" id="account-offer">
                Spara ärendet på ditt konto
              </h2>
              <p className="kf-small kf-muted">
                Just nu kan ärendet bara öppnas i den här webbläsaren. Skapa ett konto eller logga
                in, så läggs ärendet till på ditt konto och du kan följa det på alla enheter. Det
                är valfritt – ärendet är redan mottaget.
              </p>
              <Link
                to="/skapa-konto"
                className="kf-btn kf-btn--secondary kf-btn--block"
                onFollow={() => rememberClaim(sent.id)}
              >
                Skapa konto
              </Link>
              <p className="kf-small account-offer__login">
                Har du redan konto?{" "}
                <Link to="/logga-in" onFollow={() => rememberClaim(sent.id)}>
                  Logga in
                </Link>
              </p>
            </section>
          )}
          {session?.account?.role === "CITIZEN" && (
            <Link to="/mina-arenden" className="kf-btn kf-btn--secondary kf-btn--block account-offer">
              Till Mina ärenden
            </Link>
          )}
          <button
            type="button"
            className="kf-btn kf-btn--ghost kf-btn--block button new-report"
            onClick={reset}
          >
            Skapa en ny felanmälan
          </button>
        </div>
      </Page>
    );
  }

  return (
    <Page>
      <div className="layout">
        <div className="layout__intro">
          <div className="intro-text">
            <h1 className="kf-h1">Ny felanmälan</h1>
            <p className="kf-lead intro">
              Ta en bild på felet. Vi föreslår resten, och du kan ändra allt.
            </p>
            {session?.account === null && (
              <p className="kf-small kf-muted login-first">
                <Link to="/logga-in">Logga in</Link> först, så sparas ärendet på ditt konto.
              </p>
            )}
          </div>
          <Steps progress={progress} />
        </div>

        <form className="layout__form" onSubmit={(event) => event.preventDefault()}>
          <section className="kf-card card" aria-labelledby="photo-heading">
            <div>
              <p className="kf-eyebrow">Foto</p>
              <h2 className="kf-h2" id="photo-heading">
                Bild
              </h2>
            </div>
            {preview ? (
              <div className="kf-photo">
                <img
                  className="preview"
                  src={preview}
                  alt="Förhandsvisning"
                  onError={image?.preview ? hidePreview : undefined}
                />
              </div>
            ) : (
              !busy && (
                <div className="kf-upload upload-hint" aria-hidden="true">
                  <span className="kf-upload__icon">
                    <Icon name="camera" size={28} />
                  </span>
                  <p className="kf-small kf-muted">Fota felet, eller välj en bild du redan har.</p>
                </div>
              )
            )}
            {busy && !preview && <p className="hint">Den här bilden kan inte visas här än.</p>}
            <div className="buttons">
              <label className="kf-btn kf-btn--primary button primary">
                <Icon name="camera" />
                Ta foto
                <input
                  type="file"
                  accept={ACCEPT}
                  capture="environment"
                  onChange={(event) => void chooseImage(event, true)}
                />
              </label>
              <label className="kf-btn kf-btn--secondary button">
                <Icon name="image" />
                Välj bild
                <input
                  type="file"
                  accept={ACCEPT}
                  onChange={(event) => void chooseImage(event, false)}
                />
              </label>
            </div>
            <div aria-live="polite" className="live">
              {busy && (
                <div className="kf-ai-status working">
                  <div className="kf-ai-status__row">
                    <span className="kf-spinner" aria-hidden="true" />
                    {upload.step === "analyzing" || upload.step === "retrying" ? (
                      <div>
                        <p className="kf-h3">AI:n tittar på bilden.</p>
                        <p className="kf-small kf-muted">Det kan ta upp till en minut.</p>
                      </div>
                    ) : (
                      <p className="kf-h3">
                        {upload.step === "locating" ? "Hämtar din position…" : "Förminskar bilden…"}
                      </p>
                    )}
                  </div>
                  <div className="kf-progress" aria-hidden="true">
                    <div className="kf-progress__bar" />
                  </div>
                </div>
              )}
              {analysis && !analysis.suggestion && (
                <Alert kind="info" title="AI:n svarade inte.">
                  AI:n kunde inte ge något förslag. Fyll i kategori, rubrik och beskrivning själv.
                </Alert>
              )}
              {analysis?.suggestion?.isIssue === false && (
                <Alert kind="info">
                  AI:n ser inget fel på bilden. Välj en annan bild, eller beskriv felet själv.
                </Alert>
              )}
              {analysis?.suggestion?.isIssue && (
                <Alert kind="info" title="AI-förslag ifyllda">
                  Rubrik, kategori och beskrivning är förslag från bildanalysen. Kontrollera dem och
                  ändra det som inte stämmer.
                </Alert>
              )}
            </div>
            {analysis && (
              <div className="buttons">
                <button
                  type="button"
                  className="kf-btn kf-btn--secondary kf-btn--sm button"
                  disabled={busy}
                  onClick={() => void retryAi()}
                >
                  <Icon name="sparkles" />
                  Kör AI igen
                </button>
              </div>
            )}
            {upload.step === "done" && upload.retryMessage && (
              <div className="kf-alert kf-alert--error error" role="alert">
                <Icon name="error" />
                <p>{upload.retryMessage}</p>
              </div>
            )}
            {upload.step === "failed" && (
              <div className="kf-alert kf-alert--error error" role="alert">
                <Icon name="error" />
                <div className="alert-body">
                  <p>{upload.message}</p>
                  {upload.canRetry && image && (
                    <button
                      type="button"
                      className="kf-btn kf-btn--secondary kf-btn--sm button"
                      onClick={() => void send(image.file, image.device, latestUpload())}
                    >
                      Försök igen
                    </button>
                  )}
                </div>
              </div>
            )}
          </section>

          <fieldset disabled={busy}>
            <section className="kf-card card" aria-labelledby="place-heading">
              <div>
                <p className="kf-eyebrow">Plats</p>
                <h2 className="kf-h2" id="place-heading">
                  Var
                </h2>
              </div>
              {place ? (
                <div className="kf-place">
                  <span className="kf-place__icon">
                    <Icon name="pin" />
                  </span>
                  <div>
                    <p className="kf-h3">{place.source}</p>
                    <p className="kf-small kf-muted coordinates">
                      {place.position.latitude.toFixed(5)}, {place.position.longitude.toFixed(5)}
                    </p>
                  </div>
                </div>
              ) : (
                <p className="kf-muted hint">
                  {analysis
                    ? "Vi vet inte var bilden är tagen. Tryck på kartan där felet finns."
                    : "Platsen hämtas från bilden, eller så väljer du den på kartan."}
                </p>
              )}
              {municipality.step === "none" && (
                <div className="kf-alert kf-alert--error error" role="alert">
                  <Icon name="error" />
                  <p>Platsen ligger inte i någon svensk kommun. Tryck på kartan där felet finns.</p>
                </div>
              )}
              {mapOpen ? (
                <div className={municipality.step === "none" ? "kf-map is-error" : "kf-map"}>
                  <PinMap
                    center={place?.position ?? image?.device ?? GOTHENBURG}
                    position={place?.position ?? null}
                    onChange={(position) => choosePlace(position, "Vald på kartan")}
                  />
                </div>
              ) : (
                <button
                  type="button"
                  className="kf-btn kf-btn--secondary kf-btn--block button"
                  onClick={() => setMapOpen(true)}
                >
                  <Icon name="pin" />
                  {place ? "Ändra på kartan" : "Välj på kartan"}
                </button>
              )}
            </section>

            <section className="kf-card card">
              <div className="kf-field">
                <label className="kf-h2" htmlFor="when">
                  När
                </label>
                <input
                  id="when"
                  className="kf-input"
                  type="datetime-local"
                  value={fields.when}
                  onChange={setField}
                />
                <p className="kf-hint hint">
                  {formatDateTime(fields.when) ||
                    (analysis
                      ? "Bilden saknar tid. Ange när du såg felet."
                      : "Tiden hämtas från bilden.")}
                </p>
              </div>
            </section>

            <section className="kf-card card" aria-labelledby="what-heading">
              <div>
                <p className="kf-eyebrow">Beskriv</p>
                <h2 className="kf-h2" id="what-heading">
                  Vad
                </h2>
              </div>
              <Field id="category" label="Kategori" ai={aiState("category")}>
                <select
                  id="category"
                  className={inputClass("kf-select", aiState("category"))}
                  value={fields.category}
                  onChange={setField}
                >
                  <option value="">Välj kategori</option>
                  {CATEGORIES.map((category) => (
                    <option key={category} value={category}>
                      {category}
                    </option>
                  ))}
                </select>
                <span className="kf-select-chevron">
                  <Icon name="chevronDown" />
                </span>
              </Field>

              <Field id="title" label="Rubrik" ai={aiState("title")}>
                <input
                  id="title"
                  className={inputClass("kf-input", aiState("title"))}
                  value={fields.title}
                  onChange={setField}
                  maxLength={100}
                  placeholder="Till exempel: Potthål i körbanan"
                />
              </Field>

              <Field id="description" label="Beskrivning" ai={aiState("description")}>
                <textarea
                  id="description"
                  className={inputClass("kf-textarea", aiState("description"))}
                  value={fields.description}
                  onChange={setField}
                  maxLength={1000}
                  rows={5}
                  placeholder="Vad är fel, och var på platsen?"
                />
              </Field>
              {suggestion && (
                <p className="kf-hint">
                  Förslagen kommer från AI och kan vara fel. Du bestämmer vad som skickas.
                </p>
              )}
            </section>
          </fieldset>

          <ReporterFields value={reporter} onChange={setReporter} />

          <section className="kf-card card" role="group" aria-labelledby="recipient">
            <h2 className="kf-h2" id="recipient">
              Skickas till
            </h2>
            <div aria-live="polite" className="live">
              {municipality.step === "found" && (
                <>
                  <div className="kf-place">
                    <span className="kf-place__icon">
                      <Icon name="send" />
                    </span>
                    <div>
                      <p className="kf-h3 recipient">
                        <strong>
                          {roadRecipient ? recipientLabel(roadRecipient) : municipality.name}
                        </strong>{" "}
                        <span className="kf-tag kf-tag--edited badge">Testadress</span>
                      </p>
                      <p className="kf-small kf-muted">
                        Det här är en demo. Ärendet går till en testbrevlåda, inte till{" "}
                        {roadRecipient?.roadOwner === "STATE" ? "Trafikverket" : "kommunen"}.
                      </p>
                    </div>
                  </div>
                  {roadRecipient?.roadOwner === "PRIVATE" && (
                    <p className="kf-small kf-muted hint">{PRIVATE_ROAD_NOTE}</p>
                  )}
                </>
              )}
              {municipality.step === "loading" && (
                <div className="kf-place kf-place--loading">
                  <span className="kf-place__icon">
                    <span className="kf-spinner" aria-hidden="true" />
                  </span>
                  <p className="kf-muted hint">Söker kommun…</p>
                </div>
              )}
              {(municipality.step === "idle" || municipality.step === "none") && (
                <div className="kf-place kf-place--empty">
                  <span className="kf-place__icon">
                    <Icon name="pin" />
                  </span>
                  <p className="kf-muted hint">Kommunen visas när platsen är vald.</p>
                </div>
              )}
            </div>
            {municipality.step === "failed" && place && (
              <div className="kf-alert kf-alert--error error" role="alert">
                <Icon name="error" />
                <div className="alert-body">
                  <p>{municipality.message}</p>
                  <button
                    type="button"
                    className="kf-btn kf-btn--secondary kf-btn--sm button"
                    onClick={() => void lookUp(place.position)}
                  >
                    Försök igen
                  </button>
                </div>
              </div>
            )}
          </section>

          <SendCase draft={draft} onSent={setSent} />
          {image && (
            <button
              type="button"
              className="kf-btn kf-btn--ghost kf-btn--block button new-report"
              onClick={reset}
            >
              Skapa en ny felanmälan
            </button>
          )}
        </form>
      </div>
    </Page>
  );
}

type StepState = "todo" | "current" | "done";
type Progress = { photo: StepState; describe: StepState; place: StepState };

/** The design's step indicator, here as how far the one-page report has come. */
function Steps({ progress }: { progress: Progress }) {
  const steps: [string, string, StepState][] = [
    ["Foto", "Ta eller välj en bild", progress.photo],
    ["Beskriv", "Rubrik, kategori och beskrivning", progress.describe],
    ["Plats", "Markera på kartan", progress.place],
  ];
  return (
    <ol className="kf-steps steps" aria-label="Hur långt du har kommit">
      {steps.map(([name, description, state], index) => (
        <li
          key={name}
          className={`kf-step${state === "done" ? " is-done" : state === "current" ? " is-current" : ""}`}
        >
          <span className="kf-step__dot" aria-hidden="true">
            {state === "done" ? <Icon name="check" size={16} /> : index + 1}
          </span>
          <span>
            {state === "done" && <span className="kf-sr-only">Klart: </span>}
            {name}
            <span className="kf-step__desc">{description}</span>
          </span>
        </li>
      ))}
    </ol>
  );
}

type AiState = "ai" | "edited" | null;

const inputClass = (base: string, ai: AiState) => (ai === "ai" ? `${base} is-ai` : base);

/** A label, the AI tag when the value is (or was) a suggestion, and the control. */
function Field({
  id,
  label,
  ai,
  children,
}: {
  id: string;
  label: string;
  ai: AiState;
  children: ReactNode;
}) {
  return (
    <div className="kf-field">
      <div className="kf-field__top">
        <label className="kf-label" htmlFor={id}>
          {label}
        </label>
        {ai === "ai" && (
          <span className="kf-tag kf-tag--ai">
            <Icon name="sparkles" size={14} />
            AI-förslag
          </span>
        )}
        {ai === "edited" && <span className="kf-tag kf-tag--edited">Ändrat av dig</span>}
      </div>
      <div className="kf-field__control">{children}</div>
    </div>
  );
}

function Alert({
  kind,
  title,
  children,
}: {
  kind: "info" | "error";
  title?: string;
  children: ReactNode;
}) {
  return (
    <div className={`kf-alert kf-alert--${kind} notice`}>
      <Icon name={kind === "info" ? "info" : "error"} />
      <p>
        {title && <span className="kf-alert__title">{title}</span>}
        {children}
      </p>
    </div>
  );
}

export default App;
