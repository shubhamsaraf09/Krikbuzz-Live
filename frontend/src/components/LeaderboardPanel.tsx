import type { LeaderboardEntry } from '../lib/useMatchSocket';
import './LeaderboardPanel.css';

type LeaderboardPanelProps = {
  entries: LeaderboardEntry[] | null;
  currentUserId?: number | null;
  loading?: boolean;
  error?: string | null;
  onRetry?: () => void;
};

export function LeaderboardPanel({
  entries,
  currentUserId,
  loading,
  error,
  onRetry,
}: LeaderboardPanelProps) {
  const top = (entries ?? []).slice(0, 10);

  return (
    <section className="panel" aria-labelledby="leaderboard-heading">
      <h2 id="leaderboard-heading" className="section-label">
        Leaderboard
      </h2>

      {error && entries === null ? (
        <div className="leaderboard-error">
          <p className="form-error" role="alert">
            {error}
          </p>
          {onRetry ? (
            <button type="button" className="secondary-button" onClick={onRetry}>
              Retry
            </button>
          ) : null}
        </div>
      ) : entries === null || (loading && entries === null) ? (
        <div className="leaderboard-loading" aria-busy="true">
          <span className="sr-only">Loading leaderboard</span>
          <span className="skeleton skeleton--row skeleton--small" aria-hidden="true" />
          <span className="skeleton skeleton--row skeleton--small" aria-hidden="true" />
        </div>
      ) : top.length === 0 ? (
        <p className="muted">No scored predictions yet</p>
      ) : (
        <div className="leaderboard-wrap">
          <table className="leaderboard-table">
            <caption className="sr-only">Top 10 fans by prediction points</caption>
            <thead>
              <tr>
                <th scope="col">Rank</th>
                <th scope="col">Name</th>
                <th scope="col">Points</th>
                <th scope="col">Correct</th>
              </tr>
            </thead>
            <tbody>
              {top.map((entry) => {
                const isMe = currentUserId !== null && currentUserId !== undefined
                  && entry.userId === currentUserId;
                return (
                  <tr
                    key={entry.userId}
                    className={isMe ? 'leaderboard-row--me' : undefined}
                  >
                    <td className="num leaderboard-rank">{entry.rank}</td>
                    <th scope="row" className="leaderboard-name">
                      {entry.name}
                      {isMe ? ' (you)' : ''}
                    </th>
                    <td className="num leaderboard-points">{entry.points}</td>
                    <td className="num leaderboard-correct">{entry.correct}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
