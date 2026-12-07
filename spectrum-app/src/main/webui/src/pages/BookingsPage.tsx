import { useCallback, useEffect, useState } from "react";
import { Navigate } from "react-router-dom";
import { api, errorText, type Booking, type Page } from "../api";
import { isoToUa } from "../format";
import { useSession } from "../session";

export function BookingsPage() {
  const { user, bookingApi, loading, toast } = useSession();
  const [bookings, setBookings] = useState<Booking[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    if (!bookingApi) return;
    setError(null);
    api<Booking[] | Page<Booking>>("GET", bookingApi.collection)
      .then((data) => setBookings(Array.isArray(data) ? data : data.items))
      .catch((e) => setError(errorText(e)));
  }, [bookingApi]);

  useEffect(load, [load]);

  if (loading) return <p className="muted">Завантаження…</p>;
  if (!user) return <Navigate to="/login" replace />;

  async function cancel(booking: Booking) {
    try {
      await api("DELETE", bookingApi!.item!.replace(/\{[^}]+\}/, String(booking.bookingId ?? booking.id)));
      toast("Бронювання скасовано.");
      load();
    } catch (e) {
      toast(errorText(e));
    }
  }

  return (
    <>
      <h1>Мої бронювання</h1>
      {!bookingApi ? (
        <div className="alert info">Бронювання ще не ввімкнено в API.</div>
      ) : error ? (
        <div className="alert error" role="alert">
          {error}
        </div>
      ) : !bookings ? (
        <p className="muted">Завантаження…</p>
      ) : bookings.length === 0 ? (
        <div className="alert info">У вас ще немає бронювань.</div>
      ) : (
        <div className="panel">
          <table>
            <thead>
              <tr>
                <th>Готель</th>
                <th>Кімната</th>
                <th>Дати</th>
                <th>Статус</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {bookings.map((b) => (
                <tr key={String(b.bookingId ?? b.id)}>
                  <td>{b.hotelName ?? b.hotelId ?? "—"}</td>
                  <td>{b.roomNumber ?? b.roomId ?? "—"}</td>
                  <td>
                    {isoToUa(b.checkIn)} — {isoToUa(b.checkOut)}
                  </td>
                  <td>{b.status ?? "—"}</td>
                  <td>
                    {bookingApi.item && b.status !== "CANCELLED" ? (
                      <button className="secondary" type="button" onClick={() => cancel(b)}>
                        Скасувати
                      </button>
                    ) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
