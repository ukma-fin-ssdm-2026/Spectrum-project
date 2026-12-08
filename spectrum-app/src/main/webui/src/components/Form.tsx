import { useState, type FormEvent, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes } from "react";
import { 
  // datePattern, isoToUa,
   uaToIso } from "../format";
import { apiFormErrors, checkForm, hasErrors, noErrors, type FormErrors } from "../validation";

/** Trimmed form values by input name; date fields (data-date) are converted to ISO. */
export function formValues(form: HTMLFormElement): Record<string, string> {
  const values: Record<string, string> = {};
  for (const [key, raw] of new FormData(form).entries()) {
    const value = String(raw).trim();
    const input = form.elements.namedItem(key);
    values[key] = input instanceof HTMLInputElement && "date" in input.dataset ? uaToIso(value) : value;
  }
  return values;
}

type FieldProps = { label: string; error?: string; children: ReactNode };

export function Field({ label, error, children }: FieldProps) {
  return (
    <label>
      {label}
      {children}
      {error ? <span className="field-error">{error}</span> : null}
    </label>
  );
}

export type InputProps = InputHTMLAttributes<HTMLInputElement> & { label: string; name: string; errors: FormErrors };

export function Input({ label, errors, className, ...props }: InputProps) {
  const error = errors.fields[props.name];
  return (
    <Field label={label} error={error}>
      <input {...props} className={[className, error ? "invalid" : ""].filter(Boolean).join(" ") || undefined} aria-invalid={error ? true : undefined} />
    </Field>
  );
}

/** Text field for дд.мм.рррр dates; formValues converts it to ISO. */
// export function DateInput({ value, ...props }: Omit<InputProps, "value"> & { value?: string | null }) {
//   return (
//     <Input
//       {...props}
//       defaultValue={isoToUa(value)}
//       placeholder="дд.мм.рррр"
//       inputMode="numeric"
//       pattern={datePattern}
//       maxLength={10}
//       autoComplete="off"
//       data-date=""
//     />
//   );
// }

type SelectProps = SelectHTMLAttributes<HTMLSelectElement> & {
  label: string;
  name: string;
  options: [string, string][];
};

export function Select({ label, options, ...props }: SelectProps) {
  return (
    <Field label={label}>
      <select {...props}>
        {options.map(([value, text]) => (
          <option key={value} value={value}>
            {text}
          </option>
        ))}
      </select>
    </Field>
  );
}

export function FormAlert({ errors }: { errors: FormErrors }) {
  return errors.form ? (
    <div className="alert error" role="alert">
      {errors.form}
    </div>
  ) : null;
}

/**
 * Form state: checks the inputs before sending, then shows API validation errors next to the
 * fields they belong to. `fieldNames` are the input names that may receive a server error.
 */
export function useFormSubmit(fieldNames: string[], action: (form: HTMLFormElement) => Promise<void>) {
  const [errors, setErrors] = useState<FormErrors>(noErrors);
  const [busy, setBusy] = useState(false);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const local = checkForm(form);
    setErrors(local);
    if (hasErrors(local)) {
      const first = form.querySelector<HTMLElement>(`[name="${Object.keys(local.fields)[0]}"]`);
      first?.focus();
      return;
    }
    setBusy(true);
    try {
      await action(form);
    } catch (error) {
      setErrors(apiFormErrors(error, fieldNames));
    } finally {
      setBusy(false);
    }
  }

  return { errors, busy, onSubmit, setErrors };
}
