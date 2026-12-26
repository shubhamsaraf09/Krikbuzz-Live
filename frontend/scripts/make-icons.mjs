// Generates the PWA PNG icons from the hand-written SVG marks using sharp.
// Run with: npm run icons
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';

const publicDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../public');

const targets = [
  { source: 'favicon.svg', output: 'icon-192.png', size: 192 },
  { source: 'favicon.svg', output: 'icon-512.png', size: 512 },
  { source: 'icon-maskable.svg', output: 'icon-maskable-512.png', size: 512 },
  { source: 'favicon.svg', output: 'apple-touch-icon.png', size: 180 },
];

for (const { source, output, size } of targets) {
  await sharp(path.join(publicDir, source))
    .resize(size, size)
    .png()
    .toFile(path.join(publicDir, output));
  console.log(`${source} -> ${output} (${size}x${size})`);
}
