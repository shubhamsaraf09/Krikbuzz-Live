import { useEffect, useRef, useState } from 'react';
import type { FormEvent, KeyboardEvent } from 'react';
import { ApiError, apiRequest } from '../lib/api';
import type { AuthSession } from '../lib/auth';
import './AuthPanel.css';

type AuthMode = 'signin' | 'signup';

type FieldErrors = {
  email?: string;
  password?: string;
  name?: string;
};

type AuthPanelProps = {
  notice?: string | null;
  onClose: () => void;
  onAuthenticated: (session: AuthSession) => void;
};

function focusableElements(root: HTMLElement): HTMLElement[] {
  const nodes = root.querySelectorAll<HTMLElement>(
    'button:not([disabled]), input:not([disabled]), [href], select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
  );
  return Array.from(nodes);
}

export function AuthPanel({ notice, onClose, onAuthenticated }: AuthPanelProps) {
  const [mode, setMode] = useState<AuthMode>('signin');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [name, setName] = useState('');
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const dialogRef = useRef<HTMLDivElement | null>(null);
  const emailRef = useRef<HTMLInputElement | null>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    previousFocusRef.current =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;
    emailRef.current?.focus();
    return () => {
      const target = previousFocusRef.current;
      if (target && target.isConnected) {
        target.focus();
      }
    };
  }, []);

  function switchMode(next: AuthMode) {
    setMode(next);
    setErrors({});
    setFormError(null);
  }

  function validate(): boolean {
    const next: FieldErrors = {};
    const trimmedEmail = email.trim();
    if (!trimmedEmail) {
      next.email = 'Enter your email.';
    } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      next.email = 'Enter a valid email address.';
    }
    if (!password) {
      next.password = 'Enter your password.';
    } else if (mode === 'signup' && password.length < 8) {
      next.password = 'Use at least 8 characters.';
    } else if (mode === 'signup' && password.length > 72) {
      next.password = 'Use at most 72 characters.';
    }
    if (mode === 'signup') {
      const trimmedName = name.trim();
      if (!trimmedName) {
        next.name = 'Enter your name.';
      } else if (trimmedName.length > 100) {
        next.name = 'Use at most 100 characters.';
      }
    }
    setErrors(next);
    return Object.keys(next).length === 0;
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);
    if (!validate()) {
      return;
    }
    setSubmitting(true);
    let success = false;
    try {
      const path = mode === 'signin' ? '/api/auth/login' : '/api/auth/signup';
      const body =
        mode === 'signin'
          ? { email: email.trim(), password }
          : { email: email.trim(), password, name: name.trim() };
      const session = await apiRequest<AuthSession>(path, { method: 'POST', body });
      if (
        !session ||
        typeof session.token !== 'string' ||
        !session.user ||
        typeof session.user.id !== 'number'
      ) {
        setFormError('Unexpected response from the server.');
        return;
      }
      success = true;
      onAuthenticated(session);
    } catch (error) {
      if (error instanceof ApiError) {
        if (error.status === 400 && error.fields) {
          const next: FieldErrors = {};
          if (error.fields.email) {
            next.email = error.fields.email;
          }
          if (error.fields.password) {
            next.password = error.fields.password;
          }
          if (error.fields.name) {
            next.name = error.fields.name;
          }
          setErrors(next);
          if (Object.keys(next).length === 0) {
            setFormError('Check the form and try again.');
          }
        } else if (error.status === 401) {
          setFormError('Invalid email or password.');
        } else if (error.status === 409) {
          setErrors({ email: 'This email is already registered.' });
        } else if (error.status === 0) {
          setFormError('Network error. Try again.');
        } else {
          setFormError(error.message || 'Could not complete the request.');
        }
      } else {
        setFormError('Something went wrong. Try again.');
      }
    } finally {
      if (!success) {
        setSubmitting(false);
      }
    }
  }

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      onClose();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const root = dialogRef.current;
    if (!root) {
      return;
    }
    const focusables = focusableElements(root);
    if (focusables.length === 0) {
      return;
    }
    const first = focusables[0];
    const last = focusables[focusables.length - 1];
    const active = document.activeElement;
    if (event.shiftKey) {
      if (active === first || !root.contains(active)) {
        event.preventDefault();
        last.focus();
      }
    } else if (active === last || !root.contains(active)) {
      event.preventDefault();
      first.focus();
    }
  }

  const passwordDescribedBy =
    [errors.password ? 'auth-password-error' : null, mode === 'signup' ? 'auth-password-hint' : null]
      .filter(Boolean)
      .join(' ') || undefined;

  return (
    <div className="auth-overlay">
      <div
        className="auth-dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="auth-title"
        ref={dialogRef}
        onKeyDown={handleKeyDown}
      >
        <div className="auth-header">
          <h2 id="auth-title" className="auth-title">
            {mode === 'signin' ? 'Sign in' : 'Sign up'}
          </h2>
          <button type="button" className="header-button" onClick={onClose}>
            Close
          </button>
        </div>

        {notice ? (
          <p className="form-notice" role="status">
            {notice}
          </p>
        ) : null}

        <form className="auth-form" onSubmit={handleSubmit} noValidate>
          <div className="field">
            <label className="field-label" htmlFor="auth-email">
              Email
            </label>
            <input
              ref={emailRef}
              id="auth-email"
              name="email"
              type="email"
              className="text-input"
              autoComplete="email"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              aria-invalid={errors.email ? true : undefined}
              aria-describedby={errors.email ? 'auth-email-error' : undefined}
            />
            {errors.email ? (
              <p id="auth-email-error" className="field-error" role="alert">
                {errors.email}
              </p>
            ) : null}
          </div>

          <div className="field">
            <label className="field-label" htmlFor="auth-password">
              Password
            </label>
            <input
              id="auth-password"
              name="password"
              type="password"
              className="text-input"
              autoComplete={mode === 'signin' ? 'current-password' : 'new-password'}
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              aria-invalid={errors.password ? true : undefined}
              aria-describedby={passwordDescribedBy}
            />
            {mode === 'signup' ? (
              <p id="auth-password-hint" className="field-hint">
                At least 8 characters
              </p>
            ) : null}
            {errors.password ? (
              <p id="auth-password-error" className="field-error" role="alert">
                {errors.password}
              </p>
            ) : null}
          </div>

          {mode === 'signup' ? (
            <div className="field">
              <label className="field-label" htmlFor="auth-name">
                Name
              </label>
              <input
                id="auth-name"
                name="name"
                type="text"
                className="text-input"
                autoComplete="name"
                value={name}
                onChange={(event) => setName(event.target.value)}
                aria-invalid={errors.name ? true : undefined}
                aria-describedby={errors.name ? 'auth-name-error' : undefined}
              />
              {errors.name ? (
                <p id="auth-name-error" className="field-error" role="alert">
                  {errors.name}
                </p>
              ) : null}
            </div>
          ) : null}

          {formError ? (
            <p className="form-error" role="alert">
              {formError}
            </p>
          ) : null}

          <button type="submit" className="primary-button" disabled={submitting}>
            {mode === 'signin' ? 'Sign in' : 'Sign up'}
          </button>
        </form>

        <button
          type="button"
          className="link-button"
          onClick={() => switchMode(mode === 'signin' ? 'signup' : 'signin')}
        >
          {mode === 'signin' ? 'Need an account? Sign up' : 'Already have an account? Sign in'}
        </button>
      </div>
    </div>
  );
}
