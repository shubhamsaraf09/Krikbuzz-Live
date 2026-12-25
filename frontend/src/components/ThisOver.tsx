import type { Ball } from '../lib/scoreboard';
import { BallChip } from './BallChip';
import './ThisOver.css';

export function ThisOver({ balls }: { balls: Ball[] }) {
  return (
    <section className="this-over" aria-label="This over">
      <h2 className="section-label">This over</h2>
      {balls.length === 0 ? (
        <p className="this-over__empty">No deliveries in this over yet</p>
      ) : (
        <ol className="this-over__list">
          {balls.map((ball) => (
            <li key={ball.seq}>
              <BallChip ball={ball} />
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
