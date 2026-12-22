import { useEffect, useRef, useState } from 'react';

// Minimal page for Phase 3: shows the latest seq arriving over the WebSocket.
// The full UI (scoreboard, feed, predictions, chat, ask) is built in Phase 7.
type Ball = {
  type: string;
  seq: number;
  matchId: string;
  innings: number;
  over: number;
  ballInOver: number;
  batter: string;
  bowler: string;
  runs: number;
  extraRuns: number;
  wicket: boolean;
};

function App() {
  const [status, setStatus] = useState<'connecting' | 'live' | 'reconnecting'>('connecting');
  const [ball, setBall] = useState<Ball | null>(null);
  const lastSeq = useRef(0);

  useEffect(() => {
    let socket: WebSocket | null = null;
    let timer: number | undefined;
    let stopped = false;

    const connect = () => {
      const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
      const query = new URLSearchParams({ matchId: 'demo' });
      if (lastSeq.current > 0) {
        query.set('since', String(lastSeq.current));
      }
      socket = new WebSocket(`${scheme}://${window.location.host}/ws?${query.toString()}`);
      setStatus('connecting');

      socket.onopen = () => setStatus('live');
      socket.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data) as Ball;
          if (data.type === 'ball' && data.seq > lastSeq.current) {
            lastSeq.current = data.seq;
            setBall(data);
          }
        } catch {
          // Ignore messages that are not JSON.
        }
      };
      socket.onclose = () => {
        if (stopped) return;
        setStatus('reconnecting');
        timer = window.setTimeout(connect, 1500);
      };
      socket.onerror = () => socket?.close();
    };

    connect();
    return () => {
      stopped = true;
      window.clearTimeout(timer);
      socket?.close();
    };
  }, []);

  return (
    <main className="app">
      <h1>Krikbuzz Live</h1>
      <p role="status">
        {status === 'live' ? 'Live' : status === 'connecting' ? 'Connecting...' : 'Reconnecting...'}
      </p>
      <p>
        Latest seq: <strong data-testid="latest-seq">{ball ? ball.seq : '-'}</strong>
      </p>
      {ball && (
        <p>
          Innings {ball.innings}, over {ball.over}.{ball.ballInOver}: {ball.batter} vs{' '}
          {ball.bowler}, {ball.runs + ball.extraRuns} run(s)
          {ball.wicket ? ', wicket' : ''}
        </p>
      )}
    </main>
  );
}

export default App;
