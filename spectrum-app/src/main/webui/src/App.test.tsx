import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AppRoutes } from "./App";
import { resetRates } from "./rates";
import { SessionProvider } from "./session";

type Routes = Record<string, { status: number; body?: unknown }>;

/** Fake API: answers by "METHOD path" (path without the query string) and records the calls. */
function mockApi(routes: Routes) {
  const calls: { method: string; url: string; body?: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      calls.push({ method, url, body: init?.body ? JSON.parse(String(init.body)) : undefined });
      const route = routes[`${method} ${url.split("?")[0]}`] ?? { status: 404 };
      return new Response(route.body === undefined ? "" : JSON.stringify(route.body), { status: route.status });
    }),
  );
  return calls;
}

const hotel = {
  hotelId: "h1", name: "Grand Budapest", address: { city: "Kyiv", district: "Podil", street: "Skovorody", buildingNumber: 34 },
  pictureUrl: null, pricePerNight: 145, rating: 4.8, amenities: ["Wi-Fi"],
};
const spec = { status: 200, body: { paths: { "/v1/api/hotels": { get: {} } } } };

function renderAt(path: string) {
  return render(
    <SessionProvider>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
      </MemoryRouter>
    </SessionProvider>,
  );
}

beforeEach(() => {
  vi.unstubAllGlobals();
  resetRates();
});
afterEach(() => vi.unstubAllGlobals());

describe("hotel search", () => {
  it("shows the hotels from the API with a button to their rooms", async () => {
    const calls = mockApi({
      "GET /v1/api/session": { status: 401 },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": { status: 200, body: { items: [hotel], totalItems: 1, totalPages: 1, currentPage: 0, limit: 12 } },
    });
    renderAt("/?location=Kyiv&sortBy=PRICE_PER_NIGHT");

    const card = (await screen.findByText("Grand Budapest")).closest("article")!;
    expect(within(card).getByText("від 145.00 UAH / ніч")).toBeInTheDocument();
    expect(within(card).getByRole("link", { name: "Переглянути кімнати" })).toHaveAttribute("href", "/hotels/h1");
    const search = calls.find((c) => c.url.startsWith("/v1/api/hotels"))!;
    expect(search.url).toContain("location=Kyiv");
    expect(search.url).toContain("sortBy=PRICE_PER_NIGHT");
  });

  it("sends dates typed as дд.мм.рррр to the URL in ISO format", async () => {
    mockApi({
      "GET /v1/api/session": { status: 401 },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": { status: 200, body: { items: [], totalItems: 0, totalPages: 0, currentPage: 0, limit: 12 } },
    });
    renderAt("/");
    const user = userEvent.setup();

    await user.type(screen.getByLabelText("Заїзд"), "15.06.2027");
    await user.click(screen.getByRole("button", { name: "Шукати" }));

    expect(await screen.findByLabelText("Заїзд")).toHaveValue("15.06.2027");
    expect(screen.queryByText("Дата у форматі дд.мм.рррр.")).not.toBeInTheDocument();
  });

  it("shows a Ukrainian message for a date in the wrong format and does not search", async () => {
    const calls = mockApi({
      "GET /v1/api/session": { status: 401 },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": { status: 200, body: { items: [], totalItems: 0, totalPages: 0, currentPage: 0, limit: 12 } },
    });
    renderAt("/");
    const user = userEvent.setup();
    await screen.findByText("Знайдено готелів: 0");
    const searchesBefore = calls.filter((c) => c.url.startsWith("/v1/api/hotels")).length;

    await user.type(screen.getByLabelText("Заїзд"), "15.6.2027");
    await user.click(screen.getByRole("button", { name: "Шукати" }));

    expect(await screen.findByText("Дата у форматі дд.мм.рррр.")).toBeInTheDocument();
    expect(calls.filter((c) => c.url.startsWith("/v1/api/hotels")).length).toBe(searchesBefore);
  });
});

describe("filter groups", () => {
  const emptyPage = { status: 200, body: { items: [], totalItems: 0, totalPages: 0, currentPage: 0, limit: 12 } };
  const nbu = {
    status: 200,
    body: [
      { cc: "USD", rate: 40, exchangedate: "07.12.2026" },
      { cc: "EUR", rate: 50, exchangedate: "07.12.2026" },
    ],
  };

  it("keeps the price, rating and amenity groups collapsed until a filter in them is set", async () => {
    mockApi({ "GET /v1/api/session": { status: 401 }, "GET /api-docs/openapi": spec, "GET /v1/api/hotels": emptyPage });
    renderAt("/?minRating=4");
    await screen.findByText("Знайдено готелів: 0");

    const group = (title: string) => screen.getByText(title).closest("details")!;
    expect(group("Ціна за ніч")).not.toHaveAttribute("open");
    expect(group("Рейтинг")).toHaveAttribute("open");
    expect(group("Зручності")).not.toHaveAttribute("open");

    await userEvent.setup().click(screen.getByText("Ціна за ніч"));
    expect(group("Ціна за ніч")).toHaveAttribute("open");
  });

  it("converts a price typed in USD to UAH with the NBU rate before searching", async () => {
    const calls = mockApi({
      "GET /v1/api/session": { status: 401 },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": { status: 200, body: { items: [hotel], totalItems: 1, totalPages: 1, currentPage: 0, limit: 12 } },
      "GET https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange": nbu,
    });
    renderAt("/?minPrice=10&maxPrice=20&currency=USD");

    expect(await screen.findByText("від 145.00 UAH / ніч (≈ 3.63 USD)")).toBeInTheDocument();
    const search = calls.find((c) => c.url.startsWith("/v1/api/hotels"))!;
    expect(search.url).toContain("minPrice=400");
    expect(search.url).toContain("maxPrice=800");
    expect(search.url).not.toContain("currency");
    expect(screen.getByText(/курс НБУ на 07\.12\.2026: 1 USD = 40 UAH/)).toBeInTheDocument();
  });

  it("explains when the NBU rate cannot be loaded", async () => {
    mockApi({
      "GET /v1/api/session": { status: 401 },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": emptyPage,
      "GET https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange": { status: 503 },
    });
    renderAt("/?minPrice=10&currency=EUR");

    expect(await screen.findByRole("alert")).toHaveTextContent("Не вдалося отримати курс НБУ");
  });

  it("searches in UAH without asking the NBU", async () => {
    const calls = mockApi({ "GET /v1/api/session": { status: 401 }, "GET /api-docs/openapi": spec, "GET /v1/api/hotels": emptyPage });
    renderAt("/?minPrice=100");
    await screen.findByText("Знайдено готелів: 0");

    expect(calls.find((c) => c.url.startsWith("/v1/api/hotels"))!.url).toContain("minPrice=100");
    expect(calls.some((c) => c.url.includes("bank.gov.ua"))).toBe(false);
  });
});

describe("accounts and roles", () => {
  it("checks the login form in Ukrainian before sending it", async () => {
    const calls = mockApi({ "GET /v1/api/session": { status: 401 }, "GET /api-docs/openapi": spec });
    renderAt("/login");
    const user = userEvent.setup();

    await user.click(await screen.findByRole("button", { name: "Вхід" }));

    expect(screen.getAllByText("Заповніть це поле.")).toHaveLength(2);
    expect(calls.some((c) => c.url === "/v1/auth/login")).toBe(false);
  });

  it("shows the API error when the login is rejected", async () => {
    mockApi({ "GET /v1/api/session": { status: 401 }, "GET /api-docs/openapi": spec, "POST /v1/auth/login": { status: 401 } });
    renderAt("/login");
    const user = userEvent.setup();

    await user.type(await screen.findByLabelText("Email"), "client@example.com");
    await user.type(screen.getByLabelText("Пароль"), "wrongPassword1");
    await user.click(screen.getByRole("button", { name: "Вхід" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Потрібно увійти в систему.");
  });

  it("shows staff and admin links only for those roles", async () => {
    mockApi({
      "GET /v1/api/session": { status: 200, body: { email: "admin@example.com", role: "ADMIN" } },
      "GET /api-docs/openapi": spec,
      "GET /v1/api/hotels": { status: 200, body: { items: [], totalItems: 0, totalPages: 0, currentPage: 0, limit: 12 } },
    });
    renderAt("/");

    expect(await screen.findByRole("link", { name: "Новий готель" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Запросити працівника" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Увійти" })).not.toBeInTheDocument();
  });

  it("does not let a client open the new hotel page", async () => {
    mockApi({ "GET /v1/api/session": { status: 200, body: { email: "c@example.com", role: "CLIENT" } }, "GET /api-docs/openapi": spec });
    renderAt("/hotels/new");

    expect(await screen.findByText("Створювати готелі можуть лише працівники та адміністратори.")).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Новий готель" })).not.toBeInTheDocument();
  });
});
