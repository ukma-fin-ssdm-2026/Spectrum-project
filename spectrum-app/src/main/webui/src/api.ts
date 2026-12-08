// Thin client for the Spectrum REST API. The auth token is an HttpOnly cookie set by the API,
// so requests only need the same origin; the client never sees the token.

export type FieldError = { path: string; message: string };

export class ApiError extends Error {
  readonly status: number;
  readonly body: unknown;

  constructor(status: number, body: unknown) {
    super(`HTTP ${status}`);
    this.status = status;
    this.body = body;
  }

  /** Validation errors of a 400 response ({"fields": [...]}), or an empty list. */
  get fields(): FieldError[] {
    const body = this.body as { fields?: unknown } | null;
    return body && Array.isArray(body.fields) ? (body.fields as FieldError[]) : [];
  }
}

export async function api<T>(method: string, path: string, body?: unknown): Promise<T> {
  // The server answers validation errors in Ukrainian whatever the browser language is.
  const headers: Record<string, string> = { "Accept-Language": "uk" };
  const init: RequestInit = { method, headers };
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    init.body = JSON.stringify(body);
  }
  const response = await fetch(path, init);
  const text = await response.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
  }
  if (!response.ok) throw new ApiError(response.status, data);
  return data as T;
}

const statusMessages: Record<number, string> = {
  400: "Перевірте дані у формі.",
  401: "Потрібно увійти в систему.",
  403: "Недостатньо прав для цієї дії.",
  404: "Не знайдено.",
  409: "Такий запис уже існує.",
  410: "Посилання-запрошення вже недійсне.",
  503: "Сервіс тимчасово недоступний. Спробуйте ще раз за кілька секунд.",
};

export function errorText(error: unknown): string {
  if (!(error instanceof ApiError)) return "Сервер недоступний. Спробуйте пізніше.";
  if (error.status === 400 && typeof error.body === "string" && error.body) return error.body;
  return statusMessages[error.status] ?? `Помилка сервера (${error.status}).`;
}

/** Builds a query string, skipping empty values and repeating keys for arrays. */
export function queryString(values: Record<string, string | number | string[] | null | undefined>): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) {
    if (value === "" || value === null || value === undefined) continue;
    if (Array.isArray(value)) value.forEach((v) => params.append(key, v));
    else params.append(key, String(value));
  }
  return params.toString();
}

// ----- API types (see docs/api/openapi.yaml) -----

export type Role = "CLIENT" | "WORKER" | "ADMIN";
export type Session = { email: string; role: Role };
export type Address = { city: string; district: string; street: string; buildingNumber: number };
export type Hotel = {
  hotelId: string;
  name: string;
  address: Address;
  pictureUrl: string | null;
  pricePerNight: number | null;
  /** Currency of pricePerNight; absent in APIs before bookings, where it was UAH. */
  priceCurrency?: string;
  rating: number;
  amenities: string[];
};
export type Money = { amount: number; currency: string };
export type RoomType = "SINGLE" | "DOUBLE" | "SUITE";
export type RoomStatus = "ACTIVE" | "INACTIVE";
export type Room = {
  roomId: string;
  hotelId: string;
  roomNumber: string;
  roomType: RoomType;
  pricePerNight: Money | null;
  roomStatus: RoomStatus;
  amenities: string[];
};
export type Page<T> = { items: T[]; totalItems: number; totalPages: number; currentPage: number; limit: number };
export type WorkerInvitation = { registrationUrl: string; expiresAt: string };
export type Booking = {
  bookingId?: string;
  id?: string;
  hotelId?: string;
  hotelName?: string;
  roomId?: string;
  roomNumber?: string;
  checkIn: string;
  checkOut: string;
  status?: string;
  totalPrice?: number;
  currency?: string;
};
