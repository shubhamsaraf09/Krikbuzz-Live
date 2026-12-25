import type { RefObject } from 'react';
import type { ConnectionStatus } from '../lib/useMatchSocket';
import type { InningsScore } from '../lib/scoreboard';
import './ScoreHeader.css';

type ScoreHeaderProps = {
  matchTitle: string;
  status: ConnectionStatus;
  score: InningsScore | null;
  userName?: string | null;
  onSignIn?: () => void;
  onSignOut?: () => void;
  signOutButtonRef?: RefObject<HTMLButtonElement | null>;
};

function statusText(status: ConnectionStatus): string {
  switch (status) {
    case 'live':
      return 'Live';
    case 'connecting':
      return 'Connecting';
    case 'reconnecting':
      return 'Reconnecting';
    case 'offline':
      return 'Offline';
  }
}

export function ScoreHeader({
  matchTitle,
  status,
  score,
  userName,
  onSignIn,
  onSignOut,
  signOutButtonRef,
}: ScoreHeaderProps) {
  return (
    <header className="score-header" aria-label="Match score">
      <div className="score-header__top">
        <span
          className={`live-dot${status === 'live' ? ' live-dot--on' : ''}`}
          aria-hidden="true"
        />
        <span className="status-text">{statusText(status)}</span>
        <h1 className="match-title">{matchTitle}</h1>
        {score ? <span className="innings-label">Innings {score.innings}</span> : null}
        <div className="account-controls">
          {userName ? (
            <>
              <span className="account-name" title={userName}>
                {userName}
              </span>
              <button
                ref={signOutButtonRef}
                type="button"
                className="header-button"
                onClick={onSignOut}
              >
                Sign out
              </button>
            </>
          ) : (
            <button type="button" className="header-button" onClick={onSignIn}>
              Sign in
            </button>
          )}
        </div>
      </div>

      {score ? (
        <div className="score-header__main">
          <div
            className="score-block"
            role="group"
            aria-label={`Score ${score.runs} for ${score.wickets} after ${score.overs} overs`}
          >
            <span
              key={`${score.runs}-${score.wickets}-${score.legalBalls}`}
              className="score-value"
              aria-hidden="true"
            >
              {score.runs}
              <span className="score-sep">/</span>
              {score.wickets}
            </span>
          </div>
          <dl className="score-meta">
            <div className="score-meta__item">
              <dt>Overs</dt>
              <dd className="num">{score.overs}</dd>
            </div>
            <div className="score-meta__item">
              <dt>Run rate</dt>
              <dd className="num">{score.runRate.toFixed(2)}</dd>
            </div>
          </dl>
        </div>
      ) : (
        <div className="score-header__main" aria-hidden="true">
          <span className="skeleton skeleton--score" />
          <span className="skeleton skeleton--meta" />
        </div>
      )}
    </header>
  );
}
