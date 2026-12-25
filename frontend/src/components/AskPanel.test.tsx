import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { AskPanel } from './AskPanel';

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

function renderPanel(fetchImpl: () => Promise<Response>) {
  const fetchMock = vi.fn(async () => fetchImpl());
  vi.stubGlobal('fetch', fetchMock);
  const onUnauthorized = vi.fn();
  render(<AskPanel matchId="demo" session={null} onUnauthorized={onUnauthorized} />);
  return { fetchMock, onUnauthorized };
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('AskPanel', () => {
  it('shows quick chips and a pending skeleton before the answer', async () => {
    let resolveFetch: (response: Response) => void = () => {};
    const pendingResponse = new Promise<Response>((resolve) => {
      resolveFetch = resolve;
    });
    const { fetchMock } = renderPanel(() => pendingResponse);

    for (const label of ['Top scorer', 'Current score', 'Run rate', 'Wickets', 'Last ball']) {
      expect(screen.getByRole('button', { name: label })).toBeTruthy();
    }

    fireEvent.change(screen.getByLabelText('Ask the match'), {
      target: { value: 'What is the current score?' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Ask' }));

    expect(screen.getByTestId('ask-pending')).toBeTruthy();
    expect(screen.queryByTestId('ask-answer')).toBeNull();
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/matches/demo/ask',
      expect.objectContaining({ method: 'POST' }),
    );

    resolveFetch(jsonResponse(200, { answer: 'Current score is 42/3 after 6.2 overs.' }));
    expect(await screen.findByText('Current score is 42/3 after 6.2 overs.')).toBeTruthy();
    expect(screen.getByTestId('ask-answer')).toBeTruthy();
    expect(screen.getByText('from recorded deliveries')).toBeTruthy();
    expect(screen.queryByTestId('ask-pending')).toBeNull();
  });

  it('shows an error with retry on a network failure', async () => {
    renderPanel(async () => {
      throw new TypeError('network down');
    });
    fireEvent.change(screen.getByLabelText('Ask the match'), {
      target: { value: 'What is the run rate?' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Ask' }));
    expect(await screen.findByText('Network error. Try again.')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Retry' })).toBeTruthy();
  });

  it('shows the 429 message with the retry window', async () => {
    renderPanel(async () =>
      jsonResponse(429, { error: 'rate limit exceeded' }, { 'Retry-After': '12' }),
    );
    fireEvent.click(screen.getByRole('button', { name: 'Current score' }));
    expect(await screen.findByText('Too many questions. Try again in 12s')).toBeTruthy();
    await waitFor(() =>
      expect((screen.getByRole('button', { name: 'Ask' }) as HTMLButtonElement).disabled).toBe(true),
    );
  });

  it('shows refusal text as a normal answer', async () => {
    renderPanel(async () =>
      jsonResponse(200, {
        answer: "I can only answer from this match's recorded deliveries, so I can't answer that.",
      }),
    );
    fireEvent.change(screen.getByLabelText('Ask the match'), {
      target: { value: 'Who will win the World Cup?' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Ask' }));
    expect(
      await screen.findByText(
        "I can only answer from this match's recorded deliveries, so I can't answer that.",
      ),
    ).toBeTruthy();
    expect(screen.getByText('from recorded deliveries')).toBeTruthy();
  });

  it('hides the mic button when the browser has no speech API', () => {
    renderPanel(async () => jsonResponse(200, { answer: '' }));
    expect(screen.queryByRole('button', { name: 'Ask by voice' })).toBeNull();
  });
});
