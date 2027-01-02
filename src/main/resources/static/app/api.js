// Talks to the ledger service.

import { accessToken, LoginEnded } from './login.js';

/** The service refused the request. The code is one of those in the README, such as FORBIDDEN. */
export class Refused extends Error {
  constructor(status, problem) {
    super(problem.detail ?? 'The service could not do this.');
    this.status = status;
    this.code = problem.code;
  }
}

export function get(path) {
  return send('GET', path);
}

export function post(path, body) {
  return send('POST', path, body);
}

async function send(method, path, body) {
  const headers = { Authorization: 'Bearer ' + await accessToken() };
  if (body) {
    headers['Content-Type'] = 'application/json';
  }
  const reply = await fetch('/api/v1' + path, { method, headers, body: body && JSON.stringify(body) });
  if (reply.status === 401) {
    throw new LoginEnded();
  }
  if (!reply.ok) {
    throw new Refused(reply.status, await reply.json().catch(() => ({})));
  }
  return reply.json();
}
