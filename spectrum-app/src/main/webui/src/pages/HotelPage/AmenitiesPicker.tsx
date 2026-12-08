import { useEffect, useState } from "react";
import { api, errorText } from "../../api";
import "./AmenitiesPickerStyles.css";

const amenitiesBackEndRoute = "/v1/api/hotels/amenities";

function displayAmenity(amenity: string): string {
  return amenity
    .split(/[-_\s]+/)
    .filter(Boolean)
    .map((word) => word[0].toUpperCase() + word.slice(1))
    .join(" ");
}

function OneAmenity({ amenity, checked = false }: { amenity: string; checked?: boolean }) {
  return (
    <label className="amenity-option">
      <input 
      type="checkbox" 
      name="amenities" 
      value={amenity} 
      defaultChecked={checked} 
      />
      {/* <span className="amenity-checkbox"></span> */}
      <span className="amenity-name">{displayAmenity(amenity)}</span>
    </label>
  );
}

export function AmenitiesPicker({ selected = [] }: { selected?: string[] }) {
  const [amenities, setAmenities] = useState<string[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;

    async function loadAmenities() {
      try {
        const { items } = await api<{ items: string[] }>("GET", amenitiesBackEndRoute);
        if (!cancelled) setAmenities(items);
      } catch (cause) {
        if (!cancelled) setError(errorText(cause));
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    void loadAmenities();
    return () => { cancelled = true; };
  }, []);

  const allAmenities = [...new Set([...amenities, ...selected])];

  return (
    <fieldset className="amenities-area">
      <legend>Зручності</legend>
      {loading ? <p className="muted">Завантаження зручностей…</p> : null}
      {error ? <p className="field-error" role="alert">{error}</p> : null}
      {!loading && !error && amenities.length === 0 ? <p className="muted">Зручностей поки немає.</p> : null}
      <div className="amenities-list">
        {allAmenities.map((amenity) => (
          <OneAmenity key={amenity} amenity={amenity} checked={selected.includes(amenity)} />
        ))}
      </div>
    </fieldset>
  );
}
