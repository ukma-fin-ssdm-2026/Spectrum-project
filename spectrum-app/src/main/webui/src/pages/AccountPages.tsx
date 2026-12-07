import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { api, type Hotel, type WorkerInvitation } from "../api";
import { FormAlert, Input, formValues, useFormSubmit } from "../components/Form";
import { isAdmin, isStaff, useSession } from "../session";

export function AuthPage({ mode }: { mode: "login" | "register" }) {
  const { refresh, toast } = useSession();
  const navigate = useNavigate();
  const title = mode === "login" ? "Вхід" : "Реєстрація";
  const { errors, busy, onSubmit } = useFormSubmit(["email", "password"], async (form) => {
    const v = formValues(form);
    await api("POST", `/v1/auth/${mode}`, { email: v.email, password: v.password });
    await refresh();
    toast(mode === "login" ? "Ви увійшли." : "Акаунт створено.");
    navigate("/");
  });

  return (
    <div className="auth-page">
      <h1>{title}</h1>
      <form className="stack panel" aria-label={title} noValidate onSubmit={onSubmit}>
        <FormAlert errors={errors} />
        <Input label="Email" name="email" type="email" required autoComplete="username" errors={errors} />
        <Input
          label="Пароль"
          name="password"
          type="password"
          required
          minLength={mode === "register" ? 12 : undefined}
          maxLength={72}
          autoComplete={mode === "register" ? "new-password" : "current-password"}
          errors={errors}
        />
        {mode === "register" ? <p className="muted">Пароль — від 12 до 72 символів.</p> : null}
        <div className="actions">
          <button type="submit" disabled={busy}>
            {title}
          </button>
        </div>
      </form>
      <p className="muted">
        {mode === "login" ? (
          <>
            Немає акаунта? <Link to="/register">Зареєструйтеся</Link>
          </>
        ) : (
          <>
            Вже є акаунт? <Link to="/login">Увійдіть</Link>
          </>
        )}
      </p>
    </div>
  );
}

export function WorkerRegistrationPage() {
  const [params] = useSearchParams();
  const token = params.get("token") ?? "";
  const { refresh, toast } = useSession();
  const navigate = useNavigate();
  const { errors, busy, onSubmit } = useFormSubmit(["password"], async (form) => {
    await api("POST", "/v1/auth/register/worker", { token, password: formValues(form).password });
    await refresh();
    toast("Акаунт працівника створено.");
    navigate("/");
  });

  return (
    <div className="auth-page">
      <h1>Реєстрація працівника</h1>
      <p className="muted">Задайте пароль для акаунта, на який вас запросив адміністратор.</p>
      <form className="stack panel" aria-label="Реєстрація працівника" noValidate onSubmit={onSubmit}>
        {!token ? <div className="alert error">У посиланні немає токена запрошення.</div> : null}
        <FormAlert errors={errors} />
        <Input label="Пароль" name="password" type="password" required minLength={12} maxLength={72} autoComplete="new-password" errors={errors} />
        <div className="actions">
          <button type="submit" disabled={busy || !token}>
            Завершити реєстрацію
          </button>
        </div>
      </form>
    </div>
  );
}

export function NewHotelPage() {
  const { user, toast } = useSession();
  const navigate = useNavigate();
  const fields = ["name", "address.city", "address.district", "address.street", "address.buildingNumber"];
  const { errors, busy, onSubmit } = useFormSubmit(fields, async (form) => {
    const v = formValues(form);
    const hotel = await api<Hotel>("POST", "/v1/api/hotels", {
      name: v.name,
      address: {
        city: v["address.city"],
        district: v["address.district"],
        street: v["address.street"],
        buildingNumber: v["address.buildingNumber"] === "" ? null : Number(v["address.buildingNumber"]),
      },
    });
    toast(`Готель «${hotel.name}» створено.`);
    navigate(`/hotels/${hotel.hotelId}`);
  });

  if (!isStaff(user)) {
    return <div className="alert error">Створювати готелі можуть лише працівники та адміністратори.</div>;
  }
  return (
    <>
      <h1>Новий готель</h1>
      <form className="grid panel" aria-label="Новий готель" noValidate onSubmit={onSubmit}>
        <FormAlert errors={errors} />
        <Input label="Назва" name="name" required minLength={3} maxLength={40} errors={errors} />
        <Input label="Місто" name="address.city" required minLength={3} maxLength={30} errors={errors} />
        <Input label="Район" name="address.district" required minLength={3} maxLength={30} errors={errors} />
        <Input label="Вулиця" name="address.street" required minLength={3} maxLength={30} errors={errors} />
        <Input label="Номер будинку" name="address.buildingNumber" type="number" min={1} max={100} required errors={errors} />
        <div className="actions">
          <button type="submit" disabled={busy}>
            Створити готель
          </button>
        </div>
      </form>
    </>
  );
}

export function InvitationsPage() {
  const { user, toast } = useSession();
  const [invitation, setInvitation] = useState<WorkerInvitation | null>(null);
  const { errors, busy, onSubmit } = useFormSubmit(["email"], async (form) => {
    setInvitation(await api<WorkerInvitation>("POST", "/v1/api/admin/worker-invitations", { email: formValues(form).email }));
    form.reset();
  });

  if (!isAdmin(user)) return <div className="alert error">Запрошувати працівників може лише адміністратор.</div>;
  return (
    <>
      <h1>Запросити працівника</h1>
      <form className="stack panel narrow" aria-label="Запрошення працівника" noValidate onSubmit={onSubmit}>
        <FormAlert errors={errors} />
        <Input label="Email працівника" name="email" type="email" required errors={errors} />
        <div className="actions">
          <button type="submit" disabled={busy}>
            Створити запрошення
          </button>
        </div>
      </form>
      {invitation ? (
        <div className="panel narrow">
          <div className="alert ok">Запрошення дійсне до {new Date(invitation.expiresAt).toLocaleString("uk-UA")}.</div>
          <div className="copy">
            <input value={invitation.registrationUrl} readOnly aria-label="Посилання-запрошення" />
            <button
              type="button"
              className="secondary"
              onClick={() => navigator.clipboard.writeText(invitation.registrationUrl).then(() => toast("Посилання скопійовано."))}
            >
              Копіювати
            </button>
          </div>
          <p className="muted">Надішліть посилання працівнику: за ним він задасть пароль.</p>
        </div>
      ) : null}
    </>
  );
}
