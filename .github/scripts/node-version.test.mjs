// The frontend's Node version lives in frontend/.nvmrc (an LTS line) and CI installs exactly that.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../../', import.meta.url);
const read = (path) => readFileSync(new URL(path, root), 'utf8');

test('frontend/.nvmrc pins an LTS major (even, at least 22)', () => {
  const version = read('frontend/.nvmrc').trim();
  assert.match(version, /^\d+$/);
  assert.equal(Number(version) % 2, 0, 'only even Node majors become LTS');
  assert.ok(Number(version) >= 22);
});

test('every setup-node step in ci.yml uses frontend/.nvmrc', () => {
  const ci = read('.github/workflows/ci.yml');
  const steps = ci.split('uses: actions/setup-node@').slice(1);
  assert.ok(steps.length >= 2, 'both the ci and the frontend job set up Node');
  for (const step of steps) {
    const options = step.split(/\n\s*- /)[0];
    assert.match(options, /node-version-file: frontend\/\.nvmrc/);
    assert.doesNotMatch(options, /node-version:/);
  }
});

/** True if a version satisfies one "^x.y.z" alternative (0.x: same minor, as npm does). */
function satisfiesCaret(version, range) {
  const [maj, min, pat] = version.split('.').map(Number);
  return range.split('||').some((part) => {
    const [rMaj, rMin, rPat] = part.trim().replace(/^\^/, '').split('.').map(Number);
    if (maj !== rMaj) return false;
    if (rMaj === 0) return min === rMin && pat >= (rPat ?? 0);
    return min > rMin || (min === rMin && pat >= (rPat ?? 0));
  });
}

test('the locked @vitejs/devtools satisfies the peer range of the locked vite', () => {
  const lock = JSON.parse(read('frontend/package-lock.json')).packages;
  const range = lock['node_modules/vite'].peerDependencies['@vitejs/devtools'];
  const version = lock['node_modules/@vitejs/devtools'].version;
  assert.ok(satisfiesCaret(version, range), `@vitejs/devtools ${version} is not in ${range}`);
});

test('the devtools packages are pinned to one exact version', () => {
  const dev = JSON.parse(read('frontend/package.json')).devDependencies;
  const versions = Object.entries(dev)
    .filter(([name]) => name.startsWith('@vitejs/devtools'))
    .map(([, version]) => version);
  assert.ok(versions.length >= 1);
  for (const version of versions) assert.match(version, /^\d+\.\d+\.\d+$/);
  assert.equal(new Set(versions).size, 1);
});
