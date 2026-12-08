import { useState } from "react";
import DatePicker from "react-datepicker";
import "react-datepicker/dist/react-datepicker.css";
import "./CustomDatePickerStyles.css";

type CustomDatePickerProps = {
  checkIn?: string | null;
  checkOut?: string | null;
};

function fromIso(value?: string | null): Date | null {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const [year, month, day] = value.split("-").map(Number);
  const date = new Date(year, month - 1, day);
  return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day ? date : null;
}

function toIso(date: Date | null): string {
  if (!date) return "";
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, "0");
  const day = String(date.getDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

/** Two linked calendar inputs. Their named form values are ISO dates for the hotel search API. */
export function CustomDatePicker({ checkIn: initialCheckIn, checkOut: initialCheckOut }: CustomDatePickerProps) {
  const [checkIn, setCheckIn] = useState<Date | null>(() => fromIso(initialCheckIn));
  const [checkOut, setCheckOut] = useState<Date | null>(() => fromIso(initialCheckOut));
  const earliestDate = new Date();
  earliestDate.setHours(0, 0, 0, 0);
  const earliestCheckOut = checkIn ? new Date(checkIn) : earliestDate;
  if (checkIn) earliestCheckOut.setDate(earliestCheckOut.getDate() + 1);

  function changeCheckIn(date: Date | null) {
    setCheckIn(date);
    if (date && checkOut && checkOut <= date) setCheckOut(null);
  }

  return (
    <div className="date-picker-container">
      <label className="date-picker-field">
        Заїзд
        <DatePicker
          selected={checkIn}
          onChange={changeCheckIn}
          selectsStart
          startDate={checkIn}
          endDate={checkOut}
          minDate={earliestDate}
          dateFormat="dd/MM/yyyy"
          placeholderText="Оберіть дату заїзду"
          autoComplete="off"
        />
      </label>
      <label className="date-picker-field">
        Виїзд
        <DatePicker
          selected={checkOut}
          onChange={setCheckOut}
          selectsEnd
          startDate={checkIn}
          endDate={checkOut}
          minDate={earliestCheckOut}
          dateFormat="dd/MM/yyyy"
          placeholderText="Оберіть дату виїзду"
          autoComplete="off"
        />
      </label>
      <input type="hidden" name="checkIn" value={toIso(checkIn)} />
      <input type="hidden" name="checkOut" value={toIso(checkOut)} />
    </div>
  );
}

export default CustomDatePicker;
