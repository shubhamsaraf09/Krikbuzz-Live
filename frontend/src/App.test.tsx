import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import App from './App';

class FakeWebSocket {
  static instances: FakeWebSocket[] = [];

  url: string;
  readyState = 0;
  onopen: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  onclose: ((event: Event) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;

  constructor(url: string) {
    this.url = url;
    FakeWebSocket.instances.push(this);
  }

  open() {
    this.readyState = 1;
    this.onopen?.(new Event('open'));
  }

  serverClose() {
    this.readyState = 3;
    this.onclose?.(new Event('close'));
  }

  close() {
    this.readyState = 3;
    this.onclose?.(new Event('close'));
  }
}

function jsonResponse(status: number, body: unknown): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: () => null },
    json: async () => body,
    text: async () => JSON.stringify(body),
  } as unknown as Response;
}

const originalWebSocket = globalThis.WebSocket;

beforeEach(() => {
  FakeWebSocket.instances = [];
  globalThis.WebSocket = FakeWebSocket as unknown as typeof WebSocket;
  vi.useFakeTimers();
  vi.spyOn(Math, 'random').mockReturnValue(0);
  window.history.replaceState({}, '', '/');
  window.localStorage.clear();
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL): Promise<Response> => {
      const url = String(input);
      if (url.includes('/scoreboard')) {
        return jsonResponse(200, {
          id: 'demo',
          title: 'Demo Match',
          status: 'live',
          scoreboard: {
            innings: 1,
            runs: 0,
            wickets: 0,
            legalBalls: 0,
            overs: '0.0',
            runRate: 0,
            complete: false,
          },
        });
      }
      if (url.includes('/leaderboard')) {
        return jsonResponse(200, { leaderboard: [] });
      }
      if (url.includes('/chat')) {
        return jsonResponse(200, { messages: [] });
      }
      return jsonResponse(200, {});
    }),
  );
});

afterEach(() => {
  cleanup();
  vi.clearAllTimers();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  globalThis.WebSocket = originalWebSocket;
});

describe('scoreboard refresh', () => {
  it('fetches the scoreboard once after a reconnect and prefers server numbers when they differ', async () => {
    let scoreboardCalls = 0;
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL): Promise<Response> => {
        const url = String(input);
        if (url.includes('/scoreboard')) {
          scoreboardCalls += 1;
          return jsonResponse(200, {
            id: 'demo',
            title: 'Demo Match',
            status: 'live',
            scoreboard: {
              innings: 1,
              runs: scoreboardCalls === 1 ? 0 : 42,
              wickets: scoreboardCalls === 1 ? 0 : 3,
              legalBalls: scoreboardCalls === 1 ? 0 : 18,
              overs: scoreboardCalls === 1 ? '0.0' : '3.0',
              runRate: scoreboardCalls === 1 ? 0 : 14,
              complete: false,
            },
          });
        }
        if (url.includes('/leaderboard')) {
          return jsonResponse(200, { leaderboard: [] });
        }
        if (url.includes('/chat')) {
          return jsonResponse(200, { messages: [] });
        }
        return jsonResponse(200, {});
      }),
    );

    await act(async () => {
      render(<App />);
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(scoreboardCalls).toBe(1);

    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.serverClose();
    });
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    const second = FakeWebSocket.instances[1];
    await act(async () => {
      second.open();
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(scoreboardCalls).toBe(2);
    expect(screen.getByRole('group', { name: /Score 42 for 3 after 3\.0 overs/ })).toBeTruthy();
  });
});

describe('auth focus', () => {
  it('moves focus to the Sign out button after sign-in', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL): Promise<Response> => {
        const url = String(input);
        if (url.includes('/api/auth/login')) {
          return jsonResponse(200, {
            token: 'token-1',
            user: { id: 1, email: 'fan@test.local', name: 'Asha', role: 'fan' },
          });
        }
        if (url.includes('/scoreboard')) {
          return jsonResponse(200, {
            id: 'demo',
            title: 'Demo Match',
            status: 'live',
            scoreboard: {
              innings: 1,
              runs: 0,
              wickets: 0,
              legalBalls: 0,
              overs: '0.0',
              runRate: 0,
              complete: false,
            },
          });
        }
        if (url.includes('/leaderboard')) {
          return jsonResponse(200, { leaderboard: [] });
        }
        if (url.includes('/chat')) {
          return jsonResponse(200, { messages: [] });
        }
        return jsonResponse(200, {});
      }),
    );

    await act(async () => {
      render(<App />);
      await Promise.resolve();
      await Promise.resolve();
    });
    const header = screen.getByRole('banner');
    fireEvent.click(within(header).getByRole('button', { name: 'Sign in' }));
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'fan@test.local' } });
    fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'password123' } });
    const dialog = screen.getByRole('dialog');
    await act(async () => {
      fireEvent.click(within(dialog).getByRole('button', { name: 'Sign in' }));
      await Promise.resolve();
      await Promise.resolve();
    });

    const signOut = screen.getByRole('button', { name: 'Sign out' });
    expect(document.activeElement).toBe(signOut);
  });
});

describe('connection banner', () => {
  it('appears on socket close and clears after reconnect', async () => {
    await act(async () => {
      render(<App />);
      await Promise.resolve();
    });
    const first = FakeWebSocket.instances[0];
    expect(first).toBeTruthy();

    act(() => {
      first.open();
    });
    expect(screen.queryByRole('status')).toBeNull();

    act(() => {
      first.serverClose();
    });
    expect(screen.getByRole('status').textContent).toBe('Reconnecting. Showing balls up to #0');

    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(FakeWebSocket.instances).toHaveLength(2);
    const second = FakeWebSocket.instances[1];
    expect(new URL(second.url).searchParams.get('since')).toBe('0');

    act(() => {
      second.open();
    });
    expect(screen.queryByRole('status')).toBeNull();

    act(() => {
      vi.advanceTimersByTime(300);
    });
    expect(screen.getByRole('status').textContent).toBe('Back online. Caught up 0 balls');

    act(() => {
      vi.advanceTimersByTime(3000);
    });
    expect(screen.queryByRole('status')).toBeNull();
  });
});
