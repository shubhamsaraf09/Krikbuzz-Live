import type { Ball } from '../lib/scoreboard';
import { deliveryText, groupBallsByOver, totalRuns } from '../lib/scoreboard';
import { BallChip } from './BallChip';
import './BallFeed.css';

type BallFeedProps = {
  balls: Ball[];
  newBallSeq: number | null;
};

export function BallFeed({ balls, newBallSeq }: BallFeedProps) {
  const groups = groupBallsByOver(balls);

  return (
    <section className="ball-feed" aria-label="Ball-by-ball feed">
      <h2 className="section-label">Ball by ball</h2>
      {groups.map((group, index) => {
        const previous = index > 0 ? groups[index - 1] : null;
        const showInnings = !previous || previous.innings !== group.innings;
        const overRuns = group.balls.reduce((sum, ball) => sum + totalRuns(ball), 0);
        return (
          <div className="over-group" key={group.key}>
            {showInnings ? (
              <h3 className="innings-divider">
                <span>Innings {group.innings}</span>
              </h3>
            ) : null}
            <div className="over-heading">
              <span className="over-title">Over {group.over + 1}</span>
              <span className="over-runs num">
                {overRuns} {overRuns === 1 ? 'run' : 'runs'}
              </span>
            </div>
            <ol className="ball-list">
              {group.balls.map((ball) => (
                <li
                  key={ball.seq}
                  className={`ball-row${ball.seq === newBallSeq ? ' ball-row--new' : ''}`}
                >
                  <span className="ball-seq num">#{ball.seq}</span>
                  <BallChip ball={ball} />
                  <div className="ball-body">
                    <p className="ball-line">
                      <span className="ball-over num">
                        {ball.over}.{ball.ballInOver}
                      </span>{' '}
                      <span className="ball-bowler">{ball.bowler}</span> to{' '}
                      <span className="ball-batter">{ball.batter}</span>
                    </p>
                    <p className="ball-detail">
                      {deliveryText(ball)}
                      {ball.wicket && ball.wicketKind ? ` (${ball.wicketKind})` : ''}
                    </p>
                    {ball.commentary ? (
                      <p className="ball-commentary">{ball.commentary}</p>
                    ) : null}
                  </div>
                </li>
              ))}
            </ol>
          </div>
        );
      })}
    </section>
  );
}
