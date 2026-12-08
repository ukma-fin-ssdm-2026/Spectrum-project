import { HashRouter, Link, Route, Routes } from "react-router-dom";
import { Layout } from "./components/Layout";
import { AuthPage, InvitationsPage, NewHotelPage, WorkerRegistrationPage } from "./pages/AccountPages";
import { BookingsPage } from "./pages/BookingsPage";
import { HotelPage } from "./pages/HotelPage/HotelPage";
import { HotelsPage } from "./pages/HotelsPage";
import { SessionProvider } from "./session";

// Hash routes (/#/hotels/...) work without server-side routing: Quarkus serves only index.html.
export function AppRoutes() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<HotelsPage />} />
        <Route path="login" element={<AuthPage mode="login" key="login" />} />
        <Route path="register" element={<AuthPage mode="register" key="register" />} />
        <Route path="register/worker" element={<WorkerRegistrationPage />} />
        <Route path="hotels/new" element={<NewHotelPage />} />
        <Route path="hotels/:hotelId" element={<HotelPage />} />
        <Route path="admin/invitations" element={<InvitationsPage />} />
        <Route path="bookings" element={<BookingsPage />} />
        <Route
          path="*"
          element={
            <>
              <div className="alert error">Сторінку не знайдено.</div>
              <Link to="/">На головну</Link>
            </>
          }
        />
      </Route>
    </Routes>
  );
}

export function App() {
  return (
    <SessionProvider>
      <HashRouter>
        <AppRoutes />
      </HashRouter>
    </SessionProvider>
  );
}
