import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { api, errorText, queryString, type Hotel, type Page, type Room } from "../api";
import { DateInput, FormAlert, Input, Select, formValues, useFormSubmit } from "../components/Form";
import { Chips, Pager } from "../components/Layout";
import { addressLine, hotelPrice, listFromText, money, roomTypeNames } from "../format";
import { isStaff, useSession } from "../session";

const roomTypeOptions: [string, string][] = [["SINGLE", "Одномісна"], ["DOUBLE", "Двомісна"], ["SUITE", "Люкс"]];

export function RoomForm({ hotelId, room, onSaved }: { hotelId: string; room?: Room; onSaved: () => void }) {
  const { toast } = useSession();
  const editing = Boolean(room);
  const fields = ["roomNumber", "roomType", "amount", "currency", "roomStatus", "amenities"];
  const { errors, busy, onSubmit } = useFormSubmit(fields, async (form) => {
    const v = formValues(form);
    const body = {
      roomNumber: v.roomNumber || null,
      roomType: v.roomType,
      pricePerNight: v.amount === "" ? null : { amount: Number(v.amount), currency: v.currency.toUpperCase() },
      roomStatus: v.roomStatus,
      amenities: listFromText(v.amenities ?? ""),
    };
    const saved = editing
      ? await api<Room>("PUT", `/v1/api/hotels/${hotelId}/rooms/${room!.roomId}`, body)
      : await api<Room>("POST", `/v1/api/hotels/${hotelId}/rooms`, body);
    toast(editing ? `Кімнату ${saved.roomNumber} збережено.` : `Кімнату ${saved.roomNumber} додано.`);
    if (!editing) form.reset();
    onSaved();
  });

  return (
    <form className="grid panel" aria-label={editing ? "Редагування кімнати" : "Нова кімната"} noValidate onSubmit={onSubmit}>
      <FormAlert errors={errors} />
      <Input label="Номер кімнати" name="roomNumber" errors={errors} defaultValue={room?.roomNumber ?? ""} required={!editing} minLength={3} maxLength={40} />
      <Select label="Тип" name="roomType" defaultValue={room?.roomType ?? "DOUBLE"} options={roomTypeOptions} />
      <Input label="Ціна за ніч" name="amount" type="number" min={0} step="0.01" errors={errors} defaultValue={room?.pricePerNight?.amount ?? ""} required={!editing} />
      <Input label="Валюта" name="currency" errors={errors} defaultValue={room?.pricePerNight?.currency ?? "UAH"} required={!editing} maxLength={3} />
      <Select label="Статус" name="roomStatus" defaultValue={room?.roomStatus ?? "ACTIVE"} options={[["ACTIVE", "Активна"], ["INACTIVE", "Неактивна"]]} />
      <Input label="Зручності (через кому)" name="amenities" errors={errors} defaultValue={(room?.amenities ?? []).join(", ")} />
      <div className="actions">
        <button type="submit" disabled={busy}>
          {editing ? "Зберегти" : "Додати кімнату"}
        </button>
      </div>
    </form>
  );
}

function BookingForm({ hotelId, room, checkIn, checkOut }: { hotelId: string; room: Room; checkIn: string; checkOut: string }) {
  const { user, bookingApi, toast } = useSession();
  const navigate = useNavigate();
  const { errors, busy, onSubmit } = useFormSubmit(["checkIn", "checkOut"], async (form) => {
    if (!user) {
      navigate("/login");
      return;
    }
    const v = formValues(form);
    await api("POST", bookingApi!.collection, { hotelId, roomId: room.roomId, checkIn: v.checkIn, checkOut: v.checkOut });
    toast(`Кімнату ${room.roomNumber} заброньовано.`);
    navigate("/bookings");
  });
  return (
    <form className="booking" aria-label={`Бронювання кімнати ${room.roomNumber}`} noValidate onSubmit={onSubmit}>
      <FormAlert errors={errors} />
      <DateInput label="Заїзд" name="checkIn" errors={errors} value={checkIn} required />
      <DateInput label="Виїзд" name="checkOut" errors={errors} value={checkOut} required />
      <button type="submit" disabled={busy}>
        Забронювати
      </button>
    </form>
  );
}

function RoomCard({ hotelId, room, checkIn, checkOut, onSaved }: { hotelId: string; room: Room; checkIn: string; checkOut: string; onSaved: () => void }) {
  const { user, bookingApi } = useSession();
  const [editing, setEditing] = useState(false);
  if (editing) return <RoomForm hotelId={hotelId} room={room} onSaved={() => { setEditing(false); onSaved(); }} />;
  const active = room.roomStatus === "ACTIVE";
  return (
    <article className="card">
      <div className="body">
        <h3>
          Кімната {room.roomNumber}
          <span className={active ? "badge" : "badge inactive"}>{active ? "активна" : "неактивна"}</span>
        </h3>
        <span>{roomTypeNames[room.roomType] ?? room.roomType}</span>
        <span className="price">{money(room.pricePerNight?.amount, room.pricePerNight?.currency)} / ніч</span>
        <Chips items={room.amenities ?? []} />
        {bookingApi && active ? <BookingForm hotelId={hotelId} room={room} checkIn={checkIn} checkOut={checkOut} /> : null}
        {isStaff(user) ? (
          <button className="secondary" type="button" onClick={() => setEditing(true)}>
            Редагувати
          </button>
        ) : null}
      </div>
    </article>
  );
}

export function HotelPage() {
  const { hotelId = "" } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const { user, bookingApi } = useSession();
  const [hotel, setHotel] = useState<Hotel | null>(null);
  const [hotelError, setHotelError] = useState<string | null>(null);
  const [rooms, setRooms] = useState<Page<Room> | null>(null);
  const [roomsError, setRoomsError] = useState<string | null>(null);

  const filters = {
    checkIn: params.get("checkIn") ?? "",
    checkOut: params.get("checkOut") ?? "",
    roomType: params.get("roomType") ?? "",
    sortBy: params.get("sortBy") ?? "ROOM_NUMBER",
    sortOrder: params.get("sortOrder") ?? "ASC",
    page: Number(params.get("page") ?? 0),
  };
  const roomsQuery = queryString({ ...filters, limit: 12 });

  const loadRooms = useCallback(() => {
    setRoomsError(null);
    api<Page<Room>>("GET", `/v1/api/hotels/${encodeURIComponent(hotelId)}/rooms?${roomsQuery}`)
      .then(setRooms)
      .catch((e) => setRoomsError(errorText(e)));
  }, [hotelId, roomsQuery]);

  useEffect(() => {
    setHotelError(null);
    api<Hotel>("GET", `/v1/api/hotels/${encodeURIComponent(hotelId)}`)
      .then(setHotel)
      .catch((e) => setHotelError(errorText(e)));
  }, [hotelId]);

  useEffect(loadRooms, [loadRooms]);

  const { errors, onSubmit } = useFormSubmit([], async (form) => {
    navigate(`/hotels/${hotelId}?` + queryString({ ...formValues(form), page: 0 }));
  });

  if (hotelError) {
    return (
      <>
        <div className="alert error" role="alert">
          {hotelError}
        </div>
        <Link to="/">← До пошуку</Link>
      </>
    );
  }
  if (!hotel) return <p className="muted">Завантаження…</p>;

  return (
    <>
      <Link to="/">← До пошуку</Link>
      <div className="panel">
        <h1>{hotel.name}</h1>
        <p className="muted">{addressLine(hotel.address)}</p>
        <p>
          <span className="price">{hotelPrice(hotel.pricePerNight)}</span> · ★ {Number(hotel.rating || 0).toFixed(1)}
        </p>
        <Chips items={hotel.amenities ?? []} />
      </div>

      <h2>Кімнати</h2>
      {!bookingApi && user ? <p className="muted">Бронювання з'явиться, щойно його ввімкнуть в API.</p> : null}
      <form className="grid panel" aria-label="Фільтр кімнат" noValidate onSubmit={onSubmit} key={params.toString()}>
        <FormAlert errors={errors} />
        <DateInput label="Заїзд" name="checkIn" errors={errors} value={filters.checkIn} />
        <DateInput label="Виїзд" name="checkOut" errors={errors} value={filters.checkOut} />
        <Select label="Тип" name="roomType" defaultValue={filters.roomType} options={[["", "будь-який"], ...roomTypeOptions]} />
        <Select label="Сортувати за" name="sortBy" defaultValue={filters.sortBy} options={[["ROOM_NUMBER", "номером"], ["PRICE_PER_NIGHT", "ціною"]]} />
        <Select label="Порядок" name="sortOrder" defaultValue={filters.sortOrder} options={[["ASC", "зростання"], ["DESC", "спадання"]]} />
        <div className="actions">
          <button type="submit">Показати</button>
        </div>
      </form>

      <section aria-live="polite" aria-label="Кімнати готелю">
        {roomsError ? (
          <div className="alert error" role="alert">
            {roomsError}
          </div>
        ) : !rooms ? (
          <p className="muted">Завантаження кімнат…</p>
        ) : rooms.items.length ? (
          <>
            <div className="cards">
              {rooms.items.map((room) => (
                <RoomCard key={room.roomId} hotelId={hotelId} room={room} checkIn={filters.checkIn} checkOut={filters.checkOut} onSaved={loadRooms} />
              ))}
            </div>
            <Pager
              page={filters.page}
              totalPages={rooms.totalPages}
              onPage={(p) => {
                const copy = new URLSearchParams(params);
                copy.set("page", String(p));
                navigate(`/hotels/${hotelId}?` + copy.toString());
              }}
            />
          </>
        ) : (
          <div className="alert info">Кімнат за цими фільтрами немає.</div>
        )}
      </section>

      {isStaff(user) ? (
        <>
          <h2>Додати кімнату</h2>
          <RoomForm hotelId={hotelId} onSaved={loadRooms} />
        </>
      ) : null}
    </>
  );
}
