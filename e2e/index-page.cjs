// Drives the index page in a real browser and saves the screenshots used in the documentation.
// Needs an application with an empty database, see "Browser test" in README.md.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');

const BASE = process.env.BASE_URL ?? 'http://localhost:8080';
const SHOTS = path.join(__dirname, '..', 'docs', 'screenshots');

async function main() {
  const existing = await (await fetch(`${BASE}/api/v1/links`)).json();
  assert.equal(existing.totalItems, 0, 'Start the application with an empty database first');

  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1100, height: 800 }, deviceScaleFactor: 2, colorScheme: 'light' });
  const problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  page.on('console', (message) => {
    // Refused requests are part of this test; everything else is a defect.
    if (message.type() === 'error' && !message.text().includes('the server responded with a status of 4')) {
      problems.push(message.text());
    }
  });
  const shot = (name) => page.screenshot({ path: path.join(SHOTS, `${name}.png`) });
  const rows = page.locator('#links tbody tr');
  const row = (code) => rows.filter({ hasText: code });

  await page.goto(BASE);
  await page.getByText('No short URLs yet').waitFor();

  // Several URLs at once; the invalid one is reported and stays in the box.
  await page.getByLabel('URLs, one per line').fill(
    'https://docs.spring.io/spring-boot/reference/index.html\nftp://example.com/file\nhttps://openjdk.org/projects/jdk/21/');
  await page.getByRole('button', { name: 'Shorten' }).click();
  await page.locator('#create-results li').nth(2).waitFor();
  assert.match(await page.locator('#create-results li.error').innerText(), /ftp:.*must start with http/);
  assert.equal(await page.getByLabel('URLs, one per line').inputValue(), 'ftp://example.com/file');
  await rows.nth(1).waitFor();
  await shot('01-shorten-many-urls');

  await page.getByLabel('URLs, one per line').fill('https://www.h2database.com/html/main.html?from=demo');
  await page.getByLabel('Custom code').fill('h2-docs');
  await page.getByRole('button', { name: 'Shorten' }).click();
  await row('h2-docs').waitFor();

  // The list does not contain the original URL, neither on screen nor in the response.
  assert.doesNotMatch(await page.locator('#links').innerHTML(), /h2database\.com/);
  assert.doesNotMatch(await (await fetch(`${BASE}/api/v1/links`)).text(), /h2database\.com/);

  // Visits show up as clicks.
  for (const referer of ['https://news.example/story', 'https://news.example/other', undefined]) {
    const answer = await fetch(`${BASE}/h2-docs`, { redirect: 'manual', headers: referer ? { referer } : {} });
    assert.equal(answer.status, 302);
    assert.equal(answer.headers.get('location'), 'https://www.h2database.com/html/main.html?from=demo');
  }
  await page.waitForTimeout(500);
  await page.reload();
  await row('h2-docs').waitFor();
  assert.equal(await row('h2-docs').locator('td.number').innerText(), '3');
  await shot('02-list');

  await page.getByRole('button', { name: 'View h2-docs' }).click();
  const view = page.locator('#view-dialog');
  await view.getByText('https://www.h2database.com/html/main.html?from=demo').waitFor();
  await view.getByText('news.example: 2').waitFor();
  await shot('03-view-shows-original-url');
  await view.getByRole('button', { name: 'Close' }).click();

  // Edit: a bad URL is refused, a good one is saved, the short code stays.
  await page.getByRole('button', { name: 'Edit h2-docs' }).click();
  const edit = page.locator('#edit-dialog');
  assert.equal(await edit.getByLabel('New original URL').inputValue(), '');
  await edit.getByLabel('New original URL').fill('https://user:secret@example.com');
  await edit.getByRole('button', { name: 'Save' }).click();
  await edit.getByText('must not contain a user name').waitFor();
  await edit.getByLabel('New original URL').fill('https://www.h2database.com/html/features.html');
  await edit.getByLabel('Expires').fill('2099-12-31T12:00');
  await shot('04-edit');
  await edit.getByRole('button', { name: 'Save' }).click();
  await edit.waitFor({ state: 'hidden' });
  await row('2099').waitFor();
  const moved = await fetch(`${BASE}/h2-docs`, { redirect: 'manual' });
  assert.equal(moved.headers.get('location'), 'https://www.h2database.com/html/features.html');

  // Delete: Cancel keeps the link, Delete removes it.
  await page.getByRole('button', { name: 'Delete h2-docs' }).click();
  const remove = page.locator('#delete-dialog');
  await shot('05-delete');
  await remove.getByRole('button', { name: 'Cancel' }).click();
  assert.equal(await row('h2-docs').count(), 1);
  await page.getByRole('button', { name: 'Delete h2-docs' }).click();
  await remove.getByRole('button', { name: 'Delete' }).click();
  await row('h2-docs').waitFor({ state: 'detached' });
  assert.equal((await fetch(`${BASE}/h2-docs`)).status, 404);

  await page.setViewportSize({ width: 390, height: 800 });
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  assert.ok(overflow <= 0, `page is ${overflow}px too wide on a phone`);
  await shot('06-phone');

  await page.setViewportSize({ width: 1100, height: 800 });
  await page.goto(`${BASE}/swagger-ui/index.html`);
  await page.getByText('/api/v1/links/{id}/analytics').waitFor();
  await shot('07-api-reference');

  assert.deepEqual(problems, []);
  await browser.close();
  console.log('Index page test passed');
}

main().catch((error) => {
  console.error(error);
  process.exit(1);
});
