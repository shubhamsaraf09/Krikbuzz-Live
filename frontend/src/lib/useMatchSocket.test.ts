import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, renderHook } from '@testing-library/react';
import {
  backoffDelay,
  buildSocketUrl,
  MAX_BALLS,
  useMatchSocket,
  WATCHDOG_MS,
} from './useMatchSocket';
import type { Ball } from './scoreboard';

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

  send(payload: unknown) {
    this.onmessage?.({ data: JSON.stringify(payload) } as MessageEvent);
  }

  fail() {
    this.readyState = 3;
    this.onerror?.(new Event('error'));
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

function ball(seq: number, overrides: Partial<Ball> = {}): Ball {
  return {
    type: 'ball',
    seq,
    matchId: 'demo',
    innings: 1,
    over: 0,
    ballInOver: 1,
    batter: 'A. Batter',
    bowler: 'B. Bowler',
    runs: 0,
    extraType: 'none',
    extraRuns: 0,
    wicket: false,
    wicketKind: null,
    legalBall: true,
    ...overrides,
  };
}

const originalWebSocket = globalThis.WebSocket;

beforeEach(() => {
  FakeWebSocket.instances = [];
  globalThis.WebSocket = FakeWebSocket as unknown as typeof WebSocket;
  vi.useFakeTimers();
  vi.spyOn(Math, 'random').mockReturnValue(0);
});

afterEach(() => {
  cleanup();
  vi.clearAllTimers();
  vi.useRealTimers();
  vi.restoreAllMocks();
  globalThis.WebSocket = originalWebSocket;
});

describe('useMatchSocket', () => {
  it('connects to /ws with matchId and since=0 first', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    expect(FakeWebSocket.instances).toHaveLength(1);
    const url = new URL(FakeWebSocket.instances[0].url);
    expect(url.pathname).toBe('/ws');
    expect(url.searchParams.get('matchId')).toBe('demo');
    expect(url.searchParams.get('since')).toBe('0');
    expect(result.current.status).toBe('connecting');
    expect(result.current.balls).toEqual([]);

    act(() => {
      FakeWebSocket.instances[0].open();
    });
    expect(result.current.status).toBe('live');
    expect(result.current.everConnected).toBe(true);
  });

  it('dedupes by seq and ignores seq <= last', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const ws = FakeWebSocket.instances[0];
    act(() => {
      ws.open();
      ws.send(ball(2));
      ws.send(ball(1));
      ws.send(ball(2));
      ws.send(ball(3));
      ws.send(ball(3));
    });
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([2, 3]);
  });

  it('keeps balls ordered by arrival seq', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const ws = FakeWebSocket.instances[0];
    act(() => {
      ws.open();
      for (const seq of [1, 2, 3, 4, 5]) {
        ws.send(ball(seq));
      }
    });
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([1, 2, 3, 4, 5]);
  });

  it('attaches commentary to the matching ball, including when it arrives first', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const ws = FakeWebSocket.instances[0];
    act(() => {
      ws.open();
      ws.send(ball(1));
      ws.send({ type: 'commentary', seq: 1, text: 'Four through cover.' });
      ws.send({ type: 'commentary', seq: 2, text: 'Single to midwicket.' });
      ws.send(ball(2));
    });
    expect(result.current.balls[0].commentary).toBe('Four through cover.');
    expect(result.current.balls[1].commentary).toBe('Single to midwicket.');
  });

  it('exposes leaderboard and chat messages through callbacks', () => {
    const onLeaderboard = vi.fn();
    const onChat = vi.fn();
    renderHook(() => useMatchSocket('demo', { onLeaderboard, onChat }));
    const ws = FakeWebSocket.instances[0];
    const entries = [
      { rank: 1, userId: 7, name: 'Asha', points: 10, predictions: 1, correct: 1 },
    ];
    const chat = {
      type: 'chat',
      id: 1,
      matchId: 'demo',
      userId: 7,
      name: 'Asha',
      text: 'Good over.',
      createdAt: '2026-01-01T00:00:00',
    };
    act(() => {
      ws.open();
      ws.send({ type: 'leaderboard', leaderboard: entries });
      ws.send(chat);
    });
    expect(onLeaderboard).toHaveBeenCalledWith(entries);
    expect(onChat).toHaveBeenCalledWith(chat);
  });

  it('caps the in-memory list to the latest 600 balls', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const ws = FakeWebSocket.instances[0];
    act(() => {
      ws.open();
      for (let seq = 1; seq <= MAX_BALLS + 5; seq += 1) {
        ws.send(ball(seq));
      }
    });
    expect(result.current.balls).toHaveLength(MAX_BALLS);
    expect(result.current.balls[0].seq).toBe(6);
    expect(result.current.balls[MAX_BALLS - 1].seq).toBe(MAX_BALLS + 5);
  });

  it('reconnects with the last seq and shows the reconnecting and recovery banners', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.send(ball(1));
      first.send(ball(2));
      first.send(ball(3));
    });

    act(() => {
      first.serverClose();
    });
    expect(result.current.status).toBe('reconnecting');
    expect(result.current.banner).toBe('Reconnecting. Showing balls up to #3');
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([1, 2, 3]);

    act(() => {
      vi.advanceTimersByTime(999);
    });
    expect(FakeWebSocket.instances).toHaveLength(1);

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(FakeWebSocket.instances).toHaveLength(2);
    const second = FakeWebSocket.instances[1];
    const url = new URL(second.url);
    expect(url.searchParams.get('since')).toBe('3');

    act(() => {
      second.open();
      second.send(ball(4));
      second.send(ball(5));
    });
    expect(result.current.status).toBe('live');
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([1, 2, 3, 4, 5]);

    act(() => {
      vi.advanceTimersByTime(300);
    });
    expect(result.current.banner).toBe('Back online. Caught up 2 balls');

    act(() => {
      vi.advanceTimersByTime(3000);
    });
    expect(result.current.banner).toBeNull();
  });

  it('closes a silent live socket after 12 s and reconnects with the last seq', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.send(ball(1));
      first.send(ball(2));
    });
    expect(result.current.status).toBe('live');

    act(() => {
      vi.advanceTimersByTime(WATCHDOG_MS - 1);
    });
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(result.current.status).toBe('live');

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(first.readyState).toBe(3);
    expect(result.current.status).toBe('reconnecting');
    expect(result.current.banner).toBe('Reconnecting. Showing balls up to #2');

    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(new URL(FakeWebSocket.instances[1].url).searchParams.get('since')).toBe('2');
  });

  it('resets the watchdog when messages keep arriving', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
    });
    for (let i = 0; i < 3; i += 1) {
      act(() => {
        vi.advanceTimersByTime(WATCHDOG_MS - 1000);
        first.send(ball(i + 1));
      });
    }
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(result.current.status).toBe('live');
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([1, 2, 3]);
  });

  it('uses exponential backoff with jitter between failed reconnects', () => {
    expect(backoffDelay(0, () => 0)).toBe(1000);
    expect(backoffDelay(1, () => 0)).toBe(2000);
    expect(backoffDelay(2, () => 0)).toBe(4000);
    expect(backoffDelay(3, () => 0)).toBe(8000);
    expect(backoffDelay(4, () => 0)).toBe(15000);
    expect(backoffDelay(10, () => 0)).toBe(15000);
    expect(backoffDelay(0, () => 1)).toBe(1250);
    expect(backoffDelay(4, () => 1)).toBe(15000);

    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.serverClose();
    });
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(FakeWebSocket.instances).toHaveLength(2);

    // Second attempt fails before opening: next delay is 2 s.
    act(() => {
      FakeWebSocket.instances[1].fail();
    });
    expect(result.current.status).toBe('reconnecting');
    act(() => {
      vi.advanceTimersByTime(1999);
    });
    expect(FakeWebSocket.instances).toHaveLength(2);
    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(FakeWebSocket.instances).toHaveLength(3);

    // Third attempt: next delay is 4 s.
    act(() => {
      FakeWebSocket.instances[2].serverClose();
      vi.advanceTimersByTime(3999);
    });
    expect(FakeWebSocket.instances).toHaveLength(3);
    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(FakeWebSocket.instances).toHaveLength(4);
  });

  it('resets the innings view from replayed balls when retention leaves a gap', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.send(ball(1));
      first.send(ball(2));
      first.serverClose();
    });
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    const second = FakeWebSocket.instances[1];
    expect(new URL(second.url).searchParams.get('since')).toBe('2');

    act(() => {
      second.open();
      // Retention dropped 3..499. This is normal and must not be an error.
      second.send(ball(500, { runs: 4 }));
      second.send(ball(501, { runs: 1 }));
    });
    expect(result.current.status).toBe('live');
    expect(result.current.balls.map((entry) => entry.seq)).toEqual([500, 501]);
    expect(result.current.balls[0].runs).toBe(4);
    expect(result.current.banner).toBeNull();
  });

  it('tracks offline and online events', () => {
    const { result } = renderHook(() => useMatchSocket('demo'));
    const first = FakeWebSocket.instances[0];
    act(() => {
      first.open();
      first.send(ball(1));
    });

    act(() => {
      window.dispatchEvent(new Event('offline'));
    });
    expect(result.current.status).toBe('offline');
    expect(result.current.banner).toBe('Offline. Showing balls up to #1');

    act(() => {
      window.dispatchEvent(new Event('online'));
    });
    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(new URL(FakeWebSocket.instances[1].url).searchParams.get('since')).toBe('1');
  });

  it('builds a ws or wss url from window.location', () => {
    const url = buildSocketUrl('match 1', 42);
    expect(url.startsWith('ws://')).toBe(true);
    expect(url).toContain('/ws?matchId=match+1&since=42');
  });
});
