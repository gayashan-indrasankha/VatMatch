// Before production changes, checks that the image is the one that staging runs (docs/delivery.md, "Releasing").
// Use:  node deploy/guard.mjs <image> <commit> <commit-in-the-label> [--going-back]
// It needs GITHUB_REPOSITORY (owner/name), which a workflow sets, and it asks staging for /api/info without signing in.
// Going back (an older image on purpose) skips only the question about staging. The owner and the label are still checked.
import { fileURLToPath } from 'node:url';
import { load } from './config.mjs';

export function problemsWith({ image, commit, repository, labelCommit, stagingCommit, goingBack }) {
  const problems = [];
  if (!repository || !/^[A-Za-z0-9._-]+\/[A-Za-z0-9._-]+$/.test(repository)) {
    return ['The repository is not known. Set GITHUB_REPOSITORY to owner/name (a workflow does it)'];
  }
  const name = `ghcr.io/${repository.toLowerCase()}`;
  if (!image.startsWith(`${name}@sha256:`)) problems.push(`${image} is not an image of ${repository.toLowerCase()}`);
  if (labelCommit !== commit) problems.push(`The label of the image names ${labelCommit || 'no commit'}, not the commit that was given (${commit})`);
  else if (!goingBack && stagingCommit !== commit) problems.push(`Staging runs ${stagingCommit || 'nothing that answers'}, not ${commit}. Release what staging runs, or tick "going back" to start an older image on purpose`);
  return problems;
}

async function main() {
  const [image, commit, labelCommit, ...rest] = process.argv.slice(2);
  if (!image || !commit) { console.error('Use: node deploy/guard.mjs <image> <commit> <commit-in-the-label> [--going-back]'); return 2; }
  const goingBack = rest.includes('--going-back');
  let stagingCommit;
  if (!goingBack) {
    try {
      const response = await fetch(`${load('staging').url}/api/info`, { signal: AbortSignal.timeout(120_000) });
      stagingCommit = (await response.json()).commit;
    } catch (error) {
      console.error(`FAIL Staging did not answer: ${error.message}`);
      return 1;
    }
  }
  const problems = problemsWith({ image, commit, repository: process.env.GITHUB_REPOSITORY, labelCommit, stagingCommit, goingBack });
  for (const p of problems) console.error(`FAIL ${p}`);
  if (!problems.length) console.log(goingBack ? 'The image is of this repository and its label names the commit (going back, staging not asked)' : 'The image is the one that staging runs');
  return problems.length ? 1 : 0;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) process.exitCode = await main();
