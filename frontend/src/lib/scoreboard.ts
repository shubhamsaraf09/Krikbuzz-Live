// Pure cricket arithmetic, matching the backend rules:
// - total runs on a ball = runs + extraRuns
// - wides and no-balls are not legal balls
// - an innings ends at 10 wickets or 120 legal balls
// - overs display as "4.3", never "4.6"

export type ExtraType = 'none' | 'wide' | 'noball' | 'bye' | 'legbye' | string;

export type Ball = {
  type?: string;
  seq: number;
  matchId?: string;
  innings: number;
  over: number;
  ballInOver: number;
  batter: string;
  bowler: string;
  runs: number;
  extraType: ExtraType;
  extraRuns: number;
  wicket: boolean;
  wicketKind?: string | null;
  legalBall?: boolean;
  commentary?: string | null;
};

export type InningsScore = {
  innings: number;
  runs: number;
  wickets: number;
  legalBalls: number;
  overs: string;
  runRate: number;
  complete: boolean;
};

export type ChipKind =
  | 'dot'
  | 'run'
  | 'four'
  | 'six'
  | 'wicket'
  | 'wide'
  | 'noball'
  | 'bye'
  | 'legbye';

export type BallChipInfo = {
  label: string;
  kind: ChipKind;
  accessibleLabel: string;
};

export type OverGroup = {
  key: string;
  innings: number;
  over: number;
  balls: Ball[];
};

export const BALLS_PER_OVER = 6;
export const MAX_OVERS = 20;
export const MAX_WICKETS = 10;
export const MAX_LEGAL_BALLS = MAX_OVERS * BALLS_PER_OVER;

function extraTypeOf(ball: Ball): string {
  return String(ball.extraType ?? 'none').toLowerCase();
}

export function totalRuns(ball: Ball): number {
  return Math.max(0, ball.runs ?? 0) + Math.max(0, ball.extraRuns ?? 0);
}

export function isLegalBall(ball: Ball): boolean {
  const extra = extraTypeOf(ball);
  if (extra === 'wide' || extra === 'noball') {
    return false;
  }
  if (typeof ball.legalBall === 'boolean') {
    return ball.legalBall;
  }
  return true;
}

export function formatOvers(legalBalls: number): string {
  const balls = Math.max(0, Math.floor(legalBalls));
  return `${Math.floor(balls / BALLS_PER_OVER)}.${balls % BALLS_PER_OVER}`;
}

export function runRate(runs: number, legalBalls: number): number {
  if (legalBalls <= 0) {
    return 0;
  }
  return Math.round(((runs * 6) / legalBalls) * 100) / 100;
}

/** The highest innings present in the balls, or null when there are none. */
export function currentInnings(balls: Ball[]): number | null {
  if (balls.length === 0) {
    return null;
  }
  let highest = balls[0].innings;
  for (const ball of balls) {
    if (ball.innings > highest) {
      highest = ball.innings;
    }
  }
  return highest;
}

export function computeInnings(balls: Ball[], innings?: number): InningsScore {
  const target = innings ?? currentInnings(balls) ?? 1;
  let runs = 0;
  let wickets = 0;
  let legalBalls = 0;
  for (const ball of balls) {
    if (ball.innings !== target) {
      continue;
    }
    runs += totalRuns(ball);
    if (ball.wicket) {
      wickets += 1;
    }
    if (isLegalBall(ball)) {
      legalBalls += 1;
    }
  }
  return {
    innings: target,
    runs,
    wickets,
    legalBalls,
    overs: formatOvers(legalBalls),
    runRate: runRate(runs, legalBalls),
    complete: wickets >= MAX_WICKETS || legalBalls >= MAX_LEGAL_BALLS,
  };
}

/** Balls in the latest over of the current innings, oldest first. */
export function thisOver(balls: Ball[], innings?: number): Ball[] {
  const target = innings ?? currentInnings(balls);
  if (target === null) {
    return [];
  }
  const inningsBalls = balls.filter((ball) => ball.innings === target);
  if (inningsBalls.length === 0) {
    return [];
  }
  let latestOver = inningsBalls[0].over;
  for (const ball of inningsBalls) {
    if (ball.over > latestOver) {
      latestOver = ball.over;
    }
  }
  return inningsBalls.filter((ball) => ball.over === latestOver);
}

/** Feed groups: newest innings first, newest over first, newest ball first. */
export function groupBallsByOver(balls: Ball[]): OverGroup[] {
  const groups = new Map<string, OverGroup>();
  for (const ball of balls) {
    const key = `${ball.innings}:${ball.over}`;
    let group = groups.get(key);
    if (!group) {
      group = { key, innings: ball.innings, over: ball.over, balls: [] };
      groups.set(key, group);
    }
    group.balls.push(ball);
  }
  const list = Array.from(groups.values());
  for (const group of list) {
    group.balls.sort((a, b) => b.seq - a.seq);
  }
  list.sort((a, b) => b.innings - a.innings || b.over - a.over);
  return list;
}

export function chipFor(ball: Ball): BallChipInfo {
  const extra = extraTypeOf(ball);
  if (ball.wicket) {
    return { label: 'W', kind: 'wicket', accessibleLabel: 'Wicket' };
  }
  if (extra === 'wide') {
    return { label: 'Wd', kind: 'wide', accessibleLabel: 'Wide' };
  }
  if (extra === 'noball') {
    return { label: 'Nb', kind: 'noball', accessibleLabel: 'No ball' };
  }
  if (extra === 'bye') {
    return { label: 'B', kind: 'bye', accessibleLabel: 'Bye' };
  }
  if (extra === 'legbye') {
    return { label: 'Lb', kind: 'legbye', accessibleLabel: 'Leg bye' };
  }
  if (ball.runs <= 0) {
    return { label: 'dot', kind: 'dot', accessibleLabel: 'Dot ball' };
  }
  if (ball.runs === 4) {
    return { label: '4', kind: 'four', accessibleLabel: '4 runs' };
  }
  if (ball.runs === 6) {
    return { label: '6', kind: 'six', accessibleLabel: '6 runs' };
  }
  return {
    label: String(ball.runs),
    kind: 'run',
    accessibleLabel: `${ball.runs} ${ball.runs === 1 ? 'run' : 'runs'}`,
  };
}

export function deliveryText(ball: Ball): string {
  const total = totalRuns(ball);
  const extra = extraTypeOf(ball);
  const runsLabel = total === 1 ? '1 run' : `${total} runs`;
  if (extra === 'wide') {
    return `wide, ${runsLabel}`;
  }
  if (extra === 'noball') {
    return `no ball, ${runsLabel}`;
  }
  if (extra === 'bye') {
    return total === 1 ? 'bye, 1 run' : `byes, ${runsLabel}`;
  }
  if (extra === 'legbye') {
    return total === 1 ? 'leg bye, 1 run' : `leg byes, ${runsLabel}`;
  }
  if (ball.wicket) {
    return total === 0 ? 'wicket, no run' : `wicket, ${runsLabel}`;
  }
  if (total === 0) {
    return 'no run';
  }
  return runsLabel;
}

/**
 * Live-region text for a ball. Only wickets and completed overs return a
 * message; every other ball returns null.
 */
export function announcementForBall(ball: Ball, inningsBalls: Ball[]): string | null {
  const upToBall = inningsBalls.filter(
    (entry) => entry.innings === ball.innings && entry.seq <= ball.seq,
  );
  const score = computeInnings(upToBall, ball.innings);
  if (ball.wicket) {
    return `Wicket. ${score.runs} for ${score.wickets} after ${score.overs} overs`;
  }
  if (
    isLegalBall(ball) &&
    score.legalBalls > 0 &&
    score.legalBalls % BALLS_PER_OVER === 0
  ) {
    return `End of over ${score.legalBalls / BALLS_PER_OVER}. ${score.runs} for ${score.wickets}`;
  }
  return null;
}
