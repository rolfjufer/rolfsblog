// Screenshots of Keycloak's admin console: the SSO session of alice before and after the
// RP-initiated logout. Needs the Keycloak of ../compose.yaml on port 8080.
// Usage: node keycloak-sessions.js <output dir>
const { chromium } = require('playwright-core');
const crypto = require('node:crypto');

const KC = 'http://localhost:8080';
const REALM = KC + '/realms/eduplanner';
const APP = 'http://127.0.0.1:65530'; // nothing listens here: no request reaches a real app
const REDIRECT = APP + '/login/oauth2/code/keycloak';

async function registerTestRedirect() {
  // Only in this Keycloak, until docker compose down: allow the unused address as redirect and
  // logout target.
  const admin = await (await fetch(KC + '/realms/master/protocol/openid-connect/token', {
    method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ grant_type: 'password', client_id: 'admin-cli', username: 'admin', password: 'admin' }),
  })).json();
  const auth = { Authorization: 'Bearer ' + admin.access_token };
  const [client] = await (await fetch(KC + '/admin/realms/eduplanner/clients?clientId=eduplanner-bff', { headers: auth })).json();
  client.redirectUris = [...new Set([...client.redirectUris, REDIRECT])];
  client.attributes['post.logout.redirect.uris'] += '##' + APP + '/';
  const put = await fetch(KC + '/admin/realms/eduplanner/clients/' + client.id, {
    method: 'PUT', headers: { ...auth, 'Content-Type': 'application/json' }, body: JSON.stringify(client),
  });
  if (put.status !== 204) throw new Error('client update ' + put.status);
}
const OUT = process.argv[2];
const CLIP = { x: 0, y: 29, width: 1200, height: 400 }; // below the banner about the temporary admin

(async () => {
  await registerTestRedirect();
  const browser = await chromium.launch({ channel: 'chrome', headless: true });

  // Alice's browser: the code flow of the BFF, with PKCE. The app itself does not run here.
  const user = await browser.newContext();
  let code;
  user.on('request', (request) => {
    if (request.url().startsWith(APP)) code = new URL(request.url()).searchParams.get('code') || code;
  });
  const verifier = crypto.randomBytes(32).toString('base64url');
  const challenge = crypto.createHash('sha256').update(verifier).digest('base64url');
  const page = await user.newPage();
  await page.goto(REALM + '/protocol/openid-connect/auth?' + new URLSearchParams({
    client_id: 'eduplanner-bff', response_type: 'code', scope: 'openid', redirect_uri: REDIRECT,
    code_challenge: challenge, code_challenge_method: 'S256', state: 's', nonce: 'n',
  }));
  await page.fill('#username', 'alice');
  await page.fill('#password', 'alice');
  await Promise.all([page.waitForRequest((r) => r.url().startsWith(APP)), page.click('#kc-login')]);

  const tokens = await (await fetch(REALM + '/protocol/openid-connect/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code', code, redirect_uri: REDIRECT, code_verifier: verifier,
      client_id: 'eduplanner-bff', client_secret: 'eduplanner-bff-secret',
    }),
  })).json();
  if (!tokens.id_token) throw new Error('no id_token: ' + JSON.stringify(tokens));

  // The admin's view.
  const admin = await browser.newContext({ viewport: { width: 1200, height: 430 }, deviceScaleFactor: 2 });
  const console_ = await admin.newPage();
  await console_.goto(KC + '/admin/master/console/#/eduplanner/sessions');
  await console_.fill('#username', 'admin');
  await console_.fill('#password', 'admin');
  await console_.click('[type=submit]');
  await console_.getByText('alice').first().waitFor();
  await console_.waitForTimeout(1500);
  await console_.screenshot({ path: OUT + '/abb-2a-keycloak-vorher.png', clip: CLIP });

  // RP-initiated logout as a top-level navigation, with id_token_hint.
  const logout = REALM + '/protocol/openid-connect/logout?' + new URLSearchParams({
    id_token_hint: tokens.id_token, post_logout_redirect_uri: APP + '/',
  });
  const back = page.waitForRequest((r) => r.url().startsWith(APP));
  await page.goto(logout).catch(() => {}); // the return address does not answer
  console.log('Keycloak sent the browser back to', (await back).url());

  await console_.reload({ waitUntil: 'networkidle' });
  await console_.getByRole('heading', { name: 'No sessions' }).waitFor();
  await console_.getByText('alice').waitFor({ state: 'detached' });
  await console_.waitForTimeout(1500);
  await console_.screenshot({ path: OUT + '/abb-2b-keycloak-nachher.png', clip: CLIP });
  await browser.close();
})().catch((e) => { console.error(e); process.exit(1); });
