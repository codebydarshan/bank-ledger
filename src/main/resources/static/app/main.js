// Draws the screens. Text from the service is always added as text, never as HTML, so it cannot
// run as code.

import { get, post } from './api.js';
import { LoginEnded, logIn, logOut, start, userName } from './login.js';

const screen = document.getElementById('screen');
const message = document.getElementById('message');

function element(tag, properties = {}, ...children) {
  const made = Object.assign(document.createElement(tag), properties);
  made.append(...children);
  return made;
}

function say(text, bad = false) {
  message.textContent = text;
  message.className = bad ? 'bad' : '';
  message.hidden = !text;
}

/** Cents are whole numbers, so no rounding can happen. */
export function dollars(cents) {
  const whole = Math.trunc(cents / 100).toLocaleString('en-CA');
  return `$${whole}.${String(cents % 100).padStart(2, '0')}`;
}

function showWelcome() {
  document.getElementById('user').hidden = true;
  const button = element('button', { textContent: 'Log in' });
  button.onclick = () => run(button, logIn);
  screen.replaceChildren(element('div', { className: 'welcome' },
    element('h1', { textContent: 'Your money, every cent accounted for' }),
    element('p', { className: 'muted', textContent: 'Log in to see your accounts.' }), button));
}

async function showAccounts() {
  const accounts = await get('/accounts');
  const list = element('ul', { className: 'accounts' }, ...accounts.map(accountRow));
  const empty = element('p', { className: 'muted', textContent: 'You have no accounts yet. Open one to start.' });
  screen.replaceChildren(element('h1', { textContent: 'My accounts' }),
    accounts.length ? list : empty,
    element('div', { className: 'actions' }, openButton('CHEQUING'), openButton('SAVINGS')));
}

function accountRow(account) {
  const name = element('span', { className: 'name', textContent: kindOf(account.type) });
  if (account.status === 'FROZEN') {
    name.append(element('span', { className: 'frozen', textContent: 'Frozen' }));
  }
  return element('li', {},
    element('div', {}, name, element('div', { className: 'number muted', textContent: account.accountNumber })),
    element('span', { className: 'money', textContent: dollars(account.balanceCents) }));
}

function openButton(type) {
  const button = element('button', { className: 'quiet', textContent: `Open a ${kindOf(type).toLowerCase()} account` });
  button.onclick = () => run(button, async () => {
    const account = await post('/accounts', { type });
    await showAccounts();
    say(`Your new ${kindOf(type).toLowerCase()} account is ${account.accountNumber}.`);
  });
  return button;
}

function kindOf(type) {
  return type === 'SAVINGS' ? 'Savings' : 'Chequing';
}

/** Runs one action, with its button switched off meanwhile so that it cannot be pressed twice. */
async function run(button, action) {
  say('');
  if (button) {
    button.disabled = true;
  }
  try {
    await action();
  } catch (error) {
    showProblem(error);
  } finally {
    if (button) {
      button.disabled = false;
    }
  }
}

function showProblem(error) {
  if (error instanceof LoginEnded) {
    showWelcome();
  }
  if (error.code === 'FORBIDDEN') {
    screen.replaceChildren(element('p', { textContent: 'This site is for customers. Log out to change the user.' }));
    return;
  }
  // The browser's own message for a lost connection helps nobody.
  say(error instanceof TypeError ? 'The bank cannot be reached. Please try again.' : error.message, true);
}

document.getElementById('logout').onclick = logOut;
run(null, async () => {
  try {
    if (!await start()) {
      showWelcome();
      return;
    }
  } catch (error) {
    showWelcome();
    throw error;
  }
  document.getElementById('user-name').textContent = userName();
  document.getElementById('user').hidden = false;
  await showAccounts();
});
