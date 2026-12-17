import type { ChangeEvent } from "react";
import type { Reporter } from "./cases";

/**
 * Who reports: first name, last name and email are required, phone and address optional. The
 * values come from outside (App), so login can fill them in from the user's profile.
 */
export default function ReporterFields({
  value,
  onChange,
}: {
  value: Reporter;
  onChange: (reporter: Reporter) => void;
}) {
  const change = (field: keyof Reporter) => (event: ChangeEvent<HTMLInputElement>) =>
    onChange({ ...value, [field]: event.target.value });

  return (
    <section className="kf-card card" role="group" aria-labelledby="reporter">
      <div>
        <p className="kf-eyebrow">Kontakt</p>
        <h2 className="kf-h2" id="reporter">
          Dina uppgifter
        </h2>
      </div>
      <p className="kf-small kf-muted hint">
        Vi skickar dina uppgifter bara till kommunen, tillsammans med ärendet, så att de kan
        kontakta dig. De visas inte för någon annan och skickas inte till AI:n. Du får en kod till
        din e-post för att bekräfta adressen innan ärendet skickas.
      </p>

      <div className="kf-field">
        <label className="kf-label" htmlFor="firstName">
          Förnamn
        </label>
        <input
          className="kf-input"
          id="firstName"
          value={value.firstName}
          onChange={change("firstName")}
          required
          maxLength={100}
          autoComplete="given-name"
          autoCapitalize="words"
          spellCheck={false}
        />
      </div>

      <div className="kf-field">
        <label className="kf-label" htmlFor="lastName">
          Efternamn
        </label>
        <input
          className="kf-input"
          id="lastName"
          value={value.lastName}
          onChange={change("lastName")}
          required
          maxLength={100}
          autoComplete="family-name"
          autoCapitalize="words"
          spellCheck={false}
        />
      </div>

      <div className="kf-field">
        <label className="kf-label" htmlFor="email">
          E-post
        </label>
        <input
          className="kf-input"
          id="email"
          type="email"
          value={value.email}
          onChange={change("email")}
          required
          maxLength={254}
          autoComplete="email"
          inputMode="email"
          autoCapitalize="none"
          spellCheck={false}
        />
      </div>

      <div className="kf-field">
        <label className="kf-label" htmlFor="phone">
          Telefon (valfritt)
        </label>
        <input
          className="kf-input"
          id="phone"
          type="tel"
          value={value.phone}
          onChange={change("phone")}
          maxLength={30}
          autoComplete="tel"
          inputMode="tel"
        />
      </div>

      <div className="kf-field">
        <label className="kf-label" htmlFor="address">
          Adress (valfritt)
        </label>
        <input
          className="kf-input"
          id="address"
          value={value.address}
          onChange={change("address")}
          maxLength={200}
          autoComplete="street-address"
        />
      </div>
    </section>
  );
}
