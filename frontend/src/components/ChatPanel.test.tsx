import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ChatPanel } from './ChatPanel';
import { mergeChatMessages } from '../lib/chat';
import type { AuthSession } from '../lib/auth';

function jsonResponse(
  status: number,
  body: unknown,
  headers: Record<string, string> = {},
): Response {
  const lower = Object.fromEntries(
    Object.entries(headers).map(([key, value]) => [key.toLowerCase(), value]),
  );
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: { get: (name: string) => lower[name.toLowerCase()] ?? null },
    json: async () => body,
    text: async () => JSON.stringify(body),
  } as unknown as Response;
}

const session: AuthSession = {
  token: 'token-1',
  user: { id: 7, email: 'fan@test.local', name: 'Asha', role: 'fan' },
};

function renderPanel(response: () => Promise<Response>) {
  const fetchMock = vi.fn(async (): Promise<Response> => response());
  vi.stubGlobal('fetch', fetchMock);
  const props = {
    matchId: 'demo',
    session,
    messages: [],
    historyLoading: false,
    historyError: null,
    onRetryHistory: vi.fn(),
    onUnauthorized: vi.fn(),
    onSignIn: vi.fn(),
    onMessageSent: vi.fn(),
  };
  return { ...render(<ChatPanel {...props} />), fetchMock, props };
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('ChatPanel', () => {
  it('shows the 429 countdown and disables Send', async () => {
    const { fetchMock } = renderPanel(async () =>
      jsonResponse(429, { error: 'rate limit exceeded' }, { 'Retry-After': '5' }),
    );
    fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'Good over' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByText('Slow down. Try again in 5s')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Send' }) as HTMLButtonElement).disabled).toBe(true);
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/matches/demo/chat',
      expect.objectContaining({ method: 'POST' }),
    );
  });

  it('shows the moderation message on 422', async () => {
    renderPanel(async () =>
      jsonResponse(422, { error: 'message blocked by moderation' }),
    );
    fireEvent.change(screen.getByLabelText('Message'), { target: { value: 'bad text' } });
    fireEvent.click(screen.getByRole('button', { name: 'Send' }));
    expect(await screen.findByText('Message blocked by moderation')).toBeTruthy();
  });

  it('uses a polite log region and marks own messages', () => {
    const props = {
      matchId: 'demo',
      session,
      messages: [
        {
          id: 1,
          matchId: 'demo',
          userId: 7,
          name: 'Asha',
          text: 'Good over',
          createdAt: '2026-12-25T15:20:00',
        },
        {
          id: 2,
          matchId: 'demo',
          userId: 9,
          name: 'Ben',
          text: 'Well bowled',
          createdAt: '2026-12-25T15:21:00',
        },
      ],
      historyLoading: false,
      historyError: null,
      onRetryHistory: vi.fn(),
      onUnauthorized: vi.fn(),
      onSignIn: vi.fn(),
      onMessageSent: vi.fn(),
    };
    render(<ChatPanel {...props} />);
    const log = screen.getByRole('log');
    expect(log.getAttribute('aria-live')).toBe('polite');
    const own = screen.getByText('Good over').closest('li');
    expect(own?.className).toContain('chat-item--own');
    expect(screen.getByText('You')).toBeTruthy();
    expect(screen.getByText('15:20')).toBeTruthy();
  });

  it('shows the sign-in prompt when signed out', () => {
    const props = {
      matchId: 'demo',
      session: null,
      messages: [],
      historyLoading: false,
      historyError: null,
      onRetryHistory: vi.fn(),
      onUnauthorized: vi.fn(),
      onSignIn: vi.fn(),
      onMessageSent: vi.fn(),
    };
    render(<ChatPanel {...props} />);
    expect(screen.getByText('Sign in to chat')).toBeTruthy();
    expect(screen.queryByLabelText('Message')).toBeNull();
  });

  it('dedupes chat messages by id and orders them oldest first', () => {
    const merged = mergeChatMessages(
      [
        { id: 2, name: 'Ben', text: 'second' },
        { id: 1, name: 'Asha', text: 'first' },
      ],
      [
        { id: 2, name: 'Ben', text: 'second' },
        { id: 3, name: 'Cara', text: 'third' },
        { id: 1, name: 'Asha', text: 'first' },
      ],
    );
    expect(merged.map((message) => message.id)).toEqual([1, 2, 3]);
    expect(merged).toHaveLength(3);
  });
});
