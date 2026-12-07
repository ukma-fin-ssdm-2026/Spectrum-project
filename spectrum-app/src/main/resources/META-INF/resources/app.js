// Spectrum web client: a small single-page app on top of the REST API.
// The auth token is an HttpOnly cookie, so the client asks GET /v1/api/session who is logged in.

const app = document.getElementById("app");
const nav = document.getElementById("nav");

const state = {
  user: null, // {email, role} or null
  bookingApi: null, // set when the API exposes bookings (see detectBookingApi)
};

// ---------- helpers ----------

/** Builds a DOM element; strings become text nodes, so API data is never parsed as HTML. */
function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value === undefined || value === null || value === false) continue;
    if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else if (key === "class") node.className = value;
    else if (key === "value" && tag === "input") node.value = value;
    else node.setAttribute(key, value === true ? "" : value);
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  if (tag === "form") node.noValidate = true;
  return node;
}

/** Replaces the children of a node, skipping empty parts (null, false, undefined). */
function fill(node, ...children) {
  node.replaceChildren(...children.flat().filter((c) => c !== null && c !== undefined && c !== false));
}

function render(...nodes) {
  fill(app, ...nodes);
  app.focus();
}

function toast(message) {
  const box = document.getElementById("toast");
  box.textContent = message;
  box.classList.add("show");
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => box.classList.remove("show"), 3500);
}

class ApiError extends Error {
  constructor(status, body) {
    super(`HTTP ${status}`);
    this.status = status;
    this.body = body;
  }
}

async function api(method, path, body) {
  const options = { method, headers: { "Accept-Language": "uk" } };
  if (body !== undefined) {
    options.headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(body);
  }
  const response = await fetch(path, options);
  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
  }
  if (!response.ok) throw new ApiError(response.status, data);
  return data;
}

const statusMessages = {
  400: "Перевірте дані у формі.",
  401: "Потрібно увійти в систему.",
  403: "Недостатньо прав для цієї дії.",
  404: "Не знайдено.",
  409: "Такий запис уже існує.",
  410: "Посилання-запрошення вже недійсне.",
};

function errorText(error) {
  if (!(error instanceof ApiError)) return "Сервер недоступний. Спробуйте пізніше.";
  if (typeof error.body === "string" && error.body && error.status === 400) return error.body;
  return statusMessages[error.status] || `Помилка сервера (${error.status}).`;
}

/** Shows an API error in the form: field errors next to inputs, the rest in an alert. */
function showFormError(form, error) {
  form.querySelectorAll(".field-error").forEach((n) => n.remove());
  form.querySelectorAll(".invalid").forEach((n) => n.classList.remove("invalid"));
  let alert = form.querySelector(".alert");
  if (!alert) {
    alert = el("div", { class: "alert error", role: "alert" });
    form.prepend(alert);
  }
  const fields = error instanceof ApiError && error.body && Array.isArray(error.body.fields)
    ? error.body.fields : [];
  let unmatched = [];
  for (const field of fields) {
    const name = field.path.split(".").pop();
    const input = form.querySelector(`[name="${CSS.escape(field.path)}"]`)
      || form.querySelector(`[name="${CSS.escape(name)}"]`);
    if (input) {
      input.classList.add("invalid");
      input.closest("label").append(el("span", { class: "field-error" }, field.message));
    } else {
      unmatched.push(`${field.path}: ${field.message}`);
    }
  }
  alert.textContent = [errorText(error), ...unmatched].join(" ");
}

const datePattern = "\\d{2}\\.\\d{2}\\.\\d{4}";

/** "2027-06-15" -> "15.06.2027" */
const isoToUa = (iso) => (/^\d{4}-\d{2}-\d{2}$/.test(iso || "") ? iso.split("-").reverse().join(".") : iso || "");
/** "15.06.2027" -> "2027-06-15"; anything else is sent as typed, so the server reports it */
const uaToIso = (ua) => (/^\d{2}\.\d{2}\.\d{4}$/.test(ua) ? ua.split(".").reverse().join("-") : ua);

function dateInput(name, isoValue, attrs = {}) {
  return el("input", {
    name, value: isoToUa(isoValue), placeholder: "дд.мм.рррр", inputmode: "numeric",
    pattern: datePattern, maxlength: 10, autocomplete: "off", "data-date": true, ...attrs,
  });
}

function formValues(form) {
  const values = {};
  for (const [key, value] of new FormData(form).entries()) {
    const input = form.elements[key];
    values[key] = input && input.dataset && "date" in input.dataset ? uaToIso(value.trim()) : value.trim();
  }
  return values;
}

/** Ukrainian messages for the HTML constraints of an input (ValidityState). */
function validityMessage(input) {
  const v = input.validity;
  if (v.valueMissing) return "Заповніть це поле.";
  if (v.typeMismatch && input.type === "email") return "Введіть коректну адресу електронної пошти.";
  if (v.patternMismatch && "date" in input.dataset) return "Дата у форматі дд.мм.рррр.";
  if (v.patternMismatch) return "Невірний формат.";
  if (v.tooShort) return `Щонайменше ${input.minLength} символів.`;
  if (v.tooLong) return `Не більше ${input.maxLength} символів.`;
  if (v.rangeUnderflow) return `Значення не менше ${input.min}.`;
  if (v.rangeOverflow) return `Значення не більше ${input.max}.`;
  if (v.stepMismatch || v.badInput) return "Введіть коректне число.";
  return "Перевірте значення.";
}

/** Checks a form before it is sent; shows messages next to fields. Returns true if valid. */
function validateForm(form) {
  form.querySelectorAll(".field-error").forEach((n) => n.remove());
  form.querySelectorAll(".invalid").forEach((n) => n.classList.remove("invalid"));
  let first = null;
  for (const input of form.querySelectorAll("input, select")) {
    if (input.checkValidity()) continue;
    input.classList.add("invalid");
    input.closest("label").append(el("span", { class: "field-error" }, validityMessage(input)));
    first = first || input;
  }
  if (first) first.focus();
  return !first;
}

// runs before every form's own submit handler
document.addEventListener("submit", (event) => {
  if (!validateForm(event.target)) {
    event.preventDefault();
    event.stopImmediatePropagation();
  }
}, true);

const numberOrNull = (value) => (value === "" || value === undefined ? null : Number(value));
const listOrEmpty = (value) => value.split(",").map((s) => s.trim()).filter(Boolean);
const money = (amount, currency) =>
  amount === null || amount === undefined ? "—" : `${Number(amount).toFixed(2)} ${currency || "UAH"}`;
const isStaff = () => state.user && (state.user.role === "WORKER" || state.user.role === "ADMIN");
const isAdmin = () => state.user && state.user.role === "ADMIN";

function field(label, input) {
  return el("label", {}, label, input);
}

function input(name, attrs = {}) {
  return el("input", { name, ...attrs });
}

function select(name, options, value) {
  return el("select", { name },
    options.map(([v, text]) => el("option", { value: v, selected: v === value }, text)));
}

function submitButton(text) {
  return el("button", { type: "submit" }, text);
}

async function withBusy(form, action) {
  const button = form.querySelector('button[type="submit"]');
  if (button) button.disabled = true;
  try {
    await action();
  } catch (error) {
    showFormError(form, error);
  } finally {
    if (button) button.disabled = false;
  }
}

// ---------- session and navigation ----------

async function loadSession() {
  try {
    state.user = await api("GET", "/v1/api/session");
  } catch {
    state.user = null;
  }
}

async function detectBookingApi() {
  // Bookings are being built in parallel; the client turns the feature on when the API has it.
  try {
    const spec = await api("GET", "/api-docs/openapi?format=json");
    const paths = Object.keys(spec.paths || {});
    const collection = paths.find((p) => /\/bookings$/.test(p) && spec.paths[p].post);
    if (collection) {
      state.bookingApi = {
        collection,
        item: paths.find((p) => p.startsWith(collection + "/{")) || null,
      };
    }
  } catch {
    state.bookingApi = null;
  }
}

function renderNav() {
  const route = location.hash || "#/";
  const current = route.split("?")[0];
  const link = (href, text) =>
    el("a", { href, class: current === href ? "nav-button active" : "nav-button", "aria-current": current === href ? "page" : null }, text);
  const items = [link("#/", "Готелі")];
  if (state.user && state.bookingApi) items.push(link("#/bookings", "Мої бронювання"));
  if (isStaff()) items.push(link("#/hotels/new", "Новий готель"));
  if (isAdmin()) items.push(link("#/admin/invitations", "Запросити працівника"));
  if (state.user) {
    items.push(el("span", { class: "user" }, state.user.email,
      el("span", { class: "badge" }, state.user.role)));
    items.push(el("button", { class: "nav-button", type: "button", onclick: logout }, "Вийти"));
  } else {
    items.push(link("#/login", "Увійти"), link("#/register", "Реєстрація"));
  }
  nav.replaceChildren(...items);
}

async function logout() {
  await api("DELETE", "/v1/api/session").catch(() => null);
  state.user = null;
  toast("Ви вийшли з системи.");
  location.hash = "#/";
  renderNav();
}

// ---------- pages ----------

function pager(page, totalPages, onPage) {
  if (!totalPages || totalPages <= 1) return null;
  return el("div", { class: "pager" },
    el("button", { class: "secondary", type: "button", disabled: page <= 0, onclick: () => onPage(page - 1) }, "← Назад"),
    el("span", { class: "muted" }, `Сторінка ${page + 1} з ${totalPages}`),
    el("button", { class: "secondary", type: "button", disabled: page + 1 >= totalPages, onclick: () => onPage(page + 1) }, "Далі →"));
}

function queryString(values) {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) {
    if (value === "" || value === null || value === undefined) continue;
    if (Array.isArray(value)) value.forEach((v) => params.append(key, v));
    else params.append(key, value);
  }
  return params.toString();
}

function hotelCard(hotel) {
  const a = hotel.address || {};
  return el("article", { class: "card" },
    hotel.pictureUrl
      ? el("img", { src: hotel.pictureUrl, alt: hotel.name, loading: "lazy" })
      : el("div", { class: "placeholder", "aria-hidden": "true" }, "🏨"),
    el("div", { class: "body" },
      el("h3", {}, el("a", { href: `#/hotels/${hotel.hotelId}` }, hotel.name)),
      el("span", { class: "muted" }, [a.city, a.district, a.street, a.buildingNumber].filter(Boolean).join(", ")),
      el("span", { class: "price" }, `${money(hotel.pricePerNight)} / ніч`),
      el("span", {}, `★ ${Number(hotel.rating || 0).toFixed(1)}`),
      el("div", { class: "chips" }, (hotel.amenities || []).map((x) => el("span", { class: "chip" }, x))),
      el("a", { class: "button card-action", href: `#/hotels/${hotel.hotelId}` }, "Переглянути кімнати")));
}

function hotelsPage(params) {
  const form = el("form", { class: "grid panel", "aria-label": "Пошук готелів" },
    field("Місто або район", input("location", { value: params.get("location") || "", placeholder: "Kyiv" })),
    field("Заїзд", dateInput("checkIn", params.get("checkIn"))),
    field("Виїзд", dateInput("checkOut", params.get("checkOut"))),
    field("Ціна від", input("minPrice", { type: "number", min: 0, step: "0.01", value: params.get("minPrice") || "" })),
    field("Ціна до", input("maxPrice", { type: "number", min: 0, step: "0.01", value: params.get("maxPrice") || "" })),
    field("Рейтинг від", input("minRating", { type: "number", min: 0, max: 5, step: "0.1", value: params.get("minRating") || "" })),
    field("Рейтинг до", input("maxRating", { type: "number", min: 0, max: 5, step: "0.1", value: params.get("maxRating") || "" })),
    field("Зручності (через кому)", input("amenity", { value: params.getAll("amenity").join(", "), placeholder: "Wi-Fi, Pool" })),
    field("Сортувати за", select("sortBy", [["RATING", "рейтингом"], ["PRICE_PER_NIGHT", "ціною"]], params.get("sortBy") || "RATING")),
    field("Порядок", select("sortOrder", [["DESC", "спадання"], ["ASC", "зростання"]], params.get("sortOrder") || "DESC")),
    el("div", { class: "actions" }, submitButton("Шукати")));
  const results = el("section", { "aria-live": "polite", "aria-label": "Результати пошуку" }, el("p", { class: "muted" }, "Пошук…"));

  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const v = formValues(form);
    location.hash = "#/?" + queryString({ ...v, amenity: listOrEmpty(v.amenity), page: 0 });
  });

  render(el("h1", {}, "Знайдіть готель"), form, results);

  const page = Number(params.get("page") || 0);
  const query = queryString({
    location: params.get("location"), checkIn: params.get("checkIn"), checkOut: params.get("checkOut"),
    minPrice: params.get("minPrice"), maxPrice: params.get("maxPrice"),
    minRating: params.get("minRating"), maxRating: params.get("maxRating"),
    amenity: params.getAll("amenity"), sortBy: params.get("sortBy"), sortOrder: params.get("sortOrder"),
    page, limit: 12,
  });
  api("GET", `/v1/api/hotels?${query}`).then((data) => {
    const items = data.items || [];
    fill(results, 
      el("p", { class: "muted" }, `Знайдено готелів: ${data.totalItems ?? items.length}`),
      items.length ? el("div", { class: "cards" }, items.map(hotelCard)) : el("div", { class: "alert info" }, "Нічого не знайдено. Змініть фільтри."),
      pager(page, data.totalPages, (p) => {
        params.set("page", p);
        location.hash = "#/?" + params.toString();
      }));
  }).catch((error) => {
    fill(results, el("div", { class: "alert error", role: "alert" }, errorText(error)));
  });
}

function roomForm(hotelId, room, onSaved) {
  const editing = Boolean(room);
  const r = room || {};
  const price = r.pricePerNight || {};
  const form = el("form", { class: "grid panel", "aria-label": editing ? "Редагування кімнати" : "Нова кімната" },
    field("Номер кімнати", input("roomNumber", { value: r.roomNumber || "", required: !editing, minlength: 3 })),
    field("Тип", select("roomType", [["SINGLE", "Одномісна"], ["DOUBLE", "Двомісна"], ["SUITE", "Люкс"]], r.roomType || "DOUBLE")),
    field("Ціна за ніч", input("amount", { type: "number", min: 0, step: "0.01", value: price.amount ?? "", required: !editing })),
    field("Валюта", input("currency", { value: price.currency || "UAH", maxlength: 3, required: !editing })),
    field("Статус", select("roomStatus", [["ACTIVE", "Активна"], ["INACTIVE", "Неактивна"]], r.roomStatus || "ACTIVE")),
    field("Зручності (через кому)", input("amenities", { value: (r.amenities || []).join(", ") })),
    el("div", { class: "actions" }, submitButton(editing ? "Зберегти" : "Додати кімнату")));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    withBusy(form, async () => {
      const v = formValues(form);
      const body = {
        roomNumber: v.roomNumber || null,
        roomType: v.roomType,
        pricePerNight: v.amount === "" ? null : { amount: Number(v.amount), currency: v.currency.toUpperCase() },
        roomStatus: v.roomStatus,
        amenities: listOrEmpty(v.amenities),
      };
      const saved = editing
        ? await api("PUT", `/v1/api/hotels/${hotelId}/rooms/${r.roomId}`, body)
        : await api("POST", `/v1/api/hotels/${hotelId}/rooms`, body);
      toast(editing ? `Кімнату ${saved.roomNumber} збережено.` : `Кімнату ${saved.roomNumber} додано.`);
      onSaved();
    });
  });
  return form;
}

function bookingForm(hotelId, room, checkIn, checkOut) {
  const form = el("form", { class: "actions", "aria-label": `Бронювання кімнати ${room.roomNumber}` },
    field("Заїзд", dateInput("checkIn", checkIn, { required: true })),
    field("Виїзд", dateInput("checkOut", checkOut, { required: true })),
    submitButton("Забронювати"));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    if (!state.user) {
      location.hash = "#/login";
      return;
    }
    withBusy(form, async () => {
      const v = formValues(form);
      await api("POST", state.bookingApi.collection, { hotelId, roomId: room.roomId, checkIn: v.checkIn, checkOut: v.checkOut });
      toast(`Кімнату ${room.roomNumber} заброньовано.`);
      location.hash = "#/bookings";
    });
  });
  return form;
}

function roomCard(hotelId, room, filters, reload) {
  const card = el("article", { class: "card" },
    el("div", { class: "body" },
      el("h3", {}, `Кімната ${room.roomNumber}`,
        el("span", { class: room.roomStatus === "ACTIVE" ? "badge" : "badge inactive" }, room.roomStatus === "ACTIVE" ? "активна" : "неактивна")),
      el("span", {}, { SINGLE: "Одномісна", DOUBLE: "Двомісна", SUITE: "Люкс" }[room.roomType] || room.roomType),
      el("span", { class: "price" }, `${money(room.pricePerNight?.amount, room.pricePerNight?.currency)} / ніч`),
      el("div", { class: "chips" }, (room.amenities || []).map((x) => el("span", { class: "chip" }, x))),
      state.bookingApi && room.roomStatus === "ACTIVE" ? bookingForm(hotelId, room, filters.checkIn, filters.checkOut) : null,
      isStaff() ? el("button", {
        class: "secondary", type: "button",
        onclick: () => card.replaceWith(el("div", {}, roomForm(hotelId, room, reload))),
      }, "Редагувати") : null));
  return card;
}

async function hotelPage(hotelId, params) {
  render(el("p", { class: "muted" }, "Завантаження…"));
  let hotel;
  try {
    hotel = await api("GET", `/v1/api/hotels/${encodeURIComponent(hotelId)}`);
  } catch (error) {
    render(el("div", { class: "alert error", role: "alert" }, errorText(error)), el("a", { href: "#/" }, "← До пошуку"));
    return;
  }
  const a = hotel.address || {};
  const filters = {
    checkIn: params.get("checkIn") || "", checkOut: params.get("checkOut") || "",
    roomType: params.get("roomType") || "", sortBy: params.get("sortBy") || "ROOM_NUMBER",
    sortOrder: params.get("sortOrder") || "ASC", page: Number(params.get("page") || 0),
  };
  const filterForm = el("form", { class: "grid panel", "aria-label": "Фільтр кімнат" },
    field("Заїзд", dateInput("checkIn", filters.checkIn)),
    field("Виїзд", dateInput("checkOut", filters.checkOut)),
    field("Тип", select("roomType", [["", "будь-який"], ["SINGLE", "Одномісна"], ["DOUBLE", "Двомісна"], ["SUITE", "Люкс"]], filters.roomType)),
    field("Сортувати за", select("sortBy", [["ROOM_NUMBER", "номером"], ["PRICE_PER_NIGHT", "ціною"]], filters.sortBy)),
    field("Порядок", select("sortOrder", [["ASC", "зростання"], ["DESC", "спадання"]], filters.sortOrder)),
    el("div", { class: "actions" }, submitButton("Показати")));
  filterForm.addEventListener("submit", (event) => {
    event.preventDefault();
    location.hash = `#/hotels/${hotelId}?` + queryString({ ...formValues(filterForm), page: 0 });
  });
  const rooms = el("section", { "aria-live": "polite", "aria-label": "Кімнати готелю" }, el("p", { class: "muted" }, "Завантаження кімнат…"));
  const reload = () => hotelPage(hotelId, params);

  render(
    el("a", { href: "#/" }, "← До пошуку"),
    el("div", { class: "panel" },
      el("h1", {}, hotel.name),
      el("p", { class: "muted" }, [a.city, a.district, a.street, a.buildingNumber].filter(Boolean).join(", ")),
      el("p", {}, el("span", { class: "price" }, `${money(hotel.pricePerNight)} / ніч`), ` · ★ ${Number(hotel.rating || 0).toFixed(1)}`),
      el("div", { class: "chips" }, (hotel.amenities || []).map((x) => el("span", { class: "chip" }, x)))),
    el("h2", {}, "Кімнати"),
    !state.bookingApi && state.user ? el("p", { class: "muted" }, "Бронювання з'явиться, щойно його ввімкнуть у API.") : null,
    filterForm,
    rooms,
    isStaff() ? el("h2", {}, "Додати кімнату") : null,
    isStaff() ? roomForm(hotelId, null, reload) : null);

  const query = queryString({
    checkIn: filters.checkIn, checkOut: filters.checkOut, roomType: filters.roomType,
    sortBy: filters.sortBy, sortOrder: filters.sortOrder, page: filters.page, limit: 12,
  });
  try {
    const data = await api("GET", `/v1/api/hotels/${hotelId}/rooms?${query}`);
    const items = data.items || [];
    fill(rooms, 
      items.length ? el("div", { class: "cards" }, items.map((room) => roomCard(hotelId, room, filters, reload)))
        : el("div", { class: "alert info" }, "Кімнат за цими фільтрами немає."),
      pager(filters.page, data.totalPages, (p) => {
        params.set("page", p);
        location.hash = `#/hotels/${hotelId}?` + params.toString();
      }));
  } catch (error) {
    fill(rooms, el("div", { class: "alert error", role: "alert" }, errorText(error)));
  }
}

function authPage(mode) {
  const titles = { login: "Вхід", register: "Реєстрація" };
  const form = el("form", { class: "stack panel narrow", "aria-label": titles[mode] },
    field("Email", input("email", { type: "email", required: true, autocomplete: "username" })),
    field("Пароль", input("password", {
      type: "password", required: true, minlength: mode === "register" ? 12 : null, maxlength: 72,
      autocomplete: mode === "register" ? "new-password" : "current-password",
    })),
    mode === "register" ? el("p", { class: "muted" }, "Пароль — від 12 до 72 символів.") : null,
    el("div", { class: "actions" }, submitButton(titles[mode])));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    withBusy(form, async () => {
      const v = formValues(form);
      await api("POST", `/v1/auth/${mode}`, { email: v.email, password: v.password });
      await loadSession();
      toast(mode === "login" ? "Ви увійшли." : "Акаунт створено.");
      location.hash = "#/";
    });
  });
  render(el("h1", {}, titles[mode]), form,
    el("p", { class: "muted" }, mode === "login"
      ? el("span", {}, "Немає акаунта? ", el("a", { href: "#/register" }, "Зареєструйтеся"))
      : el("span", {}, "Вже є акаунт? ", el("a", { href: "#/login" }, "Увійдіть"))));
}

function workerRegistrationPage(params) {
  const token = params.get("token") || "";
  const form = el("form", { class: "stack panel narrow", "aria-label": "Реєстрація працівника" },
    !token ? el("div", { class: "alert error" }, "У посиланні немає токена запрошення.") : null,
    field("Пароль", input("password", { type: "password", required: true, minlength: 12, maxlength: 72, autocomplete: "new-password" })),
    el("div", { class: "actions" }, submitButton("Завершити реєстрацію")));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    withBusy(form, async () => {
      await api("POST", "/v1/auth/register/worker", { token, password: formValues(form).password });
      await loadSession();
      toast("Акаунт працівника створено.");
      location.hash = "#/";
    });
  });
  render(el("h1", {}, "Реєстрація працівника"),
    el("p", { class: "muted" }, "Задайте пароль для акаунта, на який вас запросив адміністратор."), form);
}

function newHotelPage() {
  if (!isStaff()) {
    render(el("div", { class: "alert error" }, "Створювати готелі можуть лише працівники та адміністратори."));
    return;
  }
  const form = el("form", { class: "grid panel", "aria-label": "Новий готель" },
    field("Назва", input("name", { required: true, minlength: 3, maxlength: 40 })),
    field("Місто", input("address.city", { required: true, minlength: 3, maxlength: 30 })),
    field("Район", input("address.district", { required: true, minlength: 3, maxlength: 30 })),
    field("Вулиця", input("address.street", { required: true, minlength: 3, maxlength: 30 })),
    field("Номер будинку", input("address.buildingNumber", { type: "number", min: 1, max: 100, required: true })),
    el("div", { class: "actions" }, submitButton("Створити готель")));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    withBusy(form, async () => {
      const v = formValues(form);
      const hotel = await api("POST", "/v1/api/hotels", {
        name: v.name,
        address: {
          city: v["address.city"], district: v["address.district"], street: v["address.street"],
          buildingNumber: numberOrNull(v["address.buildingNumber"]),
        },
      });
      toast(`Готель «${hotel.name}» створено.`);
      location.hash = `#/hotels/${hotel.hotelId}`;
    });
  });
  render(el("h1", {}, "Новий готель"), form);
}

function invitationsPage() {
  if (!isAdmin()) {
    render(el("div", { class: "alert error" }, "Запрошувати працівників може лише адміністратор."));
    return;
  }
  const result = el("div");
  const form = el("form", { class: "stack panel narrow", "aria-label": "Запрошення працівника" },
    field("Email працівника", input("email", { type: "email", required: true })),
    el("div", { class: "actions" }, submitButton("Створити запрошення")));
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    withBusy(form, async () => {
      const invitation = await api("POST", "/v1/api/admin/worker-invitations", { email: formValues(form).email });
      const link = el("input", { value: invitation.registrationUrl, readonly: true, "aria-label": "Посилання-запрошення" });
      fill(result, el("div", { class: "panel narrow" },
        el("div", { class: "alert ok" }, `Запрошення дійсне до ${new Date(invitation.expiresAt).toLocaleString("uk-UA")}.`),
        el("div", { class: "copy" }, link, el("button", {
          type: "button", class: "secondary",
          onclick: () => navigator.clipboard.writeText(link.value).then(() => toast("Посилання скопійовано.")),
        }, "Копіювати")),
        el("p", { class: "muted" }, "Надішліть посилання працівнику: за ним він задасть пароль.")));
      form.reset();
    });
  });
  render(el("h1", {}, "Запросити працівника"), form, result);
}

async function bookingsPage() {
  if (!state.user) {
    location.hash = "#/login";
    return;
  }
  if (!state.bookingApi) {
    render(el("h1", {}, "Мої бронювання"), el("div", { class: "alert info" }, "Бронювання ще не ввімкнено в API."));
    return;
  }
  render(el("h1", {}, "Мої бронювання"), el("p", { class: "muted" }, "Завантаження…"));
  try {
    const data = await api("GET", state.bookingApi.collection);
    const items = Array.isArray(data) ? data : data.items || [];
    const rows = items.map((b) => el("tr", {},
      el("td", {}, b.hotelName || b.hotelId || "—"),
      el("td", {}, b.roomNumber || b.roomId || "—"),
      el("td", {}, `${isoToUa(b.checkIn)} — ${isoToUa(b.checkOut)}`),
      el("td", {}, b.status || "—"),
      el("td", {}, state.bookingApi.item && b.status !== "CANCELLED" ? el("button", {
        type: "button", class: "secondary",
        onclick: async () => {
          try {
            await api("DELETE", state.bookingApi.item.replace(/\{[^}]+\}/, b.bookingId || b.id));
            toast("Бронювання скасовано.");
            bookingsPage();
          } catch (error) {
            toast(errorText(error));
          }
        },
      }, "Скасувати") : null)));
    render(el("h1", {}, "Мої бронювання"), items.length
      ? el("div", { class: "panel" }, el("table", {},
        el("thead", {}, el("tr", {}, el("th", {}, "Готель"), el("th", {}, "Кімната"), el("th", {}, "Дати"), el("th", {}, "Статус"), el("th", {}))),
        el("tbody", {}, rows)))
      : el("div", { class: "alert info" }, "У вас ще немає бронювань."));
  } catch (error) {
    render(el("h1", {}, "Мої бронювання"), el("div", { class: "alert error", role: "alert" }, errorText(error)));
  }
}

// ---------- router ----------

async function route() {
  const hash = location.hash.slice(1) || "/";
  const [path, query = ""] = hash.split("?");
  const params = new URLSearchParams(query);
  renderNav();
  if (path === "/" || path === "") return hotelsPage(params);
  if (path === "/login") return authPage("login");
  if (path === "/register") return authPage("register");
  if (path === "/register/worker") return workerRegistrationPage(params);
  if (path === "/hotels/new") return newHotelPage();
  if (path === "/admin/invitations") return invitationsPage();
  if (path === "/bookings") return bookingsPage();
  const hotel = path.match(/^\/hotels\/([^/]+)$/);
  if (hotel) return hotelPage(hotel[1], params);
  render(el("div", { class: "alert error" }, "Сторінку не знайдено."), el("a", { href: "#/" }, "На головну"));
}

async function start() {
  // Invitation links point to /register/worker?token=...; continue them inside the app.
  if (location.pathname.replace(/\/$/, "") === "/register/worker") {
    history.replaceState(null, "", "/#/register/worker" + location.search);
  }
  await Promise.all([loadSession(), detectBookingApi()]);
  window.addEventListener("hashchange", route);
  route();
}

start();
