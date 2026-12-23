// Runs when a session starts, continues or was summarized. Tells the session where the project stands.
import { execFileSync } from 'node:child_process';
import path from 'node:path';

const top = process.env.CLAUDE_PROJECT_DIR ?? process.cwd();
const lines = [];
try {
  lines.push(execFileSync('node', [path.join(top, 'scripts/task.mjs'), 'status'], { cwd: top, encoding: 'utf8', timeout: 15000 }).trim());
} catch (error) {
  lines.push(`node scripts/task.mjs status failed: ${String(error.stderr || error.message).trim().split('\n')[0]}`);
}
lines.push('To continue the build, use the skill "orchestrate". The state above comes from Git and is more reliable than any summary.');
console.log(lines.join('\n\n'));
