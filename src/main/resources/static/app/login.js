// Logs in with Keycloak. The password is typed on Keycloak's own page and never reaches this site.
// The tokens stay in memory: closing or reloading the page forgets them, and nothing else can read them.

const HOME = location.origin + '/';
const PENDING = 'login-pending';     // the secret of a login that has started
const WAS_LOGGED_IN = 'was-logged-in';     // only a yes or no, never a token

let settings;
let tokens;

/** Returns true if the user is logged in. May leave the page to ask Keycloak. */
export async function start() {
  settings = await (await fetch('/app/settings.json')).json();
  const reply = new URLSearchParams(location.search);
  const pending = JSON.parse(sessionStorage.getItem(PENDING) ?? 'null');
  sessionStorage.removeItem(PENDING);

  if (reply.has('code') || reply.has('error')) {
    // Removes the one-time code from the address bar and the browser history.
    history.replaceState(null, '', HOME);
    // A reply we did not ask for could log the user in as somebody else.
    if (reply.has('error') || !pending || reply.get('state') !== pending.state) {
      throw new Error('The login did not work. Please try again.');
    }
    await fetchTokens({
      grant_type: 'authorization_code', code: reply.get('code'),
      redirect_uri: HOME, code_verifier: pending.verifier,
    });
    sessionStorage.setItem(WAS_LOGGED_IN, 'yes');
    return true;
  }
  if (sessionStorage.getItem(WAS_LOGGED_IN)) {
    // After a reload, Keycloak usually still knows the user and does not ask again.
    sessionStorage.removeItem(WAS_LOGGED_IN);
    await logIn();
  }
  return false;
}

export async function logIn() {
  const verifier = randomText();
  const state = randomText();
  sessionStorage.setItem(PENDING, JSON.stringify({ verifier, state }));
  // Keycloak sees only the fingerprint now, and the secret itself when we fetch the token.
  const fingerprint = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
  location.assign(keycloak('auth') + '?' + new URLSearchParams({
    response_type: 'code', client_id: settings.clientId, redirect_uri: HOME, scope: 'openid',
    state, code_challenge: base64Url(new Uint8Array(fingerprint)), code_challenge_method: 'S256',
  }));
  // The browser is leaving this page, so nothing after this should run.
  await new Promise(() => {});
}

export function logOut() {
  sessionStorage.removeItem(WAS_LOGGED_IN);
  location.assign(keycloak('logout') + '?' + new URLSearchParams({
    id_token_hint: tokens.id_token, post_logout_redirect_uri: HOME,
  }));
}

export function userName() {
  // Only for showing. The service checks the token itself and never trusts this page.
  const claims = tokens.id_token.split('.')[1].replaceAll('-', '+').replaceAll('_', '/');
  const text = new TextDecoder().decode(Uint8Array.from(atob(claims), (c) => c.charCodeAt(0)));
  return JSON.parse(text).preferred_username;
}

/** A token that is still valid for a while. Fetches a new one if needed. */
export async function accessToken() {
  if (Date.now() > tokens.renewAt) {
    await fetchTokens({ grant_type: 'refresh_token', refresh_token: tokens.refresh_token });
  }
  return tokens.access_token;
}

async function fetchTokens(request) {
  const reply = await fetch(keycloak('token'), {
    method: 'POST', body: new URLSearchParams({ client_id: settings.clientId, ...request }),
  });
  if (!reply.ok) {
    throw new LoginEnded();
  }
  tokens = await reply.json();
  tokens.renewAt = Date.now() + (tokens.expires_in - 30) * 1000;
}

export class LoginEnded extends Error {
  constructor() {
    super('Your login has ended. Please log in again.');
  }
}

function keycloak(page) {
  return settings.issuer + '/protocol/openid-connect/' + page;
}

function randomText() {
  return base64Url(crypto.getRandomValues(new Uint8Array(32)));
}

function base64Url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
}
