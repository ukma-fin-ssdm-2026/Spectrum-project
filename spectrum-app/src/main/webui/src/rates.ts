// Exchange rates for the price filter. The API keeps hotel prices in one catalog currency (USD
// since bookings, UAH before) and has no currency parameter, so an amount typed in another
// currency is converted to the catalog currency with the official National Bank of Ukraine rate.

export const currencies = ["UAH", "USD", "EUR"] as const;
export type Currency = (typeof currencies)[number];

export type Rates = { date: string; perUnit: Record<Currency, number> };

export const nbuRatesUrl = "https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?json";

let cached: Promise<Rates> | null = null;

/** Today's NBU rates (UAH per unit), loaded once per page view. */
export function loadRates(): Promise<Rates> {
  if (!cached) {
    cached = fetch(nbuRatesUrl)
      .then((response) => {
        if (!response.ok) throw new Error(`NBU ${response.status}`);
        return response.json() as Promise<{ cc: string; rate: number; exchangedate: string }[]>;
      })
      .then((rows) => {
        const usd = rows.find((r) => r.cc === "USD");
        const eur = rows.find((r) => r.cc === "EUR");
        if (!usd || !eur) throw new Error("NBU rates without USD or EUR");
        return { date: usd.exchangedate, perUnit: { UAH: 1, USD: usd.rate, EUR: eur.rate } };
      })
      .catch((error) => {
        cached = null; // try again next time
        throw error;
      });
  }
  return cached;
}

/** Amount in the given currency → UAH, rounded to kopiyky. */
export function toUah(amount: number, currency: Currency, rates: Rates): number {
  return Math.round(amount * rates.perUnit[currency] * 100) / 100;
}

/** Amount in UAH → the given currency, rounded to cents. */
export function fromUah(amount: number, currency: Currency, rates: Rates): number {
  return Math.round((amount / rates.perUnit[currency]) * 100) / 100;
}

/** Amount in one currency → another, through the NBU rates in UAH, rounded to cents. */
export function convert(amount: number, from: Currency, to: Currency, rates: Rates): number {
  return from === to ? amount : Math.round(((amount * rates.perUnit[from]) / rates.perUnit[to]) * 100) / 100;
}

export const isCurrency = (value: string | null): value is Currency =>
  value !== null && (currencies as readonly string[]).includes(value);

/** For tests: forget the loaded rates. */
export function resetRates() {
  cached = null;
}
