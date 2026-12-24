/**
 * Vitest 5 cannot turn a jsdom File inside a jsdom FormData into the bytes that its fetch needs, and a request with such a body
 * fails before MSW sees it. This stand-in keeps what was appended, so that a test can check the field names and the files of an
 * upload against docs/api.yaml. The browser sends the real multipart body, which the tests of the server prove.
 */
export const forms: [string, unknown][][] = [];

export class RecordingFormData {
  readonly entries: [string, unknown][] = [];

  constructor() {
    forms.push(this.entries);
  }

  append(name: string, value: unknown) {
    this.entries.push([name, value]);
  }
}
