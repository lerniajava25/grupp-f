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
    <section className="card" role="group" aria-labelledby="reporter">
      <h2 id="reporter">Dina uppgifter</h2>
      <p className="hint">
        Vi skickar dina uppgifter bara till kommunen, tillsammans med ärendet, så att de kan
        kontakta dig. De visas inte för någon annan och skickas inte till AI:n. Du får en kod till
        din e-post för att bekräfta adressen innan ärendet skickas.
      </p>

      <label htmlFor="firstName">Förnamn</label>
      <input
        id="firstName"
        value={value.firstName}
        onChange={change("firstName")}
        required
        maxLength={100}
        autoComplete="given-name"
      />

      <label htmlFor="lastName">Efternamn</label>
      <input
        id="lastName"
        value={value.lastName}
        onChange={change("lastName")}
        required
        maxLength={100}
        autoComplete="family-name"
      />

      <label htmlFor="email">E-post</label>
      <input
        id="email"
        type="email"
        value={value.email}
        onChange={change("email")}
        required
        maxLength={254}
        autoComplete="email"
        inputMode="email"
      />

      <label htmlFor="phone">Telefon (valfritt)</label>
      <input
        id="phone"
        type="tel"
        value={value.phone}
        onChange={change("phone")}
        maxLength={30}
        autoComplete="tel"
      />

      <label htmlFor="address">Adress (valfritt)</label>
      <input
        id="address"
        value={value.address}
        onChange={change("address")}
        maxLength={200}
        autoComplete="street-address"
      />
    </section>
  );
}
