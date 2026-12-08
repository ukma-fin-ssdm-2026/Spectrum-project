import { api, type Room  } from "../../api";
import { FormAlert, formValues, Input, Select, useFormSubmit } from "../../components/Form";
import { AmenitiesPicker } from "./AmenitiesPicker";
import { useSession } from "../../session";

const roomTypeOptions: [string, string][] = [["SINGLE", "Одномісна"], ["DOUBLE", "Двомісна"], ["SUITE", "Люкс"]];

export function RoomForm({ hotelId, room, onSaved }: { hotelId: string; room?: Room; onSaved: () => void }) {
    const { toast } = useSession();
    const editing = Boolean(room);
    const fields = ["roomNumber", "roomType", "amount", "currency", "roomStatus", "amenities"];
    const { errors, busy, onSubmit } = useFormSubmit(fields, async (form) => {
      const v = formValues(form);
      const body = {
        roomNumber: v.roomNumber || null,
        roomType: v.roomType,
        pricePerNight: v.amount === "" ? null : { amount: Number(v.amount), currency: v.currency.toUpperCase() },
        roomStatus: v.roomStatus,
        amenities: new FormData(form).getAll("amenities").map(String),
      };
      const saved = editing
        ? await api<Room>("PUT", `/v1/api/hotels/${hotelId}/rooms/${room!.roomId}`, body)
        : await api<Room>("POST", `/v1/api/hotels/${hotelId}/rooms`, body);
      toast(editing ? `Кімнату ${saved.roomNumber} збережено.` : `Кімнату ${saved.roomNumber} додано.`);
      if (!editing) form.reset();
      onSaved();
    });
  
    return (
      <form className="grid panel" aria-label={editing ? "Редагування кімнати" : "Нова кімната"} noValidate onSubmit={onSubmit}>
        <FormAlert errors={errors} />
        <Input label="Номер кімнати" name="roomNumber" errors={errors} defaultValue={room?.roomNumber ?? ""} required={!editing} minLength={3} maxLength={40} />
        <Select label="Тип" name="roomType" defaultValue={room?.roomType ?? "DOUBLE"} options={roomTypeOptions} />
        <Input label="Ціна за ніч" name="amount" type="number" min={0} step="0.01" errors={errors} defaultValue={room?.pricePerNight?.amount ?? ""} required={!editing} />
        <Input label="Валюта" name="currency" errors={errors} defaultValue={room?.pricePerNight?.currency ?? "UAH"} required={!editing} maxLength={3} />
        <Select label="Статус" name="roomStatus" defaultValue={room?.roomStatus ?? "ACTIVE"} options={[["ACTIVE", "Активна"], ["INACTIVE", "Неактивна"]]} />
        <AmenitiesPicker selected={room?.amenities ?? []} />
        <div className="actions">
          <button type="submit" disabled={busy}>
            {editing ? "Зберегти" : "Додати кімнату"}
          </button>
        </div>
      </form>
    );
  }