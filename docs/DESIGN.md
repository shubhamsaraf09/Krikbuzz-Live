# Design brief

The product is a live scoreboard people keep open through a match. It should feel like
a good sports data product (Cricinfo, a broadcast scorebug, a printed scorecard), not
like a template. Rules:

- Palette, light: paper #F4F1EA, surface #FBF9F4, ink #14201A, muted #5B675F, rule #D9D3C5,
  pitch green #1F5B3A (primary), ball red #B3261E (wickets, live dot). Dark theme under
  prefers-color-scheme: bg #0E1512, surface #16201B, ink #E8EDE9, same green and red
  lightened for contrast. Only these two accents. No purple, no blue gradients, no
  gradients at all, no glassmorphism, no glow, no neon.
- Type: Barlow Condensed (600/700) for the score, over numbers, headings and labels;
  Source Sans 3 for body. Self-host via @fontsource. Use font-variant-numeric:
  tabular-nums for every number so the score does not jitter. Strong hierarchy: the
  score is by far the largest element.
- Shape: 2-4px corners, 1px rules instead of drop shadows, tight spacing, information
  dense. No rounded-2xl cards, no card grids with soft shadows, no big hero section, no
  centred marketing layout, no emoji anywhere in the UI, no stock illustrations. Icons are
  a few small inline SVGs (connection, send, mic, lock).
- Copy: short, factual, sentence case, no exclamation marks, no "Welcome to", no
  "Supercharge". Examples: "Reconnecting. Showing balls up to #214", "No deliveries yet".
- Motion: only a 150 ms fade/slide-in for a new ball and a short highlight on the score;
  everything respects prefers-reduced-motion.
- Layout, mobile first (360 px): a sticky score header (live dot, match title, innings,
  big score like 142/4, overs 18.3, run rate), then a tab bar (Live, Predict, Chat, Ask)
  fixed at the bottom on phones. At >= 1024 px: two columns, left = scoreboard + ball
  feed, right = a rail with Predict, Leaderboard, Chat, Ask visible together (no tabs).
- Ball chips: dot (a small circle), 1, 2, 3, 4 (green outline), 6 (solid green), W (solid
  red), Wd and Nb (amber text with outline), B and Lb. Always include text, never rely on
  colour alone. A "This over" strip of chips sits under the score.
