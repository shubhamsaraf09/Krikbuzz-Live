import { describe, expect, it } from 'vitest';
import type { Ball } from './scoreboard';
import {
  announcementForBall,
  chipFor,
  computeInnings,
  currentInnings,
  deliveryText,
  formatOvers,
  groupBallsByOver,
  isLegalBall,
  runRate,
  thisOver,
  totalRuns,
} from './scoreboard';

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

describe('scoreboard maths', () => {
  it('derives runs, wickets, legal balls, overs and run rate like the backend', () => {
    const balls: Ball[] = [
      ball(1, { runs: 1 }),
      ball(2, { runs: 4 }),
      ball(3, { runs: 0, extraType: 'wide', extraRuns: 1, legalBall: false }),
      ball(4, { runs: 0, extraType: 'noball', extraRuns: 1, legalBall: false }),
      ball(5, { runs: 0, extraType: 'bye', extraRuns: 1, legalBall: true }),
      ball(6, { runs: 0, wicket: true, wicketKind: 'bowled' }),
    ];

    const score = computeInnings(balls);

    expect(score.innings).toBe(1);
    expect(score.runs).toBe(8);
    expect(score.wickets).toBe(1);
    expect(score.legalBalls).toBe(4);
    expect(score.overs).toBe('0.4');
    expect(score.runRate).toBe(12);
    expect(score.complete).toBe(false);
  });

  it('does not count wides or no-balls as legal balls', () => {
    expect(isLegalBall(ball(1, { extraType: 'wide', legalBall: false }))).toBe(false);
    expect(isLegalBall(ball(2, { extraType: 'noball', legalBall: false }))).toBe(false);
    expect(isLegalBall(ball(3, { extraType: 'wide', legalBall: true }))).toBe(false);
    expect(isLegalBall(ball(4, { extraType: 'bye' }))).toBe(true);
    expect(isLegalBall(ball(5, { extraType: 'legbye' }))).toBe(true);

    const balls: Ball[] = [
      ball(1),
      ball(2),
      ball(3),
      ball(4),
      ball(5),
      ball(6, { extraType: 'wide', extraRuns: 1, legalBall: false }),
      ball(7, { extraType: 'noball', extraRuns: 1, legalBall: false }),
    ];
    const score = computeInnings(balls);
    expect(score.legalBalls).toBe(5);
    expect(score.overs).toBe('0.5');
    expect(score.runs).toBe(2);
  });

  it('formats overs with legal balls only and never shows .6', () => {
    expect(formatOvers(0)).toBe('0.0');
    expect(formatOvers(3)).toBe('0.3');
    expect(formatOvers(5)).toBe('0.5');
    expect(formatOvers(6)).toBe('1.0');
    expect(formatOvers(27)).toBe('4.3');
    expect(formatOvers(28)).toBe('4.4');
    expect(formatOvers(35)).toBe('5.5');
    expect(formatOvers(36)).toBe('6.0');
  });

  it('computes run rate and returns 0 when there are no legal balls', () => {
    expect(runRate(0, 0)).toBe(0);
    expect(runRate(10, 0)).toBe(0);
    expect(runRate(76, 60)).toBe(7.6);
    expect(runRate(100, 66)).toBe(9.09);
  });

  it('adds runs and extra runs together', () => {
    expect(totalRuns(ball(1, { runs: 2, extraRuns: 1 }))).toBe(3);
    expect(totalRuns(ball(2, { runs: 0, extraRuns: 4, extraType: 'bye' }))).toBe(4);
  });

  it('ends the innings at 10 wickets or 120 legal balls', () => {
    const tenWickets: Ball[] = Array.from({ length: 10 }, (_, index) =>
      ball(index + 1, { wicket: true, wicketKind: 'bowled' }),
    );
    expect(computeInnings(tenWickets).complete).toBe(true);

    const nineWickets: Ball[] = Array.from({ length: 9 }, (_, index) =>
      ball(index + 1, { wicket: true, wicketKind: 'bowled' }),
    );
    expect(computeInnings(nineWickets).complete).toBe(false);

    const fullOvers: Ball[] = Array.from({ length: 120 }, (_, index) =>
      ball(index + 1, { over: Math.floor(index / 6), ballInOver: (index % 6) + 1 }),
    );
    const complete = computeInnings(fullOvers);
    expect(complete.complete).toBe(true);
    expect(complete.overs).toBe('20.0');

    const almostFull: Ball[] = fullOvers.slice(0, 119);
    const notComplete = computeInnings(almostFull);
    expect(notComplete.complete).toBe(false);
    expect(notComplete.overs).toBe('19.5');
  });

  it('uses only the current innings for the scoreboard', () => {
    const balls: Ball[] = [
      ball(1, { innings: 1, runs: 4 }),
      ball(2, { innings: 1, runs: 6, wicket: true, wicketKind: 'caught' }),
      ball(3, { innings: 2, runs: 1 }),
      ball(4, { innings: 2, runs: 2 }),
    ];
    expect(currentInnings(balls)).toBe(2);
    expect(currentInnings([])).toBeNull();

    const score = computeInnings(balls);
    expect(score.innings).toBe(2);
    expect(score.runs).toBe(3);
    expect(score.wickets).toBe(0);
    expect(score.legalBalls).toBe(2);
    expect(score.overs).toBe('0.2');

    expect(computeInnings(balls, 1).runs).toBe(10);
  });

  it('builds the this-over strip from the latest over of the current innings', () => {
    const balls: Ball[] = [
      ball(1, { innings: 1, over: 0, runs: 1 }),
      ball(2, { innings: 1, over: 0, runs: 2 }),
      ball(3, { innings: 1, over: 1, runs: 4 }),
      ball(4, { innings: 2, over: 0, runs: 1 }),
      ball(5, { innings: 2, over: 0, runs: 0 }),
    ];
    expect(thisOver(balls).map((entry) => entry.seq)).toEqual([4, 5]);
    expect(thisOver(balls, 1).map((entry) => entry.seq)).toEqual([3]);
    expect(thisOver([])).toEqual([]);
  });

  it('groups the feed by over newest first, with newest balls first inside an over', () => {
    const balls: Ball[] = [
      ball(1, { innings: 1, over: 0 }),
      ball(2, { innings: 1, over: 0 }),
      ball(3, { innings: 1, over: 1 }),
      ball(4, { innings: 2, over: 0 }),
      ball(5, { innings: 2, over: 0 }),
      ball(6, { innings: 2, over: 1 }),
    ];
    const groups = groupBallsByOver(balls);
    expect(groups.map((group) => group.key)).toEqual(['2:1', '2:0', '1:1', '1:0']);
    expect(groups.find((group) => group.key === '2:0')?.balls.map((entry) => entry.seq))
      .toEqual([5, 4]);
    expect(groups.find((group) => group.key === '1:0')?.balls.map((entry) => entry.seq))
      .toEqual([2, 1]);
  });
});

describe('ball chips and copy', () => {
  it('gives every chip a text label and kind', () => {
    expect(chipFor(ball(1, { runs: 0 }))).toMatchObject({ kind: 'dot' });
    expect(chipFor(ball(2, { runs: 1 }))).toMatchObject({ label: '1', kind: 'run' });
    expect(chipFor(ball(3, { runs: 2 }))).toMatchObject({ label: '2', kind: 'run' });
    expect(chipFor(ball(4, { runs: 3 }))).toMatchObject({ label: '3', kind: 'run' });
    expect(chipFor(ball(5, { runs: 4 }))).toMatchObject({ label: '4', kind: 'four' });
    expect(chipFor(ball(6, { runs: 6 }))).toMatchObject({ label: '6', kind: 'six' });
    expect(chipFor(ball(7, { wicket: true }))).toMatchObject({ label: 'W', kind: 'wicket' });
    expect(chipFor(ball(8, { extraType: 'wide', extraRuns: 1 })))
      .toMatchObject({ label: 'Wd', kind: 'wide' });
    expect(chipFor(ball(9, { extraType: 'noball', extraRuns: 1 })))
      .toMatchObject({ label: 'Nb', kind: 'noball' });
    expect(chipFor(ball(10, { extraType: 'bye', extraRuns: 1 })))
      .toMatchObject({ label: 'B', kind: 'bye' });
    expect(chipFor(ball(11, { extraType: 'legbye', extraRuns: 1 })))
      .toMatchObject({ label: 'Lb', kind: 'legbye' });
  });

  it('describes a delivery in short factual text', () => {
    expect(deliveryText(ball(1, { runs: 0 }))).toBe('no run');
    expect(deliveryText(ball(2, { runs: 4 }))).toBe('4 runs');
    expect(deliveryText(ball(3, { runs: 1 }))).toBe('1 run');
    expect(deliveryText(ball(4, { extraType: 'wide', extraRuns: 1 })))
      .toBe('wide, 1 run');
    expect(deliveryText(ball(5, { extraType: 'noball', extraRuns: 1 })))
      .toBe('no ball, 1 run');
    expect(deliveryText(ball(6, { extraType: 'bye', extraRuns: 2 }))).toBe('byes, 2 runs');
    expect(deliveryText(ball(7, { extraType: 'legbye', extraRuns: 2 })))
      .toBe('leg byes, 2 runs');
    expect(deliveryText(ball(8, { wicket: true }))).toBe('wicket, no run');
  });
});

describe('live announcements', () => {
  it('announces only wickets and completed overs', () => {
    const balls: Ball[] = [];
    for (let i = 0; i < 7; i += 1) {
      balls.push(
        ball(i + 1, {
          over: Math.floor(i / 6),
          ballInOver: (i % 6) + 1,
          runs: 6,
        }),
      );
    }
    const wicket = ball(8, {
      over: 1,
      ballInOver: 2,
      runs: 0,
      wicket: true,
      wicketKind: 'bowled',
    });
    balls.push(wicket);

    // Ordinary ball: no announcement.
    expect(announcementForBall(balls[1], balls)).toBeNull();

    // Sixth legal ball completes the over.
    expect(announcementForBall(balls[5], balls)).toBe('End of over 1. 36 for 0');

    // Wicket with the score after that ball.
    expect(announcementForBall(wicket, balls)).toBe('Wicket. 42 for 1 after 1.2 overs');

    // A wide on the last slot never completes an over.
    const wideBalls = balls.slice(0, 5);
    const wide = ball(20, { over: 0, ballInOver: 6, extraType: 'wide', extraRuns: 1 });
    wideBalls.push(wide);
    expect(announcementForBall(wide, wideBalls)).toBeNull();
  });

  it('does not announce a wide even if it took a wicket', () => {
    const wideWicket = ball(1, {
      extraType: 'wide',
      extraRuns: 1,
      wicket: true,
      wicketKind: 'stumped',
      legalBall: false,
    });
    expect(announcementForBall(wideWicket, [wideWicket]))
      .toBe('Wicket. 1 for 1 after 0.0 overs');
  });
});
