import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AppRoutes } from "./App";
import { resetRates } from "./rates";
import { SessionProvider } from "./session";

type Routes = Record<string, { status: number; body?: unknown }>;
function mockApi(routes: Routes) {
  const calls: { method: string; url: string; body?: unknown }[] = [];
  vi.stubGlobal("fetch", vi.fn(async (url: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    calls.push({ method, url, body: init?.body ? JSON.parse(String(init.body)) : undefined });
    const route = routes[`${method} ${url.split("?")[0]}`] ?? { status: 404 };
    return new Response(route.body === undefined ? "" : JSON.stringify(route.body), { status: route.status });
  }));
  return calls;
}
const hotel = { hotelId: "h1", name: "Grand Budapest", address: { city: "Kyiv", district: "Podil", street: "Skovorody", buildingNumber: 34 }, pictureUrl: null, pricePerNight: 145, rating: 4.8, amenities: ["Wi-Fi"] };
const spec = { status: 200, body: { paths: { "/v1/api/hotels": { get: {} } } } };
function renderAt(path: string) {
  return render(<SessionProvider><MemoryRouter initialEntries={[path]}><AppRoutes /></MemoryRouter></SessionProvider>);
}
beforeEach(() => { vi.unstubAllGlobals(); resetRates(); });
afterEach(() => vi.unstubAllGlobals());

const baseRoutes = { "GET /v1/api/session": { status: 401 }, "GET /api-docs/openapi": spec };
const emptyPage = { status: 200, body: { items: [], totalItems: 0, totalPages: 0, currentPage: 0, limit: 12 } };

describe("hotel search", () => {
  it("shows hotel data and its rooms link", async () => {
    const calls = mockApi({ ...baseRoutes, "GET /v1/api/hotels": { status: 200, body: { items: [hotel], totalItems: 1, totalPages: 1, currentPage: 0, limit: 12 } } });
    renderAt("/?location=Kyiv&sortBy=PRICE_PER_NIGHT");
    const card = (await screen.findByText("Grand Budapest")).closest("article")!;
    expect(within(card).getByText(/145\.00 UAH/)).toBeInTheDocument();
    expect(within(card).getByRole("link")).toHaveAttribute("href", "/hotels/h1");
    const search = calls.find((call) => call.url.startsWith("/v1/api/hotels"))!;
    expect(search.url).toContain("location=Kyiv");
    expect(search.url).toContain("sortBy=PRICE_PER_NIGHT");
  });

  it("submits dates selected from the calendar in ISO format", async () => {
    const calls = mockApi({ ...baseRoutes, "GET /v1/api/hotels": emptyPage });
    vi.setSystemTime(new Date(2026, 0, 1));
    renderAt("/");
    const user = userEvent.setup();
    const dateInputs = screen.getAllByRole("textbox");
    await user.click(dateInputs[1]);
    for (let month = 0; month < 17; month += 1) await user.click(screen.getByRole("button", { name: "Next Month" }));
    const checkInDay = document.querySelector<HTMLElement>('.react-datepicker__day[aria-label*="June 15th, 2027"]');
    expect(checkInDay).not.toBeNull();
    await user.click(checkInDay!);
    await user.click(dateInputs[2]);
    const checkOutDay = document.querySelector<HTMLElement>('.react-datepicker__day[aria-label*="June 17th, 2027"]');
    expect(checkOutDay).not.toBeNull();
    await user.click(checkOutDay!);
    const form = dateInputs[1].closest("form")!;
    await user.click(within(form).getAllByRole("button").find((button) => button.getAttribute("type") === "submit")!);
    const search = calls.filter((call) => call.url.startsWith("/v1/api/hotels")).at(-1);
    expect(search?.url).toContain("checkIn=2027-06-15");
    expect(search?.url).toContain("checkOut=2027-06-17");
  });
});

describe("filter groups", () => {
  const nbu = { status: 200, body: [{ cc: "USD", rate: 40, exchangedate: "07.12.2026" }, { cc: "EUR", rate: 50, exchangedate: "07.12.2026" }] };

  it("keeps filter groups collapsed unless a filter is active", async () => {
    mockApi({ ...baseRoutes, "GET /v1/api/hotels": emptyPage });
    const { container } = renderAt("/?minRating=4");
    await screen.findByText(/0/);
    const groups = container.querySelectorAll("details");
    expect(groups).toHaveLength(3);
    expect(groups[0]).not.toHaveAttribute("open");
    expect(groups[1]).toHaveAttribute("open");
    expect(groups[2]).not.toHaveAttribute("open");
    await userEvent.setup().click(groups[0].querySelector("summary")!);
    expect(groups[0]).toHaveAttribute("open");
  });

  it("converts USD prices to UAH using the NBU rate", async () => {
    const calls = mockApi({ ...baseRoutes, "GET /v1/api/hotels": { status: 200, body: { items: [hotel], totalItems: 1, totalPages: 1, currentPage: 0, limit: 12 } }, "GET https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange": nbu });
    renderAt("/?minPrice=10&maxPrice=20&currency=USD");
    expect(await screen.findByText(/145\.00 UAH.*3\.63 USD/)).toBeInTheDocument();
    const search = calls.find((call) => call.url.startsWith("/v1/api/hotels"))!;
    expect(search.url).toContain("minPrice=400");
    expect(search.url).toContain("maxPrice=800");
    expect(search.url).not.toContain("currency");
    expect(screen.getByText(/1 USD = 40 UAH/)).toBeInTheDocument();
  });

  it("shows USD hotel prices and converts a UAH filter to USD when the API catalog is in USD", async () => {
    const usdSpec = { status: 200, body: { paths: { "/v1/api/hotels": { get: {} } }, components: { schemas: { Hotel: { properties: { priceCurrency: { enum: ["USD"] } } } } } } };
    const usdHotel = { ...hotel, pricePerNight: 12.3, priceCurrency: "USD" };
    const calls = mockApi({ ...baseRoutes, "GET /api-docs/openapi": usdSpec, "GET /v1/api/hotels": { status: 200, body: { items: [usdHotel], totalItems: 1, totalPages: 1, currentPage: 0, limit: 12 } }, "GET https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange": nbu });
    renderAt("/?minPrice=400&maxPrice=800");
    expect(await screen.findByText(/12\.30 USD.*492\.00 UAH/)).toBeInTheDocument();
    const search = calls.find((call) => call.url.startsWith("/v1/api/hotels"))!;
    expect(search.url).toContain("minPrice=10");
    expect(search.url).toContain("maxPrice=20");
    expect(screen.getByText(/1 USD = 40 UAH/)).toBeInTheDocument();
  });

  it("explains when the NBU rate cannot be loaded", async () => {
    mockApi({ ...baseRoutes, "GET /v1/api/hotels": emptyPage, "GET https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange": { status: 503 } });
    renderAt("/?minPrice=10&currency=EUR");
    expect(await screen.findByRole("alert")).toHaveTextContent(/НБУ/);
  });

  it("searches in UAH without requesting the NBU rate", async () => {
    const calls = mockApi({ ...baseRoutes, "GET /v1/api/hotels": emptyPage });
    renderAt("/?minPrice=100");
    await screen.findByText("Знайдено готелів: 0");
    expect(calls.find((call) => call.url.startsWith("/v1/api/hotels"))!.url).toContain("minPrice=100");
    expect(calls.some((call) => call.url.includes("bank.gov.ua"))).toBe(false);
  });
});

describe("accounts and roles", () => {
  it("validates the login form before sending it", async () => {
    const calls = mockApi(baseRoutes);
    renderAt("/login");
    const form = document.querySelector("form")!;
    await userEvent.setup().click(within(form).getAllByRole("button").find((button) => button.getAttribute("type") === "submit")!);
    expect(within(form).getAllByText(/Заповніть це поле/)).toHaveLength(2);
    expect(calls.some((call) => call.url === "/v1/auth/login")).toBe(false);
  });

  it("shows the API error when login is rejected", async () => {
    mockApi({ ...baseRoutes, "POST /v1/auth/login": { status: 401 } });
    renderAt("/login");
    const form = document.querySelector("form")!;
    await userEvent.setup().type(within(form).getByLabelText("Email"), "client@example.com");
    await userEvent.setup().type(form.querySelector('input[type="password"]')!, "wrongPassword1");
    await userEvent.setup().click(within(form).getAllByRole("button").find((button) => button.getAttribute("type") === "submit")!);
    expect(await screen.findByRole("alert")).toBeInTheDocument();
  });

  it("shows staff and admin links only for those roles", async () => {
    mockApi({ "GET /v1/api/session": { status: 200, body: { email: "admin@example.com", role: "ADMIN" } }, "GET /api-docs/openapi": spec, "GET /v1/api/hotels": emptyPage });
    renderAt("/");
    expect(await screen.findByRole("link", { name: /Новий готель/ })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Запросити працівника/ })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Увійти/ })).not.toBeInTheDocument();
  });

  it("does not let a client open the new hotel page", async () => {
    mockApi({ "GET /v1/api/session": { status: 200, body: { email: "c@example.com", role: "CLIENT" } }, "GET /api-docs/openapi": spec });
    renderAt("/hotels/new");
    expect(await screen.findByText(/Створювати готелі/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Новий готель/ })).not.toBeInTheDocument();
  });
});

describe("bookings", () => {
  const bookingSpec = { status: 200, body: { paths: { "/v1/api/hotels": { get: {} }, "/v1/api/bookings": { get: {}, post: {} }, "/v1/api/bookings/{bookingId}": { get: {}, put: {}, delete: {} } } } };
  const pending = { bookingId: "b1", hotelId: "h1", roomId: "r1", checkIn: "2027-06-15", checkOut: "2027-06-17", status: "PENDING", totalPrice: 290, currency: "UAH" };
  const page = { status: 200, body: { items: [pending], totalItems: 1, totalPages: 1, currentPage: 0, limit: 20 } };
  const lookups = { "GET /v1/api/hotels/h1": { status: 200, body: hotel }, "GET /v1/api/hotels/h1/rooms/r1": { status: 200, body: { roomId: "r1", roomNumber: "101" } } };

  it("lets a worker approve a pending booking and sends a JSON body", async () => {
    const calls = mockApi({ "GET /v1/api/session": { status: 200, body: { email: "w@example.com", role: "WORKER" } }, "GET /api-docs/openapi": bookingSpec, "GET /v1/api/bookings": page, "PUT /v1/api/bookings/b1": { status: 200, body: { ...pending, status: "APPROVED" } }, ...lookups });
    renderAt("/bookings");
    expect(await screen.findByText("Grand Budapest")).toBeInTheDocument();
    expect(screen.getByText("101")).toBeInTheDocument();
    expect(screen.getByText("Очікує підтвердження")).toBeInTheDocument();
    await userEvent.setup().click(screen.getByRole("button", { name: "Підтвердити" }));
    expect(await screen.findByText("Бронювання підтверджено.")).toBeInTheDocument();
    expect(calls.find((c) => c.method === "PUT")).toMatchObject({ url: "/v1/api/bookings/b1", body: {} });
  });

  it("lets a client cancel without an approve button", async () => {
    const calls = mockApi({ "GET /v1/api/session": { status: 200, body: { email: "c@example.com", role: "CLIENT" } }, "GET /api-docs/openapi": bookingSpec, "GET /v1/api/bookings": page, "DELETE /v1/api/bookings/b1": { status: 200, body: { ...pending, status: "CANCELLED" } }, ...lookups });
    renderAt("/bookings");
    expect(await screen.findByRole("heading", { name: "Мої бронювання" })).toBeInTheDocument();
    expect(await screen.findByText("Grand Budapest")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Підтвердити" })).not.toBeInTheDocument();
    await userEvent.setup().click(screen.getByRole("button", { name: "Скасувати" }));
    expect(await screen.findByText("Бронювання скасовано.")).toBeInTheDocument();
    expect(calls.find((c) => c.method === "DELETE")).toMatchObject({ url: "/v1/api/bookings/b1", body: { reason: null } });
  });
});
