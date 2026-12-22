import type { InputHTMLAttributes, TextareaHTMLAttributes } from 'react';

type Props = { name: string; label: string; error?: string; multiline?: boolean } & InputHTMLAttributes<HTMLInputElement> &
  TextareaHTMLAttributes<HTMLTextAreaElement>;

export function Field({ name, label, error, multiline, ...props }: Props) {
  const Tag = multiline ? 'textarea' : 'input';
  return (
    <div>
      <label htmlFor={name} className="mb-1.5 block text-sm font-bold">
        {label}
      </label>
      <Tag id={name} name={name} data-testid={`field-${name}`} aria-invalid={!!error} aria-describedby={error ? `${name}-error` : undefined} className="input" {...props} />
      {error && (
        <p id={`${name}-error`} className="mt-1 text-sm font-semibold text-danger">
          {error}
        </p>
      )}
    </div>
  );
}
