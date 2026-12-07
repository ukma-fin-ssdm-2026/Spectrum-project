import { useEffect, useState, type ReactNode } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, errorText, queryString, type Hotel, type Page } from "../api";
import { DateInput, FormAlert, Input, Select, formValues, useFormSubmit } from "../components/Form";
import { Chips, Pager } from "../components/Layout";
import { addressLine, hotelPrice, listFromText, money } from "../format";
import { currencies, fromUah, isCurrency, loadRates, toUah, type Currency, type Rates } from "../rates";

const pageSize = 12;

export function HotelCard({ hotel, currency, rates }: { hotel: Hotel; currency: Currency; rates: Rates | null }) {
  const converted =
    currency !== "UAH" && rates && hotel.pricePerNight ? ` (≈ ${money(fromUah(hotel.pricePerNight, currency, rates), currency)})` : "";
  return (
    <article className="card">
      {hotel.pictureUrl ? (
        <img src={hotel.pictureUrl} alt={hotel.name} loading="lazy" />
      ) : (
        <div className="placeholder" aria-hidden="true">
          🏨
        </div>
      )}
      <div className="body">
        <h3>{hotel.name}</h3>
        <span className="muted">{addressLine(hotel.address)}</span>
        <span className="price">
          {hotelPrice(hotel.pricePerNight)}
          {converted}
        </span>
        <span>★ {Number(hotel.rating || 0).toFixed(1)}</span>
        <Chips items={hotel.amenities ?? []} />
        <Link className="button card-action" to={`/hotels/${hotel.hotelId}`}>
          Переглянути кімнати
        </Link>
      </div>
    </article>
  );
}

/** A filter group that can be collapsed; it starts open when one of its filters is set. */
function FilterGroup({ title, active, summary, children }: { title: string; active: boolean; summary?: string; children: ReactNode }) {
  return (
    <details className="filter-group" open={active || undefined}>
      <summary>
        <span>{title}</span>
        {summary ? <span className="filter-summary">{summary}</span> : null}
      </summary>
      <div className="filter-fields">{children}</div>
    </details>
  );
}

const range = (from: string | null, to: string | null, unit = "") =>
  from && to ? `${from}–${to}${unit}` : from ? `від ${from}${unit}` : to ? `до ${to}${unit}` : "";

export function HotelsPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const [data, setData] = useState<Page<Hotel> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [rates, setRates] = useState<Rates | null>(null);
  const page = Number(params.get("page") ?? 0);
  const currency: Currency = isCurrency(params.get("currency")) ? (params.get("currency") as Currency) : "UAH";
  const minPrice = params.get("minPrice");
  const maxPrice = params.get("maxPrice");
  const minRating = params.get("minRating");
  const maxRating = params.get("maxRating");
  const amenities = params.getAll("amenity");

  const { errors, onSubmit } = useFormSubmit([], async (form) => {
    const v = formValues(form);
    navigate("/?" + queryString({ ...v, currency: v.currency === "UAH" ? "" : v.currency, amenity: listFromText(v.amenity ?? ""), page: 0 }));
  });

  useEffect(() => {
    let cancelled = false;
    async function search() {
      setError(null);
      try {
        // Prices in the API are in UAH: convert the typed amounts with the NBU rate.
        let min = minPrice;
        let max = maxPrice;
        if (currency !== "UAH") {
          const loaded = await loadRates();
          if (cancelled) return;
          setRates(loaded);
          min = minPrice ? String(toUah(Number(minPrice), currency, loaded)) : null;
          max = maxPrice ? String(toUah(Number(maxPrice), currency, loaded)) : null;
        }
        const query = queryString({
          location: params.get("location"),
          checkIn: params.get("checkIn"),
          checkOut: params.get("checkOut"),
          minPrice: min,
          maxPrice: max,
          minRating,
          maxRating,
          amenity: amenities,
          sortBy: params.get("sortBy"),
          sortOrder: params.get("sortOrder"),
          page,
          limit: pageSize,
        });
        const result = await api<Page<Hotel>>("GET", `/v1/api/hotels?${query}`);
        if (!cancelled) setData(result);
      } catch (e) {
        if (cancelled) return;
        setData(null);
        setError(e instanceof Error && e.message.startsWith("NBU") ? "Не вдалося отримати курс НБУ. Оберіть гривні або спробуйте пізніше." : errorText(e));
      }
    }
    search();
    return () => {
      cancelled = true;
    };
    // every value used above is derived from params
  }, [params]);

  function goToPage(next: number) {
    const copy = new URLSearchParams(params);
    copy.set("page", String(next));
    navigate("/?" + copy.toString());
  }

  return (
    <>
      <h1>Знайдіть готель</h1>
      <form className="search panel" aria-label="Пошук готелів" noValidate onSubmit={onSubmit} key={params.toString()}>
        <FormAlert errors={errors} />
        <div className="search-main">
          <Input label="Місто або район" name="location" errors={errors} defaultValue={params.get("location") ?? ""} placeholder="Kyiv" maxLength={30} />
          <DateInput label="Заїзд" name="checkIn" errors={errors} value={params.get("checkIn")} />
          <DateInput label="Виїзд" name="checkOut" errors={errors} value={params.get("checkOut")} />
          <Select label="Сортувати за" name="sortBy" defaultValue={params.get("sortBy") ?? "RATING"} options={[["RATING", "рейтингом"], ["PRICE_PER_NIGHT", "ціною"]]} />
          <Select label="Порядок" name="sortOrder" defaultValue={params.get("sortOrder") ?? "DESC"} options={[["DESC", "спадання"], ["ASC", "зростання"]]} />
        </div>

        <div className="filter-groups">
          <FilterGroup title="Ціна за ніч" active={Boolean(minPrice || maxPrice)} summary={range(minPrice, maxPrice, ` ${currency}`)}>
            <Input label="Від" name="minPrice" type="number" min={0} step="0.01" errors={errors} defaultValue={minPrice ?? ""} />
            <Input label="До" name="maxPrice" type="number" min={0} step="0.01" errors={errors} defaultValue={maxPrice ?? ""} />
            <Select label="Валюта" name="currency" defaultValue={currency} options={currencies.map((c) => [c, c])} />
            <p className="muted hint">Ціна готелю — найнижча ціна його активних кімнат у гривнях; суми в USD та EUR перераховуються за курсом НБУ на сьогодні.</p>
          </FilterGroup>
          <FilterGroup title="Рейтинг" active={Boolean(minRating || maxRating)} summary={range(minRating, maxRating, " ★")}>
            <Input label="Від" name="minRating" type="number" min={0} max={5} step="0.1" errors={errors} defaultValue={minRating ?? ""} />
            <Input label="До" name="maxRating" type="number" min={0} max={5} step="0.1" errors={errors} defaultValue={maxRating ?? ""} />
          </FilterGroup>
          <FilterGroup title="Зручності" active={amenities.length > 0} summary={amenities.join(", ")}>
            <Input label="Зручності (через кому)" name="amenity" errors={errors} defaultValue={amenities.join(", ")} placeholder="Wi-Fi, Pool" />
          </FilterGroup>
        </div>

        <div className="actions">
          <button type="submit">Шукати</button>
          <Link className="button secondary" to="/">
            Скинути фільтри
          </Link>
        </div>
      </form>

      <section aria-live="polite" aria-label="Результати пошуку">
        {error ? (
          <div className="alert error" role="alert">
            {error}
          </div>
        ) : !data ? (
          <p className="muted">Пошук…</p>
        ) : (
          <>
            <p className="muted">
              Знайдено готелів: {data.totalItems}
              {currency !== "UAH" && rates ? ` · курс НБУ на ${rates.date}: 1 ${currency} = ${rates.perUnit[currency]} UAH` : ""}
            </p>
            {data.items.length ? (
              <div className="cards">
                {data.items.map((hotel) => (
                  <HotelCard key={hotel.hotelId} hotel={hotel} currency={currency} rates={rates} />
                ))}
              </div>
            ) : (
              <div className="alert info">Нічого не знайдено. Змініть фільтри.</div>
            )}
            <Pager page={page} totalPages={data.totalPages} onPage={goToPage} />
          </>
        )}
      </section>
    </>
  );
}
