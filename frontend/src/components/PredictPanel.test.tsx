import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { PredictPanel } from './PredictPanel';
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

function mockFetch(handlers: {
  open?: () => Response;
  mine?: () => Response;
  predict?: (body: unknown) => Response;
}) {
  const fetchMock = vi.fn(
    async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (url.includes('/predictions/open')) {
        return handlers.open ? handlers.open() : jsonResponse(200, { innings: 1, over: 2, open: true });
      }
      if (url.includes('/predictions/mine')) {
        return handlers.mine ? handlers.mine() : jsonResponse(200, { predictions: [] });
      }
      if (url.endsWith('/predictions') && method === 'POST') {
        const body = init?.body ? JSON.parse(String(init.body)) : null;
        return handlers.predict
          ? handlers.predict(body)
          : jsonResponse(201, {
              id: 1,
              matchId: 'demo',
              innings: 1,
              over: 2,
              bucket: '6-10',
              points: null,
            });
      }
      throw new Error(`Unexpected fetch: ${method} ${url}`);
    },
  );
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

function renderPanel(overrides: {
  session?: AuthSession | null;
  overKey?: string;
  onUnauthorized?: () => void;
  onSignIn?: () => void;
} = {}) {
  const props = {
    matchId: 'demo',
    session: overrides.session === undefined ? session : overrides.session,
    overKey: overrides.overKey ?? '1:0:0',
    onUnauthorized: overrides.onUnauthorized ?? vi.fn(),
    onSignIn: overrides.onSignIn ?? vi.fn(),
  };
  return { ...render(<PredictPanel {...props} />), props };
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('PredictPanel', () => {
  it('shows the sign-in gate when signed out', () => {
    const fetchMock = mockFetch({});
    renderPanel({ session: null });
    expect(screen.getByText('Sign in to predict')).toBeTruthy();
    expect(screen.queryByRole('radio')).toBeNull();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('shows the open over, saves a prediction and lists scored points', async () => {
    mockFetch({
      mine: () =>
        jsonResponse(200, {
          predictions: [
            { id: 1, matchId: 'demo', innings: 1, over: 0, bucket: '6-10', points: 10 },
            { id: 2, matchId: 'demo', innings: 1, over: 1, bucket: '0-5', points: 0 },
          ],
        }),
      predict: (body) =>
        jsonResponse(201, {
          id: 3,
          matchId: 'demo',
          innings: 1,
          over: 2,
          bucket: (body as { bucket: string }).bucket,
          points: null,
        }),
    });
    renderPanel();

    expect(await screen.findByText('Predict over 3, innings 1')).toBeTruthy();
    const radio = screen.getByRole('radio', { name: '6-10' });
    fireEvent.click(radio);
    expect((radio as HTMLInputElement).checked).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: 'Submit' }));
    expect(await screen.findByText('Prediction saved: 6-10')).toBeTruthy();
    expect(screen.getByText('10 pts')).toBeTruthy();
    expect(screen.getByText('0 pts')).toBeTruthy();
  });

  it('moves the bucket selection with arrow keys', async () => {
    mockFetch({});
    renderPanel();
    await screen.findByText('Predict over 3, innings 1');
    const low = screen.getByRole('radio', { name: '0-5' });
    fireEvent.click(low);
    fireEvent.keyDown(low, { key: 'ArrowRight' });
    expect((screen.getByRole('radio', { name: '6-10' }) as HTMLInputElement).checked).toBe(true);
    fireEvent.keyDown(screen.getByRole('radio', { name: '6-10' }), { key: 'ArrowLeft' });
    expect((low as HTMLInputElement).checked).toBe(true);
  });

  it('shows the locked message when the over has started', async () => {
    mockFetch({
      predict: () => jsonResponse(409, { error: 'over is locked' }),
    });
    renderPanel();
    await screen.findByText('Predict over 3, innings 1');
    fireEvent.click(screen.getByRole('radio', { name: '0-5' }));
    fireEvent.click(screen.getByRole('button', { name: 'Submit' }));
    expect(await screen.findByText('Over is locked')).toBeTruthy();
  });

  it('shows the duplicate message when the fan already predicted', async () => {
    mockFetch({
      predict: () => jsonResponse(409, { error: 'already predicted' }),
    });
    renderPanel();
    await screen.findByText('Predict over 3, innings 1');
    fireEvent.click(screen.getByRole('radio', { name: '11+' }));
    fireEvent.click(screen.getByRole('button', { name: 'Submit' }));
    expect(await screen.findByText('Already predicted this over')).toBeTruthy();
  });

  it('shows an error with retry when the open over cannot load', async () => {
    let calls = 0;
    mockFetch({
      open: () => {
        calls += 1;
        return calls === 1
          ? jsonResponse(500, { error: 'server error' })
          : jsonResponse(200, { innings: 1, over: 4, open: true });
      },
    });
    renderPanel();
    expect(await screen.findByText('Cannot load the next over.')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => expect(screen.getByText('Predict over 5, innings 1')).toBeTruthy());
  });

  it('calls onUnauthorized on a 401 from predictions', async () => {
    const onUnauthorized = vi.fn();
    mockFetch({
      predict: () => jsonResponse(401, { error: 'Unauthorized' }),
    });
    renderPanel({ onUnauthorized });
    await screen.findByText('Predict over 3, innings 1');
    fireEvent.click(screen.getByRole('radio', { name: '0-5' }));
    fireEvent.click(screen.getByRole('button', { name: 'Submit' }));
    await waitFor(() => expect(onUnauthorized).toHaveBeenCalled());
  });
});
