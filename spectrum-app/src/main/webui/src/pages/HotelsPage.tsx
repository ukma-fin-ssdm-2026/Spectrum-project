import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, errorText, queryString, type Hotel, type Page } from "../api";
import { DateInput, FormAlert, Input, Select, formValues, useFormSubmit } from "../components/Form";
import { Chips, Pager } from "../components/Layout";
import { addressLine, listFromText, money } from "../format";

const pageSize = 12;

export function HotelCard({ hotel }: { hotel: Hotel }) {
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
        <span className="price">{money(hotel.pricePerNight)} / ніч</span>
        <span>★ {Number(hotel.rating || 0).toFixed(1)}</span>
        <Chips items={hotel.amenities ?? []} />
        <Link className="button card-action" to={`/hotels/${hotel.hotelId}`}>
          Переглянути кімнати
        </Link>
      </div>
    </article>
  );
}

export function HotelsPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const [data, setData] = useState<Page<Hotel> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const page = Number(params.get("page") ?? 0);

  const { errors, onSubmit } = useFormSubmit([], async (form) => {
    const v = formValues(form);
    navigate("/?" + queryString({ ...v, amenity: listFromText(v.amenity ?? ""), page: 0 }));
  });

  useEffect(() => {
    const query = queryString({
      location: params.get("location"),
      checkIn: params.get("checkIn"),
      checkOut: params.get("checkOut"),
      minPrice: params.get("minPrice"),
      maxPrice: params.get("maxPrice"),
      minRating: params.get("minRating"),
      maxRating: params.get("maxRating"),
      amenity: params.getAll("amenity"),
      sortBy: params.get("sortBy"),
      sortOrder: params.get("sortOrder"),
      page,
      limit: pageSize,
    });
    setError(null);
    api<Page<Hotel>>("GET", `/v1/api/hotels?${query}`)
      .then(setData)
      .catch((e) => {
        setData(null);
        setError(errorText(e));
      });
  }, [params, page]);

  function goToPage(next: number) {
    const copy = new URLSearchParams(params);
    copy.set("page", String(next));
    navigate("/?" + copy.toString());
  }

  return (
    <>
      <h1>Знайдіть готель</h1>
      <form className="grid panel" aria-label="Пошук готелів" noValidate onSubmit={onSubmit} key={params.toString()}>
        <FormAlert errors={errors} />
        <Input label="Місто або район" name="location" errors={errors} defaultValue={params.get("location") ?? ""} placeholder="Kyiv" maxLength={30} />
        <DateInput label="Заїзд" name="checkIn" errors={errors} value={params.get("checkIn")} />
        <DateInput label="Виїзд" name="checkOut" errors={errors} value={params.get("checkOut")} />
        <Input label="Ціна від" name="minPrice" type="number" min={0} step="0.01" errors={errors} defaultValue={params.get("minPrice") ?? ""} />
        <Input label="Ціна до" name="maxPrice" type="number" min={0} step="0.01" errors={errors} defaultValue={params.get("maxPrice") ?? ""} />
        <Input label="Рейтинг від" name="minRating" type="number" min={0} max={5} step="0.1" errors={errors} defaultValue={params.get("minRating") ?? ""} />
        <Input label="Рейтинг до" name="maxRating" type="number" min={0} max={5} step="0.1" errors={errors} defaultValue={params.get("maxRating") ?? ""} />
        <Input label="Зручності (через кому)" name="amenity" errors={errors} defaultValue={params.getAll("amenity").join(", ")} placeholder="Wi-Fi, Pool" />
        <Select label="Сортувати за" name="sortBy" defaultValue={params.get("sortBy") ?? "RATING"} options={[["RATING", "рейтингом"], ["PRICE_PER_NIGHT", "ціною"]]} />
        <Select label="Порядок" name="sortOrder" defaultValue={params.get("sortOrder") ?? "DESC"} options={[["DESC", "спадання"], ["ASC", "зростання"]]} />
        <div className="actions">
          <button type="submit">Шукати</button>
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
            <p className="muted">Знайдено готелів: {data.totalItems}</p>
            {data.items.length ? (
              <div className="cards">
                {data.items.map((hotel) => (
                  <HotelCard key={hotel.hotelId} hotel={hotel} />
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
