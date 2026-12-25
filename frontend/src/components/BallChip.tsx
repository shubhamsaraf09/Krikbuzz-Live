import type { Ball } from '../lib/scoreboard';
import { chipFor } from '../lib/scoreboard';
import './BallChip.css';

export function BallChip({ ball }: { ball: Ball }) {
  const chip = chipFor(ball);
  if (chip.kind === 'dot') {
    return (
      <span className={`ball-chip ball-chip--${chip.kind}`} aria-label={chip.accessibleLabel}>
        <span className="ball-chip__dot" aria-hidden="true" />
        <span className="sr-only">{chip.accessibleLabel}</span>
      </span>
    );
  }
  return (
    <span className={`ball-chip ball-chip--${chip.kind}`} aria-label={chip.accessibleLabel}>
      <span aria-hidden="true">{chip.label}</span>
    </span>
  );
}
