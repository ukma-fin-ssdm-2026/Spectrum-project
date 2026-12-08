import { useNavigate } from "react-router-dom";
import { useSession } from "../../session";
import { FormAlert, formValues, useFormSubmit } from "../../components/Form";
import { api, Room } from "../../api";
import CustomDatePicker from "../../components/Common/DatePicker/CustomDatePicker";
// import {CustomDatePicker} from "../../components/Common/DatePicker/CustomDatePicker";

export function BookingForm({ hotelId, room, 
    checkIn, checkOut 
}: { hotelId: string; room: Room; checkIn: string; checkOut: string }) {
    const { user, bookingApi, toast } = useSession();
    const navigate = useNavigate();
    const { errors, busy, onSubmit } = useFormSubmit(["checkIn", "checkOut"], async (form) => {
      if (!user) {
        navigate("/login");
        return;
      }
      const v = formValues(form);
      await api("POST", bookingApi!.collection, { hotelId, roomId: room.roomId, checkIn: v.checkIn, checkOut: v.checkOut });
      toast(`Кімнату ${room.roomNumber} заброньовано.`);
      navigate("/bookings");
    });
    return (
      <form className="booking" aria-label={`Бронювання кімнати ${room.roomNumber}`} noValidate onSubmit={onSubmit}>
        <FormAlert errors={errors} />
        {/* <CustomDatePicker label="Заїзд" name="checkIn" errors={errors} value={checkIn} required />
        <CustomDatePicker label="Виїзд" name="checkOut" errors={errors} value={checkOut} required /> */}
        <CustomDatePicker checkIn={checkIn} checkOut={checkOut} />
        <button type="submit" disabled={busy}>
          Забронювати
        </button>
      </form>
    );
  }