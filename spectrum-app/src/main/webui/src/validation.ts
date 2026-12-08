// Client-side form checks with Ukrainian messages. Forms are rendered with noValidate, because the
// browser's own messages follow the browser language, not the page language.

import { ApiError, errorText } from "./api";

export type FormErrors = { form?: string; fields: Record<string, string> };

export const noErrors: FormErrors = { fields: {} };

type Checkable = {
  validity: ValidityState;
  type: string;
  minLength: number;
  maxLength: number;
  min: string;
  max: string;
  dataset: DOMStringMap;
};

/** Ukrainian message for the HTML constraint an input breaks. */
export function validityMessage(input: Checkable): string {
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

/** Checks all inputs of a form; returns the errors by input name (empty when valid). */
export function checkForm(form: HTMLFormElement): FormErrors {
  const fields: Record<string, string> = {};
  for (const element of Array.from(form.elements)) {
    if (!(element instanceof HTMLInputElement || element instanceof HTMLSelectElement)) continue;
    if (!element.name || element.checkValidity()) continue;
    fields[element.name] = validityMessage(element as unknown as Checkable);
  }
  return { fields };
}

export const hasErrors = (errors: FormErrors) => Boolean(errors.form) || Object.keys(errors.fields).length > 0;

/** Turns an API error into form errors: validation errors by field, the rest as one message. */
export function apiFormErrors(error: unknown, fieldNames: string[]): FormErrors {
  const fields: Record<string, string> = {};
  const unmatched: string[] = [];
  if (error instanceof ApiError) {
    for (const f of error.fields) {
      const name = fieldNames.find((n) => n === f.path || n === f.path.split(".").pop());
      if (name) fields[name] = f.message;
      else unmatched.push(`${f.path}: ${f.message}`);
    }
  }
  return { form: [errorText(error), ...unmatched].join(" "), fields };
}
