#!/usr/bin/env node
// Reads the JSON of "osv-scanner scan source --all-packages" and fails on a known hole of level High or
// Critical (CVSS 7.0 or more) that has a fixed version. It also fails when the scanner saw nothing, because
// an osv-scanner that cannot reach its database once ended with "0 packages affected" (docs/delivery.md).
//   osv-gate.mjs <osv.json> <file that has to be scanned>[#<package it has to contain>]...
import { readFileSync } from 'node:fs';

const [file, ...required] = process.argv.slice(2);
const results = JSON.parse(readFileSync(file, 'utf8')).results ?? [];
const problems = [];

// "file" has to be scanned. "file#name" also needs that package, with a version, in the result. A scan of a pom
// with --no-resolve only sees the direct libraries, so the pom has to show a library it only gets from a parent.
for (const needed of required) {
  const [name, wanted] = needed.split('#');
  const packages = results.filter((result) => result.source?.path?.endsWith(name)).flatMap((result) => result.packages ?? []);
  if (!packages.some((entry) => entry.package?.version)) problems.push(`${name} was not scanned, or has no package with a version. The scan proves nothing`);
  else if (wanted && !packages.some((entry) => entry.package.name === wanted && entry.package.version)) problems.push(`${name} has no ${wanted}, so its libraries were not resolved. The scan proves nothing`);
}

for (const result of results) {
  for (const { package: pack, vulnerabilities = [], groups = [] } of result.packages ?? []) {
    for (const group of groups) {
      const own = vulnerabilities.filter((v) => group.ids.includes(v.id));
      // A score decides. Without one, the written level of the advisory (HIGH, CRITICAL) counts.
      const score = Number.parseFloat(group.max_severity);
      const written = own.some((v) => /^(HIGH|CRITICAL)$/i.test(v.database_specific?.severity ?? ''));
      if (!(Number.isNaN(score) ? written : score >= 7.0)) continue;
      const fixes = own
        .flatMap((v) => (v.affected ?? []).flatMap((a) => (a.ranges ?? []).flatMap((r) => (r.events ?? []).map((e) => e.fixed))))
        .filter(Boolean);
      if (fixes.length) problems.push(`${pack.name} ${pack.version} (${result.source.path}): ${group.ids[0]}, severity ${group.max_severity || 'written HIGH or CRITICAL, no score'}, fixed in ${[...new Set(fixes)].join(' or ')}`);
    }
  }
}

if (problems.length) {
  console.error(problems.map((problem) => `- ${problem}`).join('\n'));
  process.exit(1);
}
console.log(`No known hole of level High or Critical with a fix, in ${results.length} scanned files`);
