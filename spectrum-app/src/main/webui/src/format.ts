// Formatting shared by the pages. Dates are typed as дд.мм.рррр, because the native date field
// shows the browser's own language; the API uses ISO dates (рррр-мм-дд).

export const datePattern = "\\d{2}\\.\\d{2}\\.\\d{4}";

/** "2027-06-15" → "15.06.2027"; other values are returned as they are. */
export function isoToUa(iso: string | null | undefined): string {
  return iso && /^\d{4}-\d{2}-\d{2}$/.test(iso) ? iso.split("-").reverse().join(".") : (iso ?? "");
}

/** "15.06.2027" → "2027-06-15"; other values are sent as typed, so the server reports them. */
export function uaToIso(ua: string): string {
  return /^\d{2}\.\d{2}\.\d{4}$/.test(ua) ? ua.split(".").reverse().join("-") : ua;
}

export function money(amount: number | null | undefined, currency = "UAH"): string {
  return amount === null || amount === undefined ? "—" : `${Number(amount).toFixed(2)} ${currency}`;
}

export function addressLine(a: { city?: string; district?: string; street?: string; buildingNumber?: number } | null): string {
  if (!a) return "";
  return [a.city, a.district, a.street, a.buildingNumber].filter(Boolean).join(", ");
}

export const roomTypeNames: Record<string, string> = { SINGLE: "Одномісна", DOUBLE: "Двомісна", SUITE: "Люкс" };

export const listFromText = (text: string): string[] =>
  text.split(",").map((s) => s.trim()).filter(Boolean);

/** Hotel "price from" (lowest active room price in UAH); 0 means the hotel has no active room yet. */
export function hotelPrice(amount: number | null | undefined, currency = "UAH"): string {
  return amount ? `від ${money(amount, currency)} / ніч` : "ще немає кімнат";
}
