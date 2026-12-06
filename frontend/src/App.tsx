import { useState } from "react";
import { MapContainer, TileLayer, Marker, useMapEvents } from "react-leaflet";
import "leaflet/dist/leaflet.css";
import "./App.css";

type Position = {
  lat: number;
  lng: number;
};

const defaultPosition: Position = {
  lat: 57.7089,
  lng: 11.9746,
};

function LocationPicker({
                          position,
                          onChange,
                        }: {
  position: Position;
  onChange: (position: Position) => void;
}) {
  useMapEvents({
    click(event) {
      onChange({
        lat: event.latlng.lat,
        lng: event.latlng.lng,
      });
    },
  });

  return <Marker position={position} />;
}

function App() {
  const [image, setImage] = useState<string | null>(null);
  const [title, setTitle] = useState("");
  const [category, setCategory] = useState("");
  const [description, setDescription] = useState("");
  const [position, setPosition] = useState(defaultPosition);
  const [submitted, setSubmitted] = useState(false);

  function handleImageChange(
      event: React.ChangeEvent<HTMLInputElement>,
  ) {
    const file = event.target.files?.[0];

    if (!file) return;

    if (!file.type.startsWith("image/")) {
      alert("Välj en bildfil.");
      return;
    }

    // Free the previous preview before creating a new one.
    if (image) URL.revokeObjectURL(image);

    const imageUrl = URL.createObjectURL(file);
    setImage(imageUrl);
  }

  function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();

    const report = {
      title,
      category,
      description,
      latitude: position.lat,
      longitude: position.lng,
    };

    console.log("Felanmälan:", report);

    setSubmitted(true);
  }

  return (
      <div className="app">
        <header className="header">
          <div className="logo">KommunFix</div>
          <span>Enklare felanmälan</span>
        </header>

        <main className="container">
          <section className="intro">
            <h1>Ny felanmälan</h1>
            <p>
              Hjälp oss att förbättra den offentliga miljön.
              Beskriv problemet och markera var det finns.
            </p>
          </section>

          {submitted ? (
              <section className="success">
                <h2>Felanmälan skapad!</h2>
                <p>
                  Din felanmälan har registrerats i
                  demonstrationsläget.
                </p>
                <button
                    onClick={() => {
                      setSubmitted(false);
                      setTitle("");
                      setCategory("");
                      setDescription("");
                      if (image) URL.revokeObjectURL(image);
                      setImage(null);
                    }}
                >
                  Skapa en ny felanmälan
                </button>
              </section>
          ) : (
              <form onSubmit={handleSubmit} className="form">
                <section className="card">
                  <h2>1. Fotografi</h2>
                  <p>Ladda upp en bild på problemet.</p>

                  <label className="upload">
                    {image ? (
                        <img src={image} alt="Förhandsvisning" />
                    ) : (
                        <span>Välj eller dra in en bild</span>
                    )}

                    <input
                        type="file"
                        accept="image/*"
                        onChange={handleImageChange}
                    />
                  </label>
                </section>

                <section className="card">
                  <h2>2. Beskriv problemet</h2>

                  <label htmlFor="title">Rubrik</label>
                  <input
                      id="title"
                      value={title}
                      onChange={(event) => setTitle(event.target.value)}
                      placeholder="Exempel: Potthål i vägbanan"
                      required
                  />

                  <label htmlFor="category">Kategori</label>
                  <select
                      id="category"
                      value={category}
                      onChange={(event) => setCategory(event.target.value)}
                      required
                  >
                    <option value="">Välj kategori</option>
                    {/* The display names of se.kommunfix.ai.Category in the backend. */}
                    <option value="Gator och vägar">Gator och vägar</option>
                    <option value="Gatubelysning">Gatubelysning</option>
                    <option value="Parker och grönområden">Parker och grönområden</option>
                    <option value="Träd och vegetation">Träd och vegetation</option>
                    <option value="Klotter och skadegörelse">Klotter och skadegörelse</option>
                    <option value="Nedskräpning och avfall">Nedskräpning och avfall</option>
                    <option value="Skyltar och trafiksignaler">Skyltar och trafiksignaler</option>
                    <option value="Vatten och avlopp">Vatten och avlopp</option>
                    <option value="Snö och halka">Snö och halka</option>
                    <option value="Övrigt">Övrigt</option>
                  </select>

                  <label htmlFor="description">Beskrivning</label>
                  <textarea
                      id="description"
                      value={description}
                      onChange={(event) =>
                          setDescription(event.target.value)
                      }
                      placeholder="Beskriv vad som har hänt..."
                      rows={4}
                      required
                  />
                </section>

                <section className="card">
                  <h2>3. Geografisk position</h2>
                  <p>Klicka på kartan för att markera platsen.</p>

                  <MapContainer
                      center={[position.lat, position.lng]}
                      zoom={13}
                      className="map"
                  >
                    <TileLayer
                        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
                        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
                    />
                    <LocationPicker
                        position={position}
                        onChange={setPosition}
                    />
                  </MapContainer>

                  <div className="coordinates">
                    <p>
                      Latitud: {position.lat.toFixed(5)}
                    </p>
                    <p>
                      Longitud: {position.lng.toFixed(5)}
                    </p>
                    <p>
                      Identifierad kommun: <strong>Demo – Göteborg</strong>
                    </p>
                  </div>
                </section>

                <button type="submit" className="submit-button">
                  Skicka felanmälan
                </button>
              </form>
          )}
        </main>

        <footer>
          KommunFix – En enklare väg till en bättre offentlig miljö
        </footer>
      </div>
  );
}

export default App;
