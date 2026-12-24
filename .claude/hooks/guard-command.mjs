// Runs before Claude Code runs a command. Refuses what the plan never allows, and asks Gayashan about the rest.
// It catches mistakes. It is not a wall against somebody who wants to get around it.
import { readFileSync } from 'node:fs';
import path from 'node:path';

const { agent_type: agent, cwd, tool_input: input } = JSON.parse(readFileSync(0, 'utf8'));

// Messages, notes and texts for another program only describe something, so they are not searched. Texts for a shell are.
const command = (input.command ?? '')
  .replace(/(?<!\b(?:ba|da|z)?sh\b[^\n;&|]*)<<-?\s*(['"]?)(\w+)\1([^\n]*)\n(?:[\s\S]*?\n)?[ \t]*\2(?=\s|\)|$)/g, '<<$3')
  .replace(/(\s(?:-[a-z]*m|--message|--title|--body)(?:\s+|=)|\bnote\s+)("(?:\\[\s\S]|[^"\\])*"|'[^']*')/g, '$1""');

const git = String.raw`\bgit(?:\.exe)?(?:\s+-[cC]\s+\S+|\s+--?[\w-]+(?:=\S+)?)*\s+`;
const never = [
  [`${git}(commit|push|merge|rebase|am)\\b[^\\n;&|]*\\s--no-verify`, 'The Git checks are never skipped. Fix what they report'],
  [`${git}commit\\b[^\\n;&|]*\\s-[a-zA-Z]*n`, 'The Git checks are never skipped. Fix what they report'],
  [`${git}config\\b(?![^\\n;&|]*--get)[^\\n;&|]*(user\\.|core\\.hookspath|author\\.|committer\\.)`, 'The name and the checks are set by: node scripts/preflight.mjs --setup'],
  [`${git}commit\\b[^\\n;&|]*--(author|date)`, 'Commits always have the real author and the real date'],
  [String.raw`\bgit\b[^\n;&|]*-c\s*(user\.|core\.hookspath|author\.|committer\.)`, 'The name and the checks are not changed for one command'],
  [String.raw`GIT_(AUTHOR|COMMITTER)_`, 'Commits always have the real author and the real date'],
  [`${git}push\\b[^\\n;&|]*(\\s--force|\\s-[a-zA-Z]*f\\b|\\s\\+\\S)`, 'Pushed history is never rewritten without a yes from Gayashan in this session. Add a new commit instead'],
  [`${git}push\\b[^\\n;&|]*[\\s:](refs/heads/)?main(\\s|$)`, 'main only changes through a pull request'],
  [`${git}filter-(branch|repo)`, 'Published history is never rewritten'],
  [String.raw`\bgh\s+pr\s+(create|merge|review|comment|edit)\b`, 'Use node scripts/task.mjs pr, comment or merge. They check the name and the text first'],
  [String.raw`\bgh\s+auth\s+token\b|\baz\s+account\s+get-access-token\b|\baz\b[^\n;&|]*\ssecret\s+(show|list\b[^\n;&|]*--show-values)\b`, 'Tokens and passwords are never shown'],
  [String.raw`(^|[\n;&|]\s*)(printenv|env|set|Get-ChildItem\s+env:|gci\s+env:|dir\s+env:)\s*($|[\n;&|])`, 'The environment may hold secrets. Ask for one setting by name'],
  [String.raw`(^|[\s"'=/\\])\.env(?![.\w])`, 'Agents do not read .env. Ask Gayashan for the one setting that is needed'],
];

// A command starts at the beginning, after a sign such as ; or &&, after "then" or "do", or in a text for another shell.
const start = String.raw`(?:^|[\n;&|({\x60]|\b(?:then|do|else)\s|\b(?:(?:ba|z)?sh|pwsh|powershell)(?:\.exe)?\s+(?:-\S+\s+)*-(?:l?c|command)\s+["'])\s*(?:\w+=\S*\s+)*(?:(?:npx|sudo|time|exec|call|winpty)\s+(?:-\S+\s+)*)*`;
const runner = String.raw`(?:(?:bash|sh|zsh|node|source|\.|pwsh|powershell)\s+(?:-\S+\s+)*)?`;
const SCRIPT = 'This script may change something in Azure or Neon, or cost money';
const ask = [
  [`${start}neon(ctl)?\\b(?!\\s+--version)`, 'This may change something in Neon'],
  [`${start}azd\\b(?!\\s+version)`, 'This may change something in Azure'],
  [`${start}${runner}(?:[\\w.-]*/)*(?:deploy/(?!(?:check-image|smoke)\\.mjs)[\\w./-]+|[\\w-]*(?:azure|neon)[\\w-]*)\\.(?:sh|mjs|js|ps1|cmd)\\b`, SCRIPT],
  [`${start}${runner}(?:[\\w.~-]*/)*[\\w.-]+\\.(?:sh|ps1)\\b`, SCRIPT],
  [String.raw`\bgh\s+(repo\s+(edit|delete|rename|archive|create)|release|secret|variable|workflow\s+(run|enable|disable)|ruleset|run\s+(rerun|delete))\b`, 'This changes something on GitHub that others can see or that costs money'],
  [String.raw`\bgh\s+api\b[^\n;&|]*(\s-X\s*|--method[\s=])(POST|PUT|PATCH|DELETE)\b`, 'This changes something on GitHub'],
  [String.raw`\bgh\s+api\b[^\n;&|]*\s(-f|-F|--field|--raw-field|--input)\b`, 'This changes something on GitHub'],
  [`${git}branch\\s+([^\\n;&|]*\\s)?(-[a-zA-Z]*[Df]|--force)\\b`, 'This throws away work that may not be saved anywhere', ''],
  [`${git}(reset\\s+[^\\n;&|]*--hard|clean\\s+[^\\n;&|]*-[a-zA-Z]*[fdx]|stash\\s+(drop|clear)|worktree\\s+remove\\s+[^\\n;&|]*(--force|-f)|(checkout|restore)\\s+([^\\n;&|]*\\s)?(\\.|:/)(\\s|$))`, 'This throws away work that may not be saved anywhere'],
  [`${git}push\\b[^\\n;&|]*(--tags|--follow-tags|refs/tags|\\s(tag\\s|v\\d|gate/))`, 'Tags mark gates and releases'],
  [String.raw`\bdocker\s+((image|manifest)\s+)?push\b|\bdocker\b[^\n;&|]*\s--push\b|\bnpm\s+publish\b`, 'This publishes something'],
  [String.raw`\brm\s+-[a-zA-Z]*[rR][a-zA-Z]*\s+(?!(\./)?((backend|frontend)/)?(target|dist|node_modules|reports)\b)`, 'This deletes a folder'],
  [String.raw`\bRemove-Item\b[^\n;&|]*-Recurse`, 'This deletes a folder'],
  [String.raw`\bdocker\s+(system|volume|image)\s+(prune|rm)\b`, 'This deletes data of Docker, perhaps from another project'],
];
const onlyLead = String.raw`task\.mjs\s+(pr|comment|merge|gate)\b`;
const onlyReviewer = String.raw`task\.mjs\s+review\b`;
const reviewerNever = `${git}(add|commit|push|merge(?!-)|rebase|reset|cherry-pick|revert|stash(?!\\s+(list|show))|tag(?!\\s+(-l|--list))|branch\\s+(-[dDmMcCfu]\\b|--(delete|move|copy|force|set-upstream)|[^-\\s]))`;

function answer(permissionDecision, permissionDecisionReason) {
  console.log(JSON.stringify({ hookSpecificOutput: { hookEventName: 'PreToolUse', permissionDecision, permissionDecisionReason } }));
  process.exit(0);
}
const found = (pattern, flags = 'i') => new RegExp(pattern, flags).test(command);

for (const [pattern, reason] of never) if (found(pattern)) answer('deny', reason);
if (agent && found(onlyLead)) answer('deny', 'Only the lead opens pull requests, merges and records gates. Report your result instead');
if (agent !== 'reviewer' && found(onlyReviewer)) answer('deny', 'Only the reviewer agent records a review');
if (agent === 'reviewer' && found(reviewerNever)) answer('deny', 'The reviewer changes nothing. Describe the problem in the report');

const gate = /task\.mjs\s+gate\s+(G\d)\s+--record/i.exec(command)?.[1];
if (gate) {
  const { gates } = JSON.parse(readFileSync(path.join(process.env.CLAUDE_PROJECT_DIR ?? cwd, 'docs/plan/tasks.json'), 'utf8'));
  const { decides, title } = gates.find(({ id }) => id === gate.toUpperCase()) ?? {};
  if (decides === 'Gayashan') answer('ask', `Gate ${gate}: ${title}. Allow this only if you have read the evidence and say yes`);
}
// For Azure, the last word before the first option says what happens: "az containerapp logs show" only reads.
const azure = [...command.matchAll(new RegExp(`${start}az(?:\\.cmd)?((?:\\s+[a-z][\\w-]*)*)`, 'gi'))].map(([, words]) => words.trim().split(/\s+/).at(-1));
if (azure.some((verb) => verb && !/^(show|list|version)(-|$)/.test(verb))) answer('ask', 'This changes something in Azure. Allow it only if you agree');
for (const [pattern, reason, flags] of ask) if (found(pattern, flags)) answer('ask', `${reason}. Allow it only if you agree`);
// The scripts of deploy/ can also be called from inside that folder.
const inside = /[\\/]deploy[\\/]?$/.test(cwd ?? '') || found(String.raw`\bcd\s+["']?(\S*[\\/])?deploy\b`);
if (inside && found(`${start}(?:node\\s+|\\./)(?!(?:check-image|smoke)\\.mjs)[\\w.-]+\\.(?:mjs|js|cmd)\\b`)) answer('ask', `${SCRIPT}. Allow it only if you agree`);
