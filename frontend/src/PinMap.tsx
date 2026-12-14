import { divIcon } from "leaflet";
import { MapContainer, Marker, TileLayer, useMapEvents } from "react-leaflet";
import "leaflet/dist/leaflet.css";
import type { Position } from "./api";

// Drawn with CSS: Leaflet's own marker image is not found in a Vite build.
// Leaflet moves the outer element with a transform, so only the inner one may be rotated.
const pin = divIcon({
  className: "",
  html: '<span class="pin"></span>',
  iconSize: [28, 28],
  iconAnchor: [14, 34],
});

type Props = {
  center: Position;
  position: Position | null;
  onChange: (position: Position) => void;
};

function Pin({ position, onChange }: Omit<Props, "center">) {
  useMapEvents({
    click({ latlng }) {
      const { lat, lng } = latlng.wrap();
      onChange({ latitude: lat, longitude: lng });
    },
  });
  return position && <Marker position={[position.latitude, position.longitude]} icon={pin} />;
}

/** A map where a press places the pin. */
export default function PinMap({ center, position, onChange }: Props) {
  return (
    <MapContainer center={[center.latitude, center.longitude]} zoom={13} className="map">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      <Pin position={position} onChange={onChange} />
    </MapContainer>
  );
}
