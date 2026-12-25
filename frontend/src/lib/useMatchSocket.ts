import { useCallback, useEffect, useRef, useState } from 'react';
import type { Ball } from './scoreboard';

export const MAX_BALLS = 600;
const BASE_BACKOFF_MS = 1000;
const MAX_BACKOFF_MS = 15000;
const RECOVERY_SETTLE_MS = 300;
const BACK_ONLINE_MS = 3000;
export const WATCHDOG_MS = 12000;

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting' | 'offline';

export type LeaderboardEntry = {
  rank: number;
  userId: number;
  name: string;
  points: number;
  predictions: number;
  correct: number;
};

export type ChatMessage = {
  type: 'chat';
  id?: number;
  matchId?: string;
  userId?: number;
  name?: string;
  text: string;
  createdAt?: string;
};

export type MatchSocketOptions = {
  onLeaderboard?: (leaderboard: LeaderboardEntry[]) => void;
  onChat?: (message: ChatMessage) => void;
};

export type MatchSocketState = {
  balls: Ball[];
  status: ConnectionStatus;
  banner: string | null;
  everConnected: boolean;
  reconnectCount: number;
  retry: () => void;
};

/** Exponential backoff: 1 s doubling to 15 s, plus up to 25 % jitter. */
export function backoffDelay(attempt: number, random: () => number = Math.random): number {
  const safeAttempt = Math.max(0, Math.floor(attempt));
  const base = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * 2 ** safeAttempt);
  const jitter = random() * 0.25 * base;
  return Math.min(MAX_BACKOFF_MS, Math.round(base + jitter));
}

export function buildSocketUrl(matchId: string, since: number): string {
  const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
  const query = new URLSearchParams({ matchId, since: String(Math.max(0, since)) });
  return `${scheme}://${window.location.host}/ws?${query.toString()}`;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

export function useMatchSocket(
  matchId: string,
  options: MatchSocketOptions = {},
): MatchSocketState {
  const [balls, setBalls] = useState<Ball[]>([]);
  const [status, setStatus] = useState<ConnectionStatus>('connecting');
  const [banner, setBanner] = useState<string | null>(null);
  const [everConnected, setEverConnected] = useState(false);
  const [reconnectCount, setReconnectCount] = useState(0);

  const optionsRef = useRef(options);
  optionsRef.current = options;

  const socketRef = useRef<WebSocket | null>(null);
  const ballsRef = useRef<Ball[]>([]);
  const lastSeqRef = useRef(0);
  const commentaryRef = useRef<Map<number, string>>(new Map());
  const attemptRef = useRef(0);
  const reconnectTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const recoverySettleTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const bannerTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const watchdogTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const stoppedRef = useRef(false);
  const hasConnectedRef = useRef(false);
  const isRecoveryRef = useRef(false);
  const recoveringRef = useRef(false);
  const recoveredCountRef = useRef(0);
  const onlineRef = useRef(true);
  const retryRef = useRef<() => void>(() => {});

  useEffect(() => {
    stoppedRef.current = false;
    ballsRef.current = [];
    lastSeqRef.current = 0;
    commentaryRef.current = new Map();
    attemptRef.current = 0;
    hasConnectedRef.current = false;
    isRecoveryRef.current = false;
    recoveringRef.current = false;
    recoveredCountRef.current = 0;
    onlineRef.current = typeof navigator === 'undefined' ? true : navigator.onLine !== false;

    setBalls([]);
    setStatus('connecting');
    setBanner(null);
    setEverConnected(false);
    setReconnectCount(0);

    function clearWatchdog() {
      if (watchdogTimerRef.current !== null) {
        clearTimeout(watchdogTimerRef.current);
        watchdogTimerRef.current = null;
      }
    }

    function armWatchdog(ws: WebSocket) {
      clearWatchdog();
      watchdogTimerRef.current = setTimeout(() => {
        watchdogTimerRef.current = null;
        if (stoppedRef.current || socketRef.current !== ws) {
          return;
        }
        // No message for 12 s on a live socket: drop it and reconnect with last seq.
        handleDisconnect(ws);
        try {
          ws.close();
        } catch {
          // Ignore a close on a stale socket.
        }
      }, WATCHDOG_MS);
    }

    function clearReconnectTimer() {
      if (reconnectTimerRef.current !== null) {
        clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
    }

    function clearRecoveryTimers() {
      if (recoverySettleTimerRef.current !== null) {
        clearTimeout(recoverySettleTimerRef.current);
        recoverySettleTimerRef.current = null;
      }
      if (bannerTimerRef.current !== null) {
        clearTimeout(bannerTimerRef.current);
        bannerTimerRef.current = null;
      }
    }

    function scheduleReconnect() {
      if (stoppedRef.current || reconnectTimerRef.current !== null || !onlineRef.current) {
        return;
      }
      const delay = backoffDelay(attemptRef.current);
      attemptRef.current += 1;
      reconnectTimerRef.current = setTimeout(() => {
        reconnectTimerRef.current = null;
        connect();
      }, delay);
    }

    function scheduleRecoverySummary() {
      if (recoverySettleTimerRef.current !== null) {
        clearTimeout(recoverySettleTimerRef.current);
      }
      recoverySettleTimerRef.current = setTimeout(() => {
        recoverySettleTimerRef.current = null;
        if (stoppedRef.current) {
          return;
        }
        const count = recoveredCountRef.current;
        recoveringRef.current = false;
        setBanner(`Back online. Caught up ${count} ${count === 1 ? 'ball' : 'balls'}`);
        if (bannerTimerRef.current !== null) {
          clearTimeout(bannerTimerRef.current);
        }
        bannerTimerRef.current = setTimeout(() => {
          bannerTimerRef.current = null;
          if (!stoppedRef.current) {
            setBanner(null);
          }
        }, BACK_ONLINE_MS);
      }, RECOVERY_SETTLE_MS);
    }

    function handleDisconnect(ws: WebSocket) {
      if (stoppedRef.current || socketRef.current !== ws) {
        return;
      }
      socketRef.current = null;
      recoveringRef.current = false;
      clearWatchdog();
      clearRecoveryTimers();
      isRecoveryRef.current = hasConnectedRef.current;
      if (!onlineRef.current) {
        setStatus('offline');
        setBanner(`Offline. Showing balls up to #${lastSeqRef.current}`);
        return;
      }
      setStatus('reconnecting');
      setBanner(`Reconnecting. Showing balls up to #${lastSeqRef.current}`);
      scheduleReconnect();
    }

    function attachCommentary(seq: number, text: string) {
      commentaryRef.current.set(seq, text);
      let changed = false;
      const next = ballsRef.current.map((ball) => {
        if (ball.seq === seq && ball.commentary !== text) {
          changed = true;
          return { ...ball, commentary: text };
        }
        return ball;
      });
      if (changed) {
        ballsRef.current = next;
        setBalls(next);
      }
    }

    function handleBall(raw: Ball) {
      const seq = Number(raw?.seq);
      if (!Number.isFinite(seq) || seq <= lastSeqRef.current) {
        return;
      }
      const previousSeq = lastSeqRef.current;
      const gap = previousSeq > 0 && seq > previousSeq + 1;
      const storedCommentary = raw.commentary ?? commentaryRef.current.get(seq) ?? null;
      const ball: Ball = { ...raw, seq, commentary: storedCommentary };

      let next: Ball[];
      if (gap) {
        // A gap after a long outage is normal (retention). Rebuild from replayed balls.
        next = [ball];
        commentaryRef.current = new Map();
        if (storedCommentary !== null) {
          commentaryRef.current.set(seq, storedCommentary);
        }
      } else {
        next = [...ballsRef.current, ball];
      }

      if (next.length > MAX_BALLS) {
        next = next.slice(next.length - MAX_BALLS);
        const oldestSeq = next[0]?.seq ?? seq;
        for (const key of Array.from(commentaryRef.current.keys())) {
          if (key < oldestSeq) {
            commentaryRef.current.delete(key);
          }
        }
      }

      lastSeqRef.current = seq;
      ballsRef.current = next;
      setBalls(next);

      if (recoveringRef.current) {
        recoveredCountRef.current += 1;
        scheduleRecoverySummary();
      }
    }

    function handleMessage(event: MessageEvent) {
      const ws = socketRef.current;
      if (ws) {
        armWatchdog(ws);
      }
      let data: unknown;
      try {
        data = typeof event.data === 'string' ? JSON.parse(event.data) : null;
      } catch {
        return;
      }
      if (!isRecord(data)) {
        return;
      }
      switch (data.type) {
        case 'ball':
          handleBall(data as unknown as Ball);
          break;
        case 'commentary':
          if (typeof data.seq === 'number' && typeof data.text === 'string') {
            attachCommentary(data.seq, data.text);
          }
          break;
        case 'leaderboard':
          if (Array.isArray(data.leaderboard)) {
            optionsRef.current.onLeaderboard?.(data.leaderboard as LeaderboardEntry[]);
          }
          break;
        case 'chat':
          optionsRef.current.onChat?.(data as unknown as ChatMessage);
          break;
        default:
          break;
      }
    }

    function connect() {
      if (stoppedRef.current) {
        return;
      }
      clearReconnectTimer();
      if (!hasConnectedRef.current) {
        setStatus('connecting');
      }
      let ws: WebSocket;
      try {
        ws = new WebSocket(buildSocketUrl(matchId, lastSeqRef.current));
      } catch {
        isRecoveryRef.current = hasConnectedRef.current;
        if (onlineRef.current) {
          setStatus('reconnecting');
          setBanner(`Reconnecting. Showing balls up to #${lastSeqRef.current}`);
          scheduleReconnect();
        } else {
          setStatus('offline');
          setBanner(`Offline. Showing balls up to #${lastSeqRef.current}`);
        }
        return;
      }
      socketRef.current = ws;

      ws.onopen = () => {
        if (stoppedRef.current || socketRef.current !== ws) {
          try {
            ws.close();
          } catch {
            // Ignore a close on a replaced socket.
          }
          return;
        }
        attemptRef.current = 0;
        hasConnectedRef.current = true;
        setEverConnected(true);
        setStatus('live');
        armWatchdog(ws);
        if (isRecoveryRef.current) {
          isRecoveryRef.current = false;
          setReconnectCount((count) => count + 1);
          recoveringRef.current = true;
          recoveredCountRef.current = 0;
          if (bannerTimerRef.current !== null) {
            clearTimeout(bannerTimerRef.current);
            bannerTimerRef.current = null;
          }
          setBanner(null);
          scheduleRecoverySummary();
        } else {
          setBanner(null);
        }
      };
      ws.onmessage = handleMessage;
      ws.onerror = () => {
        if (stoppedRef.current || socketRef.current !== ws) {
          return;
        }
        handleDisconnect(ws);
        try {
          ws.close();
        } catch {
          // Ignore a close on a failed socket.
        }
      };
      ws.onclose = () => {
        handleDisconnect(ws);
      };
    }

    function handleOffline() {
      onlineRef.current = false;
      if (stoppedRef.current) {
        return;
      }
      clearReconnectTimer();
      clearWatchdog();
      const ws = socketRef.current;
      socketRef.current = null;
      if (ws) {
        try {
          ws.close();
        } catch {
          // Ignore a close on a dropped socket.
        }
      }
      setStatus('offline');
      setBanner(`Offline. Showing balls up to #${lastSeqRef.current}`);
    }

    function handleOnline() {
      onlineRef.current = true;
      if (stoppedRef.current || socketRef.current) {
        return;
      }
      clearReconnectTimer();
      attemptRef.current = 0;
      isRecoveryRef.current = hasConnectedRef.current;
      connect();
    }

    retryRef.current = () => {
      if (stoppedRef.current) {
        return;
      }
      clearReconnectTimer();
      clearWatchdog();
      attemptRef.current = 0;
      isRecoveryRef.current = hasConnectedRef.current;
      const existing = socketRef.current;
      if (existing) {
        socketRef.current = null;
        try {
          existing.close();
        } catch {
          // Ignore a close on a replaced socket.
        }
      }
      connect();
    };

    window.addEventListener('offline', handleOffline);
    window.addEventListener('online', handleOnline);
    connect();

    return () => {
      stoppedRef.current = true;
      clearReconnectTimer();
      clearWatchdog();
      clearRecoveryTimers();
      window.removeEventListener('offline', handleOffline);
      window.removeEventListener('online', handleOnline);
      const ws = socketRef.current;
      socketRef.current = null;
      if (ws) {
        try {
          ws.close();
        } catch {
          // Ignore a close on an unmounted socket.
        }
      }
    };
  }, [matchId]);

  const retry = useCallback(() => retryRef.current(), []);

  return { balls, status, banner, everConnected, reconnectCount, retry };
}
