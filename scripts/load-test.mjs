#!/usr/bin/env node
// Krikbuzz Live load test (Node 22+).
// Usage: node scripts/load-test.mjs https://<host>
//
// Opens 50 WebSocket clients to the demo match, records the arrival time of
// each ball seq at each client, checks the spread across clients for 30 balls,
// checks missing/duplicate seqs, then disconnects 5 clients, waits 10 s and
// reconnects with since=<last seq> to verify ordered replay.
// Exit code 1 on any failure.

import WebSocket from 'ws';

const CLIENTS = 50;
const BALLS_TARGET = 30;
const RECONNECT_CLIENTS = 5;
const RECONNECT_WAIT_MS = 10_000;
const SPREAD_TARGET_MS = 1000;
const PHASE1_TIMEOUT_MS = 150_000;
const RECONNECT_TIMEOUT_MS = 15_000;
const OVERALL_TIMEOUT_MS = 300_000;

const baseArg = process.argv[2];
if (!baseArg) {
  console.error('Usage: node scripts/load-test.mjs https://<host>');
  process.exit(1);
}

let base;
try {
  base = new URL(baseArg);
} catch {
  console.error(`Invalid URL: ${baseArg}`);
  process.exit(1);
}
if (base.protocol !== 'http:' && base.protocol !== 'https:') {
  console.error('Base URL must start with http:// or https://');
  process.exit(1);
}

const httpBase = `${base.protocol}//${base.host}`;
const wsBase = `${base.protocol === 'https:' ? 'wss:' : 'ws:'}//${base.host}`;
const wsUrl = (matchId, since) =>
  `${wsBase}/ws?matchId=${encodeURIComponent(matchId)}&since=${since}`;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function fail(message) {
  failures.push(message);
}

const failures = [];
const sockets = [];

function closeAll() {
  for (const ws of sockets) {
    try {
      ws.terminate();
    } catch {
      // Ignore sockets that are already closed.
    }
  }
}

function connect(since, onBall) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl('demo', since), { handshakeTimeout: 10_000 });
    sockets.push(ws);
    let opened = false;
    const timer = setTimeout(() => {
      if (!opened) {
        try {
          ws.terminate();
        } catch {
          // Ignore.
        }
        reject(new Error('WebSocket open timed out'));
      }
    }, 10_000);

    ws.on('open', () => {
      opened = true;
      clearTimeout(timer);
      resolve(ws);
    });
    ws.on('error', (error) => {
      if (!opened) {
        clearTimeout(timer);
        reject(error);
      }
    });
    ws.on('message', (raw) => {
      let message;
      try {
        message = JSON.parse(raw.toString());
      } catch {
        return;
      }
      if (message && message.type === 'ball' && typeof message.seq === 'number') {
        onBall(message.seq);
      }
    });
  });
}

function percentile(sorted, p) {
  if (sorted.length === 0) {
    return 0;
  }
  const index = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return sorted[Math.max(0, index)];
}

function maxSeqOf(client) {
  let max = null;
  for (const seq of client.counts.keys()) {
    if (max === null || seq > max) {
      max = seq;
    }
  }
  return max;
}

async function main() {
  const overallTimer = setTimeout(() => {
    console.error(`FAIL: overall timeout after ${OVERALL_TIMEOUT_MS} ms`);
    closeAll();
    process.exit(1);
  }, OVERALL_TIMEOUT_MS);
  overallTimer.unref();

  // Current max seq, so all 50 clients start from the same point.
  let startSeq = 0;
  try {
    const response = await fetch(`${httpBase}/api/matches/demo/balls?since=0`);
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }
    const data = await response.json();
    const balls = Array.isArray(data?.balls) ? data.balls : [];
    for (const ball of balls) {
      if (typeof ball?.seq === 'number' && ball.seq > startSeq) {
        startSeq = ball.seq;
      }
    }
  } catch (error) {
    console.error(`FAIL: cannot read current seq from ${httpBase}: ${error.message}`);
    process.exit(1);
  }

  const expected = Array.from({ length: BALLS_TARGET }, (_, i) => startSeq + 1 + i);
  const clients = Array.from({ length: CLIENTS }, (_, index) => ({
    index,
    counts: new Map(),
    arrivals: new Map(),
    duplicates: new Set(),
  }));

  console.log(`Load test against ${httpBase}`);
  console.log(`Opening ${CLIENTS} WebSocket clients at since=${startSeq}, waiting for ${BALLS_TARGET} balls...`);

  try {
    await Promise.all(
      clients.map((client) =>
        connect(startSeq, (seq) => {
          client.counts.set(seq, (client.counts.get(seq) ?? 0) + 1);
          if (client.counts.get(seq) > 1) {
            client.duplicates.add(seq);
          }
          if (!client.arrivals.has(seq)) {
            client.arrivals.set(seq, performance.now());
          }
        }),
      ),
    );
  } catch (error) {
    console.error(`FAIL: could not open all clients: ${error.message}`);
    closeAll();
    process.exit(1);
  }

  const phaseStart = performance.now();
  const deadline = Date.now() + PHASE1_TIMEOUT_MS;
  while (!allHave(clients, expected) && Date.now() < deadline) {
    await sleep(100);
  }
  const phaseElapsed = performance.now() - phaseStart;

  // Spread between first and last client for each seq.
  const spreads = [];
  for (const seq of expected) {
    const times = [];
    for (const client of clients) {
      const arrival = client.arrivals.get(seq);
      if (typeof arrival === 'number') {
        times.push(arrival);
      }
    }
    if (times.length > 0) {
      spreads.push(Math.max(...times) - Math.min(...times));
    }
  }
  const sortedSpreads = [...spreads].sort((a, b) => a - b);
  const maxSpread = sortedSpreads.length ? sortedSpreads[sortedSpreads.length - 1] : 0;
  const p95Spread = percentile(sortedSpreads, 95);

  console.log(`\nPhase 1: ${BALLS_TARGET} balls in ${(phaseElapsed / 1000).toFixed(1)} s`);
  console.log(
    `  Spread across ${CLIENTS} clients: max ${maxSpread.toFixed(1)} ms, p95 ${p95Spread.toFixed(1)} ms ` +
      `(target under ${SPREAD_TARGET_MS} ms)`,
  );
  if (maxSpread >= SPREAD_TARGET_MS) {
    fail(`spread max ${maxSpread.toFixed(1)} ms is not under ${SPREAD_TARGET_MS} ms`);
  }

  const missingByClient = [];
  const duplicateByClient = [];
  for (const client of clients) {
    const missing = expected.filter((seq) => (client.counts.get(seq) ?? 0) === 0);
    if (missing.length) {
      missingByClient.push({ index: client.index, missing });
    }
    if (client.duplicates.size) {
      duplicateByClient.push({ index: client.index, duplicates: [...client.duplicates] });
    }
  }
  if (missingByClient.length) {
    fail(`missing seqs on ${missingByClient.length} client(s)`);
    console.log(`  Missing seqs: ${missingByClient.length} client(s), e.g. ${JSON.stringify(missingByClient[0])}`);
  } else {
    console.log('  Missing seqs: none');
  }
  if (duplicateByClient.length) {
    fail(`duplicate seqs on ${duplicateByClient.length} client(s)`);
    console.log(
      `  Duplicate seqs: ${duplicateByClient.length} client(s), e.g. ${JSON.stringify(duplicateByClient[0])}`,
    );
  } else {
    console.log('  Duplicate seqs: none');
  }

  // Reconnect check.
  const missedClients = clients.slice(0, RECONNECT_CLIENTS);
  const observers = clients.slice(RECONNECT_CLIENTS);
  const disconnectInfo = missedClients.map((client) => ({
    client,
    lastSeq: maxSeqOf(client) ?? startSeq,
    socket: null,
  }));
  // Match sockets to clients by index: they were created in order.
  sockets.slice(0, RECONNECT_CLIENTS).forEach((ws, index) => {
    disconnectInfo[index].socket = ws;
  });

  console.log(
    `\nPhase 2: disconnecting ${RECONNECT_CLIENTS} clients at seq ` +
      `${disconnectInfo.map((entry) => entry.lastSeq).join(', ')} for ${RECONNECT_WAIT_MS / 1000} s`,
  );
  for (const entry of disconnectInfo) {
    try {
      entry.socket?.terminate();
    } catch {
      // Ignore.
    }
  }
  await sleep(RECONNECT_WAIT_MS);

  let targetSeq = 0;
  for (const observer of observers) {
    const seq = maxSeqOf(observer);
    if (seq !== null && seq > targetSeq) {
      targetSeq = seq;
    }
  }
  console.log(`  Observers reached seq ${targetSeq}; reconnecting with since=<last seq>`);

  const replayed = disconnectInfo.map(() => []);
  const reconnectSockets = [];
  try {
    await Promise.all(
      disconnectInfo.map((entry, index) =>
        connect(entry.lastSeq, (seq) => {
          if (seq > entry.lastSeq) {
            replayed[index].push(seq);
          }
        }).then((ws) => {
          reconnectSockets.push(ws);
        }),
      ),
    );
  } catch (error) {
    fail(`reconnect failed: ${error.message}`);
    console.error(`  FAIL: ${error.message}`);
  }

  const reconnectDeadline = Date.now() + RECONNECT_TIMEOUT_MS;
  const caughtUp = () =>
    replayed.every((seqs) => seqs.length > 0 && seqs[seqs.length - 1] >= targetSeq);
  while (!caughtUp() && Date.now() < reconnectDeadline) {
    await sleep(100);
  }

  reconnectSockets.forEach((ws) => {
    try {
      ws.terminate();
    } catch {
      // Ignore.
    }
  });

  let reconnectOk = true;
  disconnectInfo.forEach((entry, index) => {
    const seqs = replayed[index];
    const problems = [];
    if (seqs.length === 0) {
      problems.push('no balls received');
    } else {
      if (seqs[0] !== entry.lastSeq + 1) {
        problems.push(`first seq ${seqs[0]}, expected ${entry.lastSeq + 1}`);
      }
      for (let i = 1; i < seqs.length; i += 1) {
        if (seqs[i] !== seqs[i - 1] + 1) {
          problems.push(`expected ${seqs[i - 1] + 1} after ${seqs[i - 1]}, got ${seqs[i]}`);
          break;
        }
      }
      if (seqs[seqs.length - 1] < targetSeq) {
        problems.push(`stopped at seq ${seqs[seqs.length - 1]}, expected at least ${targetSeq}`);
      }
    }
    if (problems.length) {
      reconnectOk = false;
      fail(`reconnect client ${index} (since=${entry.lastSeq}): ${problems.join('; ')}`);
      console.log(`  Client ${index} since=${entry.lastSeq}: FAIL (${problems.join('; ')})`);
    } else {
      console.log(
        `  Client ${index} since=${entry.lastSeq}: received ${seqs.length} balls in order ` +
          `${seqs[0]}..${seqs[seqs.length - 1]}`,
      );
    }
  });
  console.log(`  Reconnect replay: ${reconnectOk ? 'PASS' : 'FAIL'}`);

  closeAll();
  if (failures.length) {
    console.log(`\nRESULT: FAIL (${failures.length} issue(s))`);
    for (const failure of failures) {
      console.log(`  - ${failure}`);
    }
    process.exit(1);
  }
  console.log('\nRESULT: PASS');
  process.exit(0);
}

function allHave(clients, expected) {
  return clients.every((client) => expected.every((seq) => (client.counts.get(seq) ?? 0) >= 1));
}

main().catch((error) => {
  console.error(`FAIL: ${error.stack || error.message}`);
  closeAll();
  process.exit(1);
});
