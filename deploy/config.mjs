// Reads deploy/environments.json for the shell scripts, so that every name lives in one place.
// Use:  node deploy/config.mjs get <environment> <key>      one value, for example: get staging app
//       node deploy/config.mjs env-args <environment>       the settings of the application, one KEY=value per line
//       node deploy/config.mjs database <environment>       host, port, database and user, on one line
//       node deploy/config.mjs names                        the environments, one per line
//       node deploy/config.mjs render <environment> <image> the YAML for the first creation of the application
// A value that is still null stops the script, because a half-filled setting would start a broken application.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const file = fileURLToPath(new URL('./environments.json', import.meta.url));
const template = fileURLToPath(new URL('./app.template.yaml', import.meta.url));

export function load(name, all = JSON.parse(readFileSync(file, 'utf8'))) {
  if (name === 'about' || !Object.hasOwn(all, name) || typeof all[name] !== 'object') {
    throw new Error(`There is no environment called "${name}" in deploy/environments.json. Known: ${Object.keys(all).filter((k) => k !== 'about').join(', ')}`);
  }
  return all[name];
}

export function settings(environment) {
  // release.sh reads one setting from each line, so a line break in a name or a value would turn into a second setting.
  for (const [k, v] of Object.entries(environment.env)) {
    if (/[\r\n]/.test(k) || /[\r\n]/.test(String(v))) throw new Error(`The setting ${JSON.stringify(k)} has a line break in its name or value`);
  }
  for (const [k, v] of Object.entries(environment.secretEnv)) {
    if (/[\r\n]/.test(k) || /[\r\n]/.test(String(v))) throw new Error(`The secret setting ${JSON.stringify(k)} has a line break in its name or secret name`);
  }
  const empty = Object.entries(environment.env).filter(([, v]) => v === null || v === '').map(([k]) => k);
  if (empty.length) throw new Error(`Not filled in yet in deploy/environments.json: ${empty.join(', ')}`);
  return Object.entries(environment.env).map(([k, v]) => `${k}=${v}`)
    .concat(Object.entries(environment.secretEnv).map(([k, secret]) => `${k}=secretref:${secret}`));
}

// Where the database of an environment is, for the copy with pg_dump. The password is not part of it.
export function database(environment) {
  settings(environment);
  const url = environment.env.SPRING_DATASOURCE_URL;
  const found = String(url).match(/^jdbc:postgresql:\/\/([A-Za-z0-9.-]+)(?::(\d+))?\/([A-Za-z0-9_-]+)(?:\?|$)/);
  const user = String(environment.env.SPRING_DATASOURCE_USERNAME);
  if (!found || !/^[A-Za-z0-9_-]+$/.test(user)) throw new Error('The database address or user name has a shape that backup.sh does not understand');
  return [found[1], found[2] ?? '5432', found[3], user];
}

export function names(all = JSON.parse(readFileSync(file, 'utf8'))) {
  return Object.keys(all).filter((k) => k !== 'about');
}

// Values are written as JSON strings, which YAML reads as the same text, so no value can add a line or a key.
export function render(environment, image, environmentId, text = readFileSync(template, 'utf8')) {
  settings(environment);
  const values = {
    LOCATION: environment.location,
    ENVIRONMENT_ID: environmentId,
    IMAGE: image,
    ENV: environment.env,
    SECRET_ENV: environment.secretEnv,
  };
  const envLines = Object.entries(values.ENV).map(([k, v]) => `          - name: ${JSON.stringify(k)}\n            value: ${JSON.stringify(v)}`)
    .concat(Object.entries(values.SECRET_ENV).map(([k, s]) => `          - name: ${JSON.stringify(k)}\n            secretRef: ${JSON.stringify(s)}`));
  const secretLines = [...new Set(Object.values(values.SECRET_ENV))]
    .map((s) => `      - name: ${JSON.stringify(s)}\n        value: "set-in-the-portal-by-gayashan"`);
  const out = text
    .replace('{{LOCATION}}', JSON.stringify(values.LOCATION))
    .replace('{{ENVIRONMENT_ID}}', JSON.stringify(values.ENVIRONMENT_ID))
    .replace('{{IMAGE}}', JSON.stringify(values.IMAGE))
    .replace('{{ENV}}', () => envLines.join('\n'))
    .replace('{{SECRETS}}', () => secretLines.join('\n'));
  const left = out.match(/\{\{[A-Z_]+\}\}/);
  if (left) throw new Error(`The template still has ${left[0]}`);
  return out;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    const [command, name, extra] = process.argv.slice(2);
    if (command === 'names') {
      console.log(names().join('\n'));
      process.exit(0);
    }
    const environment = load(name);
    if (command === 'get') {
      const value = environment[extra];
      if (value === undefined || value === null || typeof value === 'object') throw new Error(`"${extra}" of ${name} is not filled in, or is not a single value`);
      console.log(value);
    } else if (command === 'database') {
      console.log(database(environment).join(' '));
    } else if (command === 'env-args') {
      console.log(settings(environment).join('\n'));
    } else if (command === 'render') {
      if (!extra || !process.env.ENVIRONMENT_ID) throw new Error('render needs an image as the third word and ENVIRONMENT_ID in the environment');
      process.stdout.write(render(environment, extra, process.env.ENVIRONMENT_ID));
    } else {
      throw new Error('Use: get <environment> <key> | env-args or database <environment> | names | render <environment> <image>');
    }
  } catch (error) {
    console.error(`FAIL ${error.message}`);
    process.exit(1);
  }
}
