import { describe, expect, it } from "vitest";
import { addressLine, hotelPrice, isoToUa, listFromText, money, uaToIso } from "./format";

describe("dates", () => {
  it("converts ISO dates to дд.мм.рррр and back", () => {
    expect(isoToUa("2027-06-15")).toBe("15.06.2027");
    expect(uaToIso("15.06.2027")).toBe("2027-06-15");
  });

  it("leaves values that are not complete dates as typed, so the server reports them", () => {
    expect(uaToIso("15.6.2027")).toBe("15.6.2027");
    expect(isoToUa("")).toBe("");
    expect(isoToUa(null)).toBe("");
  });
});

describe("display helpers", () => {
  it("formats money with two decimals and a dash for a missing price", () => {
    expect(money(145)).toBe("145.00 UAH");
    expect(money(99.5, "EUR")).toBe("99.50 EUR");
    expect(money(null)).toBe("—");
  });

  it("joins the address parts that are present", () => {
    expect(addressLine({ city: "Kyiv", district: "Podil", street: "Skovorody", buildingNumber: 7 })).toBe("Kyiv, Podil, Skovorody, 7");
    expect(addressLine(null)).toBe("");
  });

  it("shows the hotel price as a price from, or that the hotel has no rooms yet", () => {
    expect(hotelPrice(900)).toBe("від 900.00 UAH / ніч");
    expect(hotelPrice(0)).toBe("ще немає кімнат");
    expect(hotelPrice(12.3, "USD")).toBe("від 12.30 USD / ніч");
    expect(hotelPrice(null, "USD")).toBe("ще немає кімнат");
  });

  it("splits a comma-separated list and drops empty items", () => {
    expect(listFromText(" Wi-Fi, Pool ,, ")).toEqual(["Wi-Fi", "Pool"]);
  });
});
