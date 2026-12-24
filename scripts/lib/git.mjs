// Git helpers and the rules for commits and pull requests in docs/delivery.md.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';

const MAX = 72;

export function run(program, args, options = {}) {
  return execFileSync(program, args, {
    encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 64 * 1024 * 1024, ...options,
  }).trimEnd();
}
export const git = (...args) => run('git', args);
export function tryGit(...args) {
  try { return git(...args); } catch { return null; }
}
/** What Git complains about when it runs this, or nothing if it works. */
export function complaint(...args) {
  try { git(...args); return ''; } catch (error) { return error.stderr?.trim() || error.message; }
}

/** Everything on standard input. On Windows, an empty one can end in an error. */
export function stdin() {
  try { return readFileSync(0, 'utf8'); } catch (error) {
    if (error.code === 'EOF') return '';
    throw error;
  }
}

/** The person every commit belongs to: the author of the repository's first commit. */
export function owner() {
  if (git('rev-parse', '--is-shallow-repository') === 'true') {
    throw new Error('This clone has no full history. Run: git fetch --unshallow');
  }
  const first = git('rev-list', '--max-parents=0', 'HEAD').split('\n').at(-1);
  const [name, email] = git('show', '-s', '--format=%an%n%ae', first).split('\n');
  return { name, email };
}

const TOOL = String.raw`\b(ai|llms?|(chat)?gpt|copilot|gemini|codex|cursor|devin|(coding|autonomous) (agents?|assistants?))\b`;
const FORBIDDEN = [
  [/claude|anthropic/i, 'names an AI tool'],
  [/\u{1F916}/u, 'has a robot emoji'],
  [/\[bot\]/i, 'names a bot'],
  [new RegExp(String.raw`^[\W_]*(generated|created|made|written|built|assisted)[ -](with|by|using)\s*(\[|.*${TOOL})`, 'im'), 'has a "generated with" line'],
  [/^[\W_]*[Rr]equested by [*_[]*[A-Z]/m, 'has a "requested by" line'],
  [new RegExp(String.raw`^\s*[\w-]+-by:.*${TOOL}`, 'im'), 'credits an AI tool'],
];

/** Rules for any text that ends up on GitHub. */
export function textProblems(text) {
  return FORBIDDEN.filter(([pattern]) => pattern.test(text)).map(([, problem]) => `It ${problem}`);
}

/** Rules for a commit subject or a pull request title. */
export function subjectProblems(subject) {
  const problems = [];
  const first = subject.split(' ')[0];
  if (!subject) return ['The subject is empty'];
  if (subject.length > MAX) problems.push(`The subject has ${subject.length} characters, and ${MAX} is the limit`);
  if (/^[a-z]+(\([^)]*\))?!?:/i.test(subject)) problems.push('The subject starts with a label. Start with a verb, such as "Add"');
  else if (!/^[A-Z]/.test(subject)) problems.push('The subject does not start with a capital letter');
  else if (/(ed|ing|[^su]s)$/.test(first) && !/^(Embed|Seed|Feed|Speed|Shed|Bring|Ring|Ping)$/.test(first)) {
    problems.push(`"${first}" is not a command. Write "Add", not "Added", "Adds" or "Adding"`);
  }
  if (subject.endsWith('.')) problems.push('The subject ends with a full stop');
  if (/^(update|fix|change|improve|add|wip|misc)( (stuff|things?|code|files?|bugs?|issues?|it|more|changes))?$/i.test(subject)) {
    problems.push('The subject does not say what changed');
  }
  if (/^(fixup|squash|amend)! /.test(subject)) problems.push('This commit was meant to be combined with another one');
  return problems;
}

/** Rules for a whole commit message. */
export function messageProblems(message) {
  const [subject, second, ...body] = message.trimEnd().split('\n');
  const problems = [...subjectProblems(subject), ...textProblems(message)];
  if (second) problems.push('The line after the subject is not empty');
  const long = body.find((line) => line.length > MAX && line.includes(' ') && !/https?:/.test(line));
  if (long) problems.push(`A line has ${long.length} characters, and ${MAX} is the limit`);
  return problems;
}

/** What is wrong with the commits in a range such as origin/main..HEAD. */
export function commitProblems(range, person = owner()) {
  const ids = git('rev-list', '--reverse', ...[range].flat()).split('\n').filter(Boolean);
  return ids.flatMap((id) => {
    const [parents, author, committer, ...rest] = git('show', '-s', '--format=%P%n%an <%ae>%n%cn <%ce>%n%B', id).split('\n');
    const expected = `${person.name} <${person.email}>`;
    const problems = messageProblems(rest.join('\n'));
    if (author !== expected) problems.push(`The author is ${author}, not ${expected}`);
    const byGitHub = parents.includes(' ') && committer === 'GitHub <noreply@github.com>';
    if (committer !== expected && !byGitHub) problems.push(`The committer is ${committer}, not ${expected}`);
    if (!parents.includes(' ') && parents && git('rev-parse', `${id}^{tree}`) === git('rev-parse', `${parents}^{tree}`)) {
      problems.push('The commit is empty');
    }
    return problems.map((problem) => `${id.slice(0, 7)} ${rest[0]}: ${problem}`);
  });
}

const HEADINGS = ['What changed', 'Why', 'How it was tested'];

/** Rules for a pull request. */
export function pullRequestProblems(title, body) {
  const problems = [...subjectProblems(title), ...textProblems(`${title}\n${body}`)];
  for (const heading of HEADINGS) {
    const text = section(body, heading);
    if (!text) problems.push(`The part "## ${heading}" is missing or empty`);
  }
  return problems;
}

/** The text under a heading, without the template's comments. */
export function section(body, heading) {
  const start = new RegExp(`^## ${heading}[ \\t]*$`, 'm').exec(body);
  if (!start) return '';
  const rest = body.slice(start.index + start[0].length);
  const end = rest.search(/^## /m);
  return (end < 0 ? rest : rest.slice(0, end)).replace(/<!--[\s\S]*?-->/g, '').trim();
}
