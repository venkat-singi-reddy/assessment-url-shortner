const API = 'api/v1/links';
const PAGE_SIZE = 10;

const $ = (id) => document.getElementById(id);
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const formatDate = (iso, fallback = 'Never') => (iso ? dateFormat.format(new Date(iso)) : fallback);

let page = 0;

/** Calls the API and turns a problem document into an Error with a readable message. */
async function api(path, method = 'GET', body) {
  let response;
  try {
    response = await fetch(API + path, {
      method,
      headers: body ? { 'Content-Type': 'application/json' } : {},
      body: body && JSON.stringify(body),
    });
  } catch {
    throw new Error('The server cannot be reached. Check your connection and try again.');
  }
  if (response.status === 204) return null;
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const fields = { url: 'URL', customCode: 'Custom code', expiresAt: 'Expiry' };
    const details = Object.entries(data.errors ?? {}).map(([field, text]) => `${fields[field] ?? field} ${text}`);
    throw new Error(details.join('. ') || data.detail || `Request failed (${response.status})`);
  }
  return data;
}

// All text goes in through textContent, so a URL can never be interpreted as HTML.
function element(tag, text, properties = {}) {
  const node = Object.assign(document.createElement(tag), properties);
  if (text !== undefined) node.textContent = text;
  return node;
}

function link(url) {
  return element('a', url, { href: url, target: '_blank', rel: 'noopener noreferrer' });
}

function showError(id, message) {
  $(id).textContent = message ?? '';
  $(id).hidden = !message;
}

/** datetime-local has no time zone, so convert between the browser's local time and ISO. */
const toIso = (local) => (local ? new Date(local).toISOString() : null);
function toLocalInput(iso) {
  if (!iso) return '';
  const date = new Date(iso);
  return new Date(date - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

// ---- list ----

async function loadLinks() {
  try {
    const result = await api(`?page=${page}&size=${PAGE_SIZE}`);
    if (result.items.length === 0 && page > 0) {
      page = Math.max(0, result.totalPages - 1);
      return loadLinks();
    }
    showError('list-error');
    renderList(result);
  } catch (error) {
    showError('list-error', error.message);
  }
}

function renderList({ items, totalItems, totalPages }) {
  $('total').textContent = totalItems ? `(${totalItems})` : '';
  $('empty').hidden = totalItems > 0;
  $('links').hidden = totalItems === 0;
  $('links').tBodies[0].replaceChildren(...items.map(row));
  $('pager').hidden = totalPages < 2;
  $('page-label').textContent = `Page ${page + 1} of ${totalPages}`;
  $('previous').disabled = page === 0;
  $('next').disabled = page + 1 >= totalPages;
}

function row(item) {
  const cell = (label, content, className = '') => {
    const td = element('td', undefined, { className });
    td.dataset.label = label;
    td.append(content);
    return td;
  };
  const action = (label, handler) => {
    const button = element('button', label, { type: 'button', onclick: handler });
    button.setAttribute('aria-label', `${label} ${item.code}`);
    return button;
  };
  const actions = element('div', undefined, { className: 'row-actions' });
  actions.append(
    action('View', () => openView(item)),
    action('Edit', () => openEdit(item)),
    action('Delete', () => openDelete(item)),
  );
  const tr = element('tr');
  tr.append(
    cell('Short URL', link(item.shortUrl)),
    cell('Created', formatDate(item.createdAt)),
    cell('Expires', item.expired ? 'Expired' : formatDate(item.expiresAt)),
    cell('Clicks', String(item.clicks), 'number'),
    cell('Actions', actions),
  );
  return tr;
}

$('previous').onclick = () => { page--; loadLinks(); };
$('next').onclick = () => { page++; loadLinks(); };

// ---- create ----

$('create-form').onsubmit = async (event) => {
  event.preventDefault();
  const urls = $('urls').value.split('\n').map((line) => line.trim()).filter(Boolean);
  const customCode = $('custom-code').value || null;
  const results = $('create-results');
  results.replaceChildren();
  if (customCode && urls.length > 1) {
    results.append(element('li', 'A custom code works with one URL only.', { className: 'error' }));
    return;
  }

  const submit = event.submitter;
  if (submit) submit.disabled = true;
  const failed = [];
  for (const url of urls) {
    const item = element('li');
    try {
      const created = await api('', 'POST', { url, customCode, expiresAt: toIso($('expires').value) });
      item.append('Created ', link(created.shortUrl));
    } catch (error) {
      failed.push(url);
      item.className = 'error';
      item.textContent = `${url}: ${error.message}`;
    }
    results.append(item);
  }
  if (submit) submit.disabled = false;

  // Failed lines stay in the box, ready to be corrected.
  if (failed.length) $('urls').value = failed.join('\n');
  else $('create-form').reset();
  if (failed.length < urls.length) page = 0;
  await loadLinks();
};

// ---- view: the only place that shows the original URL ----

async function openView({ id }) {
  try {
    const [detail, stats] = await Promise.all([api(`/${id}`), api(`/${id}/analytics`)]);
    $('view-short').replaceChildren(link(detail.shortUrl));
    $('view-original').replaceChildren(link(detail.originalUrl));
    $('view-created').textContent = formatDate(detail.createdAt);
    $('view-updated').textContent = formatDate(detail.updatedAt);
    $('view-expires').textContent = formatDate(detail.expiresAt) + (detail.expired ? ' (expired)' : '');
    $('view-clicks').textContent = stats.totalClicks;
    $('view-days').replaceChildren(...stats.days.map(({ date, clicks }) => {
      const day = element('li');
      day.append(element('time', date.slice(5), { dateTime: date }), String(clicks));
      return day;
    }));
    $('view-referrers').replaceChildren(...(stats.topReferrers.length
      ? stats.topReferrers.map(({ host, clicks }) => element('li', `${host}: ${clicks}`))
      : [element('li', 'No clicks yet')]));
    $('view-dialog').showModal();
  } catch (error) {
    showError('list-error', error.message);
  }
}

// ---- edit ----

function openEdit(item) {
  $('edit-code').textContent = item.code;
  $('edit-url').value = '';
  $('edit-expires').value = toLocalInput(item.expiresAt);
  const expiryBefore = $('edit-expires').value;
  showError('edit-error');
  $('edit-form').onsubmit = async (event) => {
    event.preventDefault();
    const expiry = $('edit-expires').value;
    try {
      await api(`/${item.id}`, 'PATCH', {
        url: $('edit-url').value || null,
        expiresAt: expiry !== expiryBefore ? toIso(expiry) : null,
        clearExpiry: expiry === '' && expiryBefore !== '',
        version: item.version,
      });
      $('edit-dialog').close();
      await loadLinks();
    } catch (error) {
      showError('edit-error', error.message);
    }
  };
  $('edit-dialog').showModal();
}

// ---- delete ----

function openDelete(item) {
  $('delete-code').textContent = item.code;
  showError('delete-error');
  $('delete-confirm').onclick = async () => {
    try {
      await api(`/${item.id}`, 'DELETE');
      $('delete-dialog').close();
      await loadLinks();
    } catch (error) {
      showError('delete-error', error.message);
    }
  };
  $('delete-dialog').showModal();
}

document.querySelectorAll('[data-close]').forEach((button) => {
  button.onclick = () => button.closest('dialog').close();
});

loadLinks();
