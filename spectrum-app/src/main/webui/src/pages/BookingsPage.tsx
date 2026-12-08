import { useCallback, useEffect, useState } from "react";
import { Navigate } from "react-router-dom";
import { ApiError, api, errorText, type Booking, type Hotel, type Page, type Room } from "../api";
import { isoToUa, money } from "../format";
import { isWorker, useSession } from "../session";

const statusNames: Record<string, string> = {
  PENDING: "Очікує підтвердження",
  APPROVED: "Підтверджено",
  CANCELLED: "Скасовано",
};

type Names = { hotels: Record<string, string>; rooms: Record<string, string> };

/** Hotel names and room numbers for the bookings; a missing one falls back to the id. */
async function loadNames(bookings: Booking[]): Promise<Names> {
  const hotelIds = [...new Set(bookings.map((b) => b.hotelId).filter(Boolean))] as string[];
  const roomKeys = [...new Set(bookings.filter((b) => b.hotelId && b.roomId).map((b) => `${b.hotelId}/${b.roomId}`))];
  const hotels = await Promise.all(
    hotelIds.map((id) => api<Hotel>("GET", `/v1/api/hotels/${id}`).then((h) => [id, h.name] as const).catch(() => [id, id] as const)),
  );
  const rooms = await Promise.all(
    roomKeys.map((key) => {
      const [hotelId, roomId] = key.split("/");
      return api<Room>("GET", `/v1/api/hotels/${hotelId}/rooms/${roomId}`)
        .then((r) => [roomId, r.roomNumber] as const)
        .catch(() => [roomId, roomId] as const);
    }),
  );
  return { hotels: Object.fromEntries(hotels), rooms: Object.fromEntries(rooms) };
}

export function BookingsPage() {
  const { user, bookingApi, loading, toast } = useSession();
  const [bookings, setBookings] = useState<Booking[] | null>(null);
  const [names, setNames] = useState<Names>({ hotels: {}, rooms: {} });
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const worker = isWorker(user);

  const load = useCallback(() => {
    if (!bookingApi) return;
    setError(null);
    api<Booking[] | Page<Booking>>("GET", bookingApi.collection)
      .then(async (data) => {
        const items = Array.isArray(data) ? data : data.items;
        setBookings(items);
        setNames(await loadNames(items));
      })
      .catch((e) => setError(errorText(e)));
  }, [bookingApi]);

  useEffect(load, [load]);

  if (loading) return <p className="muted">Завантаження…</p>;
  if (!user) return <Navigate to="/login" replace />;
  if (user.role === "ADMIN") return <div className="alert info">Бронювання переглядають клієнти й працівники готелів.</div>;

  const idOf = (b: Booking) => String(b.bookingId ?? b.id);
  const itemPath = (b: Booking) => bookingApi!.item!.replace(/\{[^}]+\}/, idOf(b));

  // The API requires a JSON body (Content-Type: application/json) for approval and cancellation.
  async function change(b: Booking, method: "PUT" | "DELETE", done: string) {
    setBusyId(idOf(b));
    try {
      await api(method, itemPath(b), method === "DELETE" ? { reason: worker ? "Скасовано працівником готелю" : null } : {});
      toast(done);
      load();
    } catch (e) {
      toast(e instanceof ApiError && e.status === 409 ? "Бронювання вже скасоване або час для цієї дії минув." : errorText(e));
    } finally {
      setBusyId(null);
    }
  }

  return (
    <>
      <h1>{worker ? "Бронювання" : "Мої бронювання"}</h1>
      {!bookingApi ? (
        <div className="alert info">Бронювання ще не ввімкнено в API.</div>
      ) : error ? (
        <div className="alert error" role="alert">
          {error}
        </div>
      ) : !bookings ? (
        <p className="muted">Завантаження…</p>
      ) : bookings.length === 0 ? (
        <div className="alert info">{worker ? "Бронювань поки немає." : "У вас ще немає бронювань."}</div>
      ) : (
        <div className="panel">
          <table>
            <thead>
              <tr>
                <th>Готель</th>
                <th>Кімната</th>
                <th>Дати</th>
                <th>Сума</th>
                <th>Статус</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {bookings.map((b) => {
                const id = idOf(b);
                const open = b.status === "PENDING" || b.status === "APPROVED";
                return (
                  <tr key={id}>
                    <td>{b.hotelName ?? (b.hotelId ? names.hotels[b.hotelId] ?? b.hotelId : "—")}</td>
                    <td>{b.roomNumber ?? (b.roomId ? names.rooms[b.roomId] ?? b.roomId : "—")}</td>
                    <td>
                      {isoToUa(b.checkIn)} — {isoToUa(b.checkOut)}
                    </td>
                    <td>{b.totalPrice === undefined ? "—" : money(b.totalPrice, b.currency)}</td>
                    <td>{statusNames[b.status ?? ""] ?? b.status ?? "—"}</td>
                    <td className="actions">
                      {worker && b.status === "PENDING" ? (
                        <button type="button" disabled={busyId === id} onClick={() => change(b, "PUT", "Бронювання підтверджено.")}>
                          Підтвердити
                        </button>
                      ) : null}
                      {bookingApi.item && open ? (
                        <button className="secondary" type="button" disabled={busyId === id} onClick={() => change(b, "DELETE", "Бронювання скасовано.")}>
                          Скасувати
                        </button>
                      ) : null}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
