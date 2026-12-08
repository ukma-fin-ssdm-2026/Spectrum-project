import { describe, expect, it } from "vitest";
import { ApiError, errorText, queryString } from "./api";
import { apiFormErrors, validityMessage } from "./validation";
import { findBookingApi } from "./session";

const validity = (flags: Partial<ValidityState>) =>
  ({ valueMissing: false, typeMismatch: false, patternMismatch: false, tooShort: false, tooLong: false, rangeUnderflow: false, rangeOverflow: false, stepMismatch: false, badInput: false, ...flags }) as ValidityState;

const input = (flags: Partial<ValidityState>, extra: Record<string, unknown> = {}) => ({
  validity: validity(flags), type: "text", minLength: 12, maxLength: 72, min: "0", max: "5", dataset: {}, ...extra,
});

describe("validityMessage", () => {
  it("gives Ukrainian messages for the browser constraints", () => {
    expect(validityMessage(input({ valueMissing: true }))).toBe("Заповніть це поле.");
    expect(validityMessage(input({ typeMismatch: true }, { type: "email" }))).toBe("Введіть коректну адресу електронної пошти.");
    expect(validityMessage(input({ tooShort: true }))).toBe("Щонайменше 12 символів.");
    expect(validityMessage(input({ rangeOverflow: true }))).toBe("Значення не більше 5.");
  });

  it("explains the date format for date fields", () => {
    expect(validityMessage(input({ patternMismatch: true }, { dataset: { date: "" } }))).toBe("Дата у форматі дд.мм.рррр.");
  });
});

describe("API errors", () => {
  it("maps server validation errors to form fields, including nested paths", () => {
    const error = new ApiError(400, { fields: [{ path: "address.city", message: "too short" }, { path: "name", message: "required" }, { path: "other", message: "x" }] });
    const result = apiFormErrors(error, ["name", "address.city"]);
    expect(result.fields).toEqual({ "address.city": "too short", name: "required" });
    expect(result.form).toBe("Перевірте дані у формі. other: x");
  });

  it("gives readable messages for status codes and network failures", () => {
    expect(errorText(new ApiError(403, null))).toBe("Недостатньо прав для цієї дії.");
    expect(errorText(new ApiError(409, null))).toBe("Такий запис уже існує.");
    expect(errorText(new TypeError("Failed to fetch"))).toBe("Сервер недоступний. Спробуйте пізніше.");
  });

  it("builds query strings without empty values and with repeated keys", () => {
    expect(queryString({ location: "Kyiv", minPrice: "", amenity: ["Wi-Fi", "Pool"], page: 0, sortBy: null })).toBe("location=Kyiv&amenity=Wi-Fi&amenity=Pool&page=0");
  });
});

describe("findBookingApi", () => {
  it("turns bookings on only when the spec has a bookings collection with POST", () => {
    const paths = ["/v1/api/hotels", "/v1/api/bookings", "/v1/api/bookings/{bookingId}"];
    expect(findBookingApi(paths, (p) => p === "/v1/api/bookings")).toEqual({ collection: "/v1/api/bookings", item: "/v1/api/bookings/{bookingId}" });
    expect(findBookingApi(["/v1/api/hotels"], () => true)).toBeNull();
    expect(findBookingApi(paths, () => false)).toBeNull();
  });
});
