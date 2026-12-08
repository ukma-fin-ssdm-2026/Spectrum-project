import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from "react";
import { api, type Session } from "./api";
import { isCurrency, type Currency } from "./rates";

/** Booking endpoints found in the OpenAPI spec; bookings are being added to the API in parallel. */
export type BookingApi = { collection: string; item: string | null };

type SessionState = {
  user: Session | null;
  bookingApi: BookingApi | null;
  /** Currency of hotel prices and price filters in the API, read from its OpenAPI spec. */
  catalogCurrency: Currency;
  loading: boolean;
  /** Asks the API who is logged in (the auth cookie is HttpOnly, so the client cannot read it). */
  refresh: () => Promise<void>;
  logout: () => Promise<void>;
  toast: (message: string) => void;
  message: string | null;
};

const SessionContext = createContext<SessionState | null>(null);

export function findBookingApi(paths: string[], hasPost: (path: string) => boolean): BookingApi | null {
  const collection = paths.find((p) => /\/bookings$/.test(p) && hasPost(p));
  if (!collection) return null;
  return { collection, item: paths.find((p) => p.startsWith(collection + "/{")) ?? null };
}

type Spec = {
  paths?: Record<string, Record<string, unknown>>;
  components?: { schemas?: Record<string, { properties?: Record<string, { enum?: unknown[] }> }> };
};

/** The single value of Hotel.priceCurrency in the spec, or UAH for APIs without it. */
export function findCatalogCurrency(spec: Spec): Currency {
  const value = spec.components?.schemas?.Hotel?.properties?.priceCurrency?.enum?.[0];
  return typeof value === "string" && isCurrency(value) ? value : "UAH";
}

export function SessionProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Session | null>(null);
  const [bookingApi, setBookingApi] = useState<BookingApi | null>(null);
  const [catalogCurrency, setCatalogCurrency] = useState<Currency>("UAH");
  const [loading, setLoading] = useState(true);
  const [message, setMessage] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    try {
      setUser(await api<Session>("GET", "/v1/api/session"));
    } catch {
      setUser(null);
    }
  }, []);

  const toast = useCallback((text: string) => {
    setMessage(text);
    window.setTimeout(() => setMessage((current) => (current === text ? null : current)), 3500);
  }, []);

  const logout = useCallback(async () => {
    await api("DELETE", "/v1/api/session").catch(() => null);
    setUser(null);
    toast("Ви вийшли з системи.");
  }, [toast]);

  useEffect(() => {
    const loadSpec = api<Spec>("GET", "/api-docs/openapi?format=json")
      .then((spec) => {
        const paths = spec.paths ?? {};
        setBookingApi(findBookingApi(Object.keys(paths), (p) => Boolean(paths[p].post)));
        setCatalogCurrency(findCatalogCurrency(spec));
      })
      .catch(() => setBookingApi(null));
    Promise.all([refresh(), loadSpec]).finally(() => setLoading(false));
  }, [refresh]);

  const value = useMemo(
    () => ({ user, bookingApi, catalogCurrency, loading, refresh, logout, toast, message }),
    [user, bookingApi, catalogCurrency, loading, refresh, logout, toast, message],
  );
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}

export function useSession(): SessionState {
  const value = useContext(SessionContext);
  if (!value) throw new Error("useSession must be used inside SessionProvider");
  return value;
}

export const isStaff = (user: Session | null) => user?.role === "WORKER" || user?.role === "ADMIN";
export const isWorker = (user: Session | null) => user?.role === "WORKER";
export const isAdmin = (user: Session | null) => user?.role === "ADMIN";
