// The Claude Code hooks get one JSON object on standard input. These tests send what Claude Code sends.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const top = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

function hook(name, input) {
  const result = spawnSync('node', [path.join(top, '.claude/hooks', name)], {
    input: JSON.stringify({ cwd: top, ...input }), encoding: 'utf8', env: { ...process.env, CLAUDE_PROJECT_DIR: top },
  });
  assert.equal(result.status, 0, result.stderr);
  return result.stdout ? JSON.parse(result.stdout).hookSpecificOutput : { permissionDecision: 'none' };
}
const command = (text, agent) => hook('guard-command.mjs', { agent_type: agent, tool_name: 'Bash', tool_input: { command: text } }).permissionDecision;
const file = (name, agent) => hook('guard-files.mjs', { agent_type: agent, tool_name: 'Edit', tool_input: { file_path: path.join(top, name) } }).permissionDecision;

test('ordinary commands are left alone', () => {
  for (const text of [
    'git status', 'git add -A && git commit -m "Add CSV import validation"', 'git commit -F message.txt', 'git push -u origin HEAD',
    'git push -u origin feature/VM-12-save-an-upload', 'git -C ../x log --oneline main', 'git log --author=Nimal', 'git fetch --prune origin',
    'git switch -c feature/VM-12-x origin/main', 'git config --get user.email', 'git merge origin/main -m "Merge main into VM-12"', 'git branch --merged main',
    './mvnw -B verify', 'mvnw.cmd -Dtest=XmlAttackTest test', 'npm run check', 'cp .env.example copy.txt', 'cat .env.example', 'rm -rf target', 'rm -rf backend/target',
    'gh pr view 12', 'gh run list', 'gh api repos/x/y/pulls/1', 'az account show', 'az containerapp show --name x', 'az containerapp revision list -n x',
    'node scripts/task.mjs verify VM-12', 'node scripts/task.mjs status', 'docker compose up -d', 'grep -rn "main" src', 'env FOO=1 npm test', 'git add backend/src/main/java',
    'git push origin feature/VM-03-main-frame', 'node scripts/task.mjs gate G1 --record', 'git merge-base origin/main HEAD', 'git branch --show-current',
    'git restore backend/pom.xml', 'git checkout -- backend/pom.xml', 'az containerapp logs show -n x --follow', 'az group list', 'az account list-locations -o table', 'az --version',
    'node deploy/smoke.mjs staging', 'node deploy/check-image.mjs', 'cd deploy && node smoke.mjs staging', 'cd deploy && node ../scripts/task.mjs status', 'git branch -d x', 'cat deploy/azure-setup.sh', 'git add deploy/azure-setup.sh', 'grep -rn "az group create" docs', 'grep -c "az group create" docs/runbook.md', 'bash -c "az account show"', 'if az account show; then echo yes; fi', 'docker build -t vatmatch .', 'docker pull postgres:18', 'npx neonctl --version',
  ]) assert.equal(command(text), 'none', text);
});

test('words inside a message are not commands, but a script for a shell is', () => {
  for (const text of [
    'git commit -m "Refuse a push with --force, and never read .env"', "git commit -am 'Explain why git push --force is refused'",
    "git commit -m \"$(cat <<'EOF'\nRefuse .env\n\nNobody runs \"git push --force\" or az group delete.\nEOF\n)\"",
    "node scripts/task.mjs review VM-12 pass - <<'EOF'\nI ran git commit --no-verify in a copy, and it was refused.\nEOF",
    'node scripts/task.mjs note "ask before az group create, and do not cat .env"',
  ]) assert.equal(command(text, text.includes(' review ') ? 'reviewer' : undefined), 'none', text);
  for (const text of ['bash <<EOF\ngit push --force\nEOF', 'git commit -m "Add x" && git push --force', "git commit -F - <<'EOF'\nAdd x\nEOF\ngit push --force", 'cat ".env"']) {
    assert.equal(command(text), 'deny', text);
  }
});

test('what the plan never allows is refused', () => {
  for (const text of [
    'git commit --no-verify -m x', 'git commit -nm x', 'git push --no-verify', 'git config user.name Bot', 'git config --global user.email a@b.c',
    'git config core.hooksPath /dev/null', 'git -c user.name=Bot commit -m x', 'git -c core.hooksPath=/dev/null commit -m x', 'git commit --author="A <a@b>" -m x',
    'git commit --date=yesterday -m x', 'git commit --no-verif -m x', 'git push --no-ver', 'git commit --autho="A <a@b>" -m x', 'git commit --dat=yesterday -m x', 'GIT_AUTHOR_NAME=x git commit -m x', '$env:GIT_COMMITTER_DATE="x"; git commit -m x',
    'git push --force', 'git push -f origin x', 'git push --force-with-lease', 'git push origin +x', 'git push origin main', 'git push origin HEAD:main', 'git push origin HEAD:refs/heads/main',
    'git -C D:/VatMatch push origin main', 'git filter-branch --all', 'gh pr create --title x', 'gh pr merge 3 --merge', 'gh pr comment 3 -b x', 'gh auth token',
    'printenv', 'env | grep PASS', 'cat .env', 'type backend\\.env', 'cat ./.env && ls', 'cp .env.example .env',
    'az containerapp secret show -n x --secret-name db', 'az containerapp secret list -n x --show-values',
  ]) assert.equal(command(text), 'deny', text);
});

test('what costs money, is public or destroys something asks first', () => {
  for (const text of [
    'az group create -n x', 'az containerapp update -n x', 'az login', 'gh repo edit --visibility public', 'gh release create v1.0.0', 'gh secret set X', 'gh workflow run release.yml',
    'gh api -X DELETE repos/x/y', 'gh api repos/x/y/merges -f base=main', 'git reset --hard HEAD~1', 'git clean -fd', 'git stash drop', 'git branch -D x', 'git worktree remove x --force',
    'az containerapp env create -n e --logs-workspace-id x', 'az group delete -n vatmatch-logs --yes', 'RG=x az group create -n x', 'cd infra && az deployment group create -f x',
    'bash deploy/azure-setup.sh', './deploy/azure-setup.sh staging', 'cd deploy && bash azure-setup.sh', 'node deploy/release.mjs production', 'npx neonctl projects create', 'neonctl branches delete x',
    'if az account show; then az group create -n x; fi', 'for r in a b; do az group delete -n $r; done', 'bash -c "az group create -n x"', 'pwsh -NoProfile -Command "az group create -n x"', 'azd up',
    'cd deploy && bash setup.sh', 'cd deploy && node create-staging.mjs', './setup.sh', 'pwsh setup.ps1',
    'git push origin v1.0.0', 'git push origin gate/G5', 'git push origin tag v1.0.0', 'git push --follow-tags', 'docker push ghcr.io/x/y:1', 'docker buildx build --push -t ghcr.io/x/y .', 'git branch -f x HEAD~1',
    'git restore .', 'git checkout .', 'git checkout -- .', 'git restore --source HEAD~1 .', 'git push origin --tags', 'rm -rf docs', 'Remove-Item -Recurse docs', 'docker volume rm x', 'docker system prune', 'node scripts/task.mjs gate G5 --record', 'node scripts/task.mjs gate g0 --record',
  ]) assert.equal(command(text), 'ask', text);
});

test('each role only does its own part', () => {
  assert.equal(command('node scripts/task.mjs merge VM-12', 'backend-engineer'), 'deny');
  assert.equal(command('node scripts/task.mjs merge VM-12'), 'none');
  assert.equal(command('node scripts/task.mjs review VM-12 pass report.md'), 'deny');
  assert.equal(command('node scripts/task.mjs review VM-12 pass report.md', 'backend-engineer'), 'deny');
  assert.equal(command('node scripts/task.mjs review VM-12 pass report.md', 'reviewer'), 'none');
  assert.equal(command('git commit -m "Add x"', 'reviewer'), 'deny');
  assert.equal(command('git diff origin/main...HEAD', 'reviewer'), 'none');
  assert.equal(command('git show HEAD:docs/design.md', 'reviewer'), 'none');
  for (const text of ['git merge-base origin/main HEAD', 'git branch --show-current', 'git branch -a', 'git restore backend/pom.xml', 'git stash list', 'git tag --list']) {
    assert.equal(command(text, 'reviewer'), 'none', text);
  }
  for (const text of ['git merge origin/main', 'git branch other', 'git branch -d x', 'git stash', 'git tag x', 'git restore --staged x && git add x']) {
    assert.equal(command(text, 'reviewer'), 'deny', text);
  }
});

test('agents change only their own files', () => {
  const java = 'backend/src/main/java/lk/vatmatch';
  assert.equal(file(`${java}/imports/ImportPlan.java`, 'backend-engineer'), 'none');
  assert.equal(file(`${java}/matching/Matcher.java`, 'backend-engineer'), 'deny');
  assert.equal(file(`${java}/matching/Matcher.java`, 'matching-engineer'), 'none');
  assert.equal(file('backend/src/test/java/lk/vatmatch/matching/MatcherRulesTest.java', 'qa-engineer'), 'deny');
  assert.equal(file(`${java}/demo/generator/SampleMonth.java`, 'qa-engineer'), 'none');
  assert.equal(file(`${java}/demo/generator/SampleMonth.java`, 'backend-engineer'), 'deny');
  assert.equal(file('backend/src/test/java/lk/vatmatch/demo/generator/SampleMonthTest.java', 'backend-engineer'), 'deny');
  assert.equal(file('frontend/e2e/demo.spec.ts', 'frontend-engineer'), 'deny');
  assert.equal(file('frontend/src/main.tsx', 'frontend-engineer'), 'none');
  assert.equal(file('.github/workflows/checks.yml', 'platform-engineer'), 'none');
  assert.equal(file('docs/design.md', 'backend-engineer'), 'deny');
  assert.equal(file('docs/design.md', 'reviewer'), 'deny');
  assert.equal(file('.claude/settings.json', 'backend-engineer'), 'deny');
  assert.equal(file('docs/design.md'), 'none');
});

test('who has to see a check fail may take the protection away, and verify refuses to keep it so', () => {
  assert.equal(file('backend/src/main/java/lk/vatmatch/approvals/ApprovalService.java', 'qa-engineer'), 'none');
  assert.equal(file('frontend/src/main.tsx', 'platform-engineer'), 'none');
  assert.equal(file('docs/design.md', 'qa-engineer'), 'deny');
  assert.equal(file('frontend/e2e/demo.spec.ts', 'backend-engineer'), 'deny');
});

test('some files are never changed by hand', () => {
  assert.equal(file('.env'), 'deny');
  assert.equal(file('.env.example'), 'none');
  assert.equal(file('docs/plan/tasks.md'), 'deny');
  assert.equal(file('docs/plan/tasks.json'), 'none');
});

test('files outside the repository are not this hook\'s business', () => {
  assert.equal(hook('guard-files.mjs', { agent_type: 'reviewer', tool_input: { file_path: '/tmp/report.md' } }).permissionDecision, 'none');
});
