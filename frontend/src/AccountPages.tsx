import { useEffect, useRef, useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { AuthError, login, register } from "./auth";
import { claimPending } from "./claim";
import Icon from "./Icon";
import { Link, Page } from "./Layout";
import { homeOf, useSession } from "./session";

const MIN_PASSWORD = 12;
const MAX_PASSWORD = 64;


/** The two-column login page of the design: a green panel beside the form, the form alone on a phone. */
function AccountLayout({
  eyebrow,
  claim,
  note,
  children,
}: {
  eyebrow: string;
  claim: string;
  note: string;
  children: ReactNode;
}) {
  return (
    <Page>
      <div className="account">
        <div className="account__panel" aria-hidden="true">
          <p className="kf-eyebrow">{eyebrow}</p>
          <p className="account__claim">{claim}</p>
          <p className="account__note">{note}</p>
        </div>
        <div className="account__form">
          <section className="kf-card account__card">{children}</section>
        </div>
      </div>
    </Page>
  );
}

function PasswordField({
  value,
  onChange,
  autoComplete,
  invalid,
  counter,
  hint,
}: {
  value: string;
  onChange: (value: string) => void;
  autoComplete: string;
  invalid: boolean;
  counter?: boolean;
  hint?: string;
}) {
  const [shown, setShown] = useState(false);
  return (
    <div className="kf-field">
      <div className="kf-field__top">
        <label className="kf-label" htmlFor="password">
          Lösenord
        </label>
        {counter && (
          <span className="kf-xs kf-muted" aria-live="polite">
            {value.length} av minst {MIN_PASSWORD} tecken
          </span>
        )}
      </div>
      <div className="kf-field__control">
        <input
          id="password"
          className="kf-input password"
          type={shown ? "text" : "password"}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          autoComplete={autoComplete}
          maxLength={MAX_PASSWORD}
          required
          aria-invalid={invalid || undefined}
          aria-describedby={hint ? "password-hint" : undefined}
        />
        <button
          type="button"
          className="kf-input-action"
          aria-pressed={shown}
          aria-label="Visa lösenordet"
          onClick={() => setShown((current) => !current)}
        >
          {shown ? "Dölj" : "Visa"}
        </button>
      </div>
      {hint && (
        <p className="kf-hint" id="password-hint">
          {hint}
        </p>
      )}
    </div>
  );
}

function EmailField({
  value,
  onChange,
  invalid,
}: {
  value: string;
  onChange: (value: string) => void;
  invalid: boolean;
}) {
  return (
    <div className="kf-field">
      <label className="kf-label" htmlFor="email">
        E-post
      </label>
      <input
        id="email"
        className="kf-input"
        type="email"
        value={value}
        onChange={(event) => onChange(event.target.value)}
        autoComplete="email"
        inputMode="email"
        autoCapitalize="none"
        spellCheck={false}
        maxLength={254}
        placeholder="namn@example.se"
        required
        aria-invalid={invalid || undefined}
      />
    </div>
  );
}

function ErrorAlert({ message }: { message: string | null }) {
  const alert = useRef<HTMLDivElement>(null);
  // A new error moves the focus to the first field it is about, so the user can correct it at
  // once; the message itself is announced by the live region.
  useEffect(() => {
    if (!message) return;
    const invalid = alert.current?.closest("form")?.querySelector<HTMLElement>("[aria-invalid='true']");
    invalid?.focus();
  }, [message]);
  return (
    <div aria-live="polite" ref={alert}>
      {message && (
        <div className="kf-alert kf-alert--error" role="alert">
          <Icon name="error" />
          <p>{message}</p>
        </div>
      )}
    </div>
  );
}

/** Runs one request at a time; its error message, or null. */
function useSubmit() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<AuthError | null>(null);
  const inFlight = useRef(false);
  const run = async (work: () => Promise<void>) => {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError(null);
    try {
      await work();
    } catch (failure) {
      setError(failure instanceof AuthError ? failure : new AuthError("Något gick fel. Försök igen.", 0));
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };
  return { busy, error, run };
}

/** One login for everyone: afterwards /api/me says where the account belongs. */
export function LoginPage() {
  const session = useSession()!;
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const { busy, error, run } = useSubmit();

  const submit = (event: FormEvent) => {
    event.preventDefault();
    void run(async () => {
      await login(email.trim(), password);
      // A case from the receipt is claimed before Mina ärenden reads the list.
      const notice = await claimPending();
      const account = await session.refresh();
      if (account) session.navigate(homeOf(account), notice ?? undefined);
    });
  };

  return (
    <AccountLayout
      eyebrow="En inloggning för alla"
      claim="Medborgare och personal loggar in på samma ställe."
      note="Medborgare kommer till Mina ärenden. Personal kommer till Personalvyn."
    >
      <form className="account__fields" onSubmit={submit} noValidate>
        <div className="intro-text">
          <h1 className="kf-h1">Logga in</h1>
          <p className="kf-muted">En inloggning för alla – både medborgare och personal.</p>
        </div>
        <ErrorAlert message={error?.message ?? null} />
        <EmailField value={email} onChange={setEmail} invalid={error?.status === 401} />
        <PasswordField
          value={password}
          onChange={setPassword}
          autoComplete="current-password"
          invalid={error?.status === 401}
        />
        <button
          type="submit"
          className="kf-btn kf-btn--primary kf-btn--lg kf-btn--block"
          disabled={busy || !email.trim() || !password}
        >
          {busy && <span className="kf-spinner" aria-hidden="true" />}
          {busy ? "Loggar in…" : "Logga in"}
        </button>
        <p className="kf-small account__switch">
          Har du inget konto? <Link to="/skapa-konto">Skapa konto</Link>
        </p>
      </form>
    </AccountLayout>
  );
}

const REGISTER_FIELDS: Record<string, string> = {
  email: "E-post: ange en giltig e-postadress.",
  password: `Lösenord: ${MIN_PASSWORD}–${MAX_PASSWORD} tecken.`,
};

/** A citizen account; the account is logged in at once and goes to Mina ärenden. */
export function RegisterPage() {
  const session = useSession()!;
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const { busy, error, run } = useSubmit();
  const longEnough = password.length >= MIN_PASSWORD;

  const submit = (event: FormEvent) => {
    event.preventDefault();
    void run(async () => {
      await register(email.trim(), password);
      const notice = await claimPending();
      const account = await session.refresh();
      if (account) session.navigate(homeOf(account), notice ?? undefined);
    });
  };

  const message =
    error && error.fields.length > 0
      ? error.fields.map((field) => REGISTER_FIELDS[field] ?? field).join(" ")
      : (error?.message ?? null);

  return (
    <AccountLayout
      eyebrow="Valfritt"
      claim="Se alla dina ärenden på ett ställe."
      note="Du kan alltid göra en felanmälan utan konto."
    >
      <form className="account__fields" onSubmit={submit} noValidate>
        <div className="intro-text">
          <h1 className="kf-h1">Skapa konto</h1>
          <p className="kf-muted">Med ett konto ser du alla dina ärenden på ett ställe.</p>
        </div>
        <ErrorAlert message={message} />
        <EmailField
          value={email}
          onChange={setEmail}
          invalid={error?.status === 409 || Boolean(error?.fields.includes("email"))}
        />
        <PasswordField
          value={password}
          onChange={setPassword}
          autoComplete="new-password"
          invalid={Boolean(error?.fields.includes("password"))}
          counter
          hint={`Minst ${MIN_PASSWORD} tecken och högst ${MAX_PASSWORD}. Inga krav på specialtecken – en lång fras fungerar bra.`}
        />
        <div className="account__submit">
          <button
            type="submit"
            className="kf-btn kf-btn--primary kf-btn--lg kf-btn--block"
            disabled={busy || !email.trim() || !longEnough}
          >
            {busy && <span className="kf-spinner" aria-hidden="true" />}
            {busy ? "Skapar konto…" : "Skapa konto"}
          </button>
          <p className="kf-small kf-muted">Kontot skapas och du loggas in direkt.</p>
        </div>
        <p className="kf-small account__switch">
          Har du redan ett konto? <Link to="/logga-in">Logga in</Link>
        </p>
      </form>
    </AccountLayout>
  );
}
