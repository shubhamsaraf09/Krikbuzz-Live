import { useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { AuthPanel } from './AuthPanel';
import { clearSession, loadSession, saveSession } from '../lib/auth';

function jsonResponse(status: number, body: unknown): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: () => null },
    json: async () => body,
    text: async () => JSON.stringify(body),
  } as unknown as Response;
}

function Harness() {
  const [open, setOpen] = useState(false);
  const [sessionName, setSessionName] = useState('');
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        Open auth
      </button>
      {sessionName ? <p data-testid="session-name">{sessionName}</p> : null}
      {open ? (
        <AuthPanel
          onClose={() => setOpen(false)}
          onAuthenticated={(session) => {
            setSessionName(session.user.name);
            setOpen(false);
          }}
        />
      ) : null}
    </>
  );
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  window.localStorage.clear();
});

describe('AuthPanel', () => {
  it('labels fields, links errors with aria-describedby and closes on Escape', () => {
    render(<Harness />);
    const trigger = screen.getByRole('button', { name: 'Open auth' });
    trigger.focus();
    fireEvent.click(trigger);

    expect(screen.getByRole('dialog')).toBeTruthy();
    expect(document.activeElement).toBe(screen.getByLabelText('Email'));

    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(screen.getByText('Enter your email.')).toBeTruthy();
    expect(screen.getByLabelText('Email').getAttribute('aria-describedby')).toBe(
      'auth-email-error',
    );
    expect(screen.getByLabelText('Password').getAttribute('aria-describedby')).toBe(
      'auth-password-error',
    );
    expect(screen.getAllByRole('alert').length).toBeGreaterThanOrEqual(2);

    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('traps focus inside the dialog', () => {
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', { name: 'Open auth' }));
    const last = screen.getByRole('button', { name: 'Need an account? Sign up' });
    last.focus();
    fireEvent.keyDown(last, { key: 'Tab' });
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Close' }));
  });

  it('signs up and returns the session', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        jsonResponse(201, {
          token: 'token-9',
          user: { id: 9, email: 'new@test.local', name: 'New Fan', role: 'fan' },
        }),
      ),
    );
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', { name: 'Open auth' }));
    fireEvent.click(screen.getByRole('button', { name: 'Need an account? Sign up' }));
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'new@test.local' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'Password123!' } });
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'New Fan' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign up' }));
    await waitFor(() => expect(screen.getByTestId('session-name').textContent).toBe('New Fan'));
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('requires a sign-up password of 6 to 72 characters', async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse(201, {
        token: 'token-6',
        user: { id: 6, email: 'six@test.local', name: 'Six Fan', role: 'fan' },
      }),
    );
    vi.stubGlobal('fetch', fetchMock);
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', { name: 'Open auth' }));
    fireEvent.click(screen.getByRole('button', { name: 'Need an account? Sign up' }));

    expect(screen.getByText('At least 6 characters')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'six@test.local' } });
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Six Fan' } });

    fireEvent.change(screen.getByLabelText('Password'), { target: { value: '12345' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign up' }));
    expect(screen.getByText('Use at least 6 characters.')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'a'.repeat(73) } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign up' }));
    expect(screen.getByText('Use at most 72 characters.')).toBeTruthy();
    expect(fetchMock).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Password'), { target: { value: '123456' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign up' }));
    await waitFor(() => expect(screen.getByTestId('session-name').textContent).toBe('Six Fan'));
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('handles storage that throws', () => {
    const session = {
      token: 'token-1',
      user: { id: 1, email: 'fan@test.local', name: 'Asha', role: 'fan' },
    };
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    expect(loadSession()).toBeNull();
    vi.restoreAllMocks();

    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('full');
    });
    expect(() => saveSession(session)).not.toThrow();
    vi.restoreAllMocks();

    vi.spyOn(Storage.prototype, 'removeItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    expect(() => clearSession()).not.toThrow();
  });
});
