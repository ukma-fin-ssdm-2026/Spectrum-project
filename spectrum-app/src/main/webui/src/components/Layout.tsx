import { Link, NavLink, Outlet, useNavigate } from "react-router-dom";
import { isAdmin, isStaff, isWorker, useSession } from "../session";

const navClass = ({ isActive }: { isActive: boolean }) => (isActive ? "nav-button active" : "nav-button");

export function Layout() {
  const { user, bookingApi, logout, message } = useSession();
  const navigate = useNavigate();

  async function onLogout() {
    await logout();
    navigate("/");
  }

  return (
    <>
      <header className="topbar">
        <Link className="brand" to="/">
          Spectrum
        </Link>
        <nav aria-label="Головне меню">
          <NavLink className={navClass} to="/" end>
            Готелі
          </NavLink>
          {user && bookingApi && !isAdmin(user) ? (
            <NavLink className={navClass} to="/bookings">
              {isWorker(user) ? "Бронювання" : "Мої бронювання"}
            </NavLink>
          ) : null}
          {isStaff(user) ? (
            <NavLink className={navClass} to="/hotels/new">
              Новий готель
            </NavLink>
          ) : null}
          {isAdmin(user) ? (
            <NavLink className={navClass} to="/admin/invitations">
              Запросити працівника
            </NavLink>
          ) : null}
          {user ? (
            <>
              <span className="user">
                {user.email}
                <span className="badge">{user.role}</span>
              </span>
              <button className="nav-button" type="button" onClick={onLogout}>
                Вийти
              </button>
            </>
          ) : (
            <>
              <NavLink className={navClass} to="/login">
                Увійти
              </NavLink>
              <NavLink className={navClass} to="/register">
                Реєстрація
              </NavLink>
            </>
          )}
        </nav>
      </header>
      <main>
        <Outlet />
      </main>
      <div id="toast" className={message ? "show" : undefined} role="status" aria-live="polite">
        {message}
      </div>
      <footer className="footer">
        <span>Spectrum · UKMA SSDM 2026</span>
      </footer>
    </>
  );
}

export function Pager({ page, totalPages, onPage }: { page: number; totalPages: number; onPage: (page: number) => void }) {
  if (!totalPages || totalPages <= 1) return null;
  return (
    <div className="pager">
      <button className="secondary" type="button" disabled={page <= 0} onClick={() => onPage(page - 1)}>
        ← Назад
      </button>
      <span className="muted">
        Сторінка {page + 1} з {totalPages}
      </span>
      <button className="secondary" type="button" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>
        Далі →
      </button>
    </div>
  );
}

export function Chips({ items }: { items: string[] }) {
  return (
    <div className="chips">
      {items.map((item) => (
        <span className="chip" key={item}>
          {item}
        </span>
      ))}
    </div>
  );
}
