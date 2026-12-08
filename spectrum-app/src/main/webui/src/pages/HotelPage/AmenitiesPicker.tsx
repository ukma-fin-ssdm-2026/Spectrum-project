import { useEffect, useState } from "react";
import { api, errorText, queryString, type Page } from "../../api";
import "./AmenitiesPickerStyles.css";

const amenitiesBackEndRoute = "/v1/api/hotels/amenities";
const AMENITIES_PAGE_SIZE = 100;
// const TEST_AMENITIES = ["balcony", "air-cond", "air-cond", "e", "window", "air-4", "air-cond", "air-5", "air-cond", "air-cond", "air-cond", "air-cond", "air-cond", "air-cond", "air-cond", "air-cond", "air-cond"];
const TEST_AMENITIES = ["balcony", "window"];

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
        const firstPage = await api<Page<string>>(
          "GET",
          `${amenitiesBackEndRoute}?${queryString({ limit: AMENITIES_PAGE_SIZE, page: 0 })}`,
        );
        const remainingPages = await Promise.all(
          Array.from({ length: Math.max(0, firstPage.totalPages - 1) }, (_, index) =>
            api<Page<string>>(
              "GET",
              `${amenitiesBackEndRoute}?${queryString({ limit: AMENITIES_PAGE_SIZE, page: index + 1 })}`,
            ),
          ),
        );
        if (!cancelled) setAmenities([...firstPage.items, ...remainingPages.flatMap((page) => page.items)]);
      } catch (cause) {
        if (!cancelled) {
          setAmenities(TEST_AMENITIES);
          setError(`${errorText(cause)} Showing test amenities.`);
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    }

    void loadAmenities();
    return () => { cancelled = true; };
  }, []);

  const allAmenities = [...new Set([...amenities, ...selected])];

  return (
    (amenities.length > 0)? 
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
 : 
<></>
  );
}
