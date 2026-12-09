/* ============================================================
   history.js - request history panel

   Talks to:
     GET    /api/history?page=&size=&method=&status=&url=&sort=
     GET    /api/history/{id}
     DELETE /api/history/{id}
     DELETE /api/history
   ============================================================ */

window.HistoryPanel = (() => {
  let searchTimer = null;

  function listContainer() { return window.$('#history-list'); }

  /** Fetches the current page and renders it. */
  async function refresh() {
    const state = window.AppState;
    const params = new URLSearchParams();
    params.set('page', state.historyPage);
    params.set('size', state.historyPageSize);
    params.set('sort', window.$('#history-sort').value || 'executedAt');

    const urlSearch = window.$('#history-search').value.trim();
    const method = window.$('#history-method').value;
    const status = window.$('#history-status').value.trim();
    if (urlSearch) params.set('url', urlSearch);
    if (method) params.set('method', method);
    if (status) params.set('status', status);

    try {
      const page = await window.API.get(`/api/history?${params.toString()}`);
      render(page);
    } catch (error) {
      window.showToast(`Could not load history: ${error.message}`);
    }
  }

  function render(page) {
    const container = listContainer();
    container.replaceChildren();

    if (!page.content || page.content.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'empty-state';
      empty.textContent = page.totalElements === 0
        ? 'No requests executed yet.'
        : 'No history matches the current filters.';
      container.appendChild(empty);
    } else {
      page.content.forEach((entry) => container.appendChild(renderRow(entry)));
    }

    // pager (pages are zero-based on the server, one-based for humans)
    window.setText(window.$('#history-page-info'),
      `Page ${page.page + 1} of ${Math.max(page.totalPages, 1)}`);
    window.$('#history-prev').disabled = page.page <= 0;
    window.$('#history-next').disabled = page.page >= page.totalPages - 1;
  }

  function renderRow(entry) {
    const row = document.createElement('div');
    row.className = 'list-row';
    row.tabIndex = 0;
    row.title = 'Click to open this request configuration';

    const badge = document.createElement('span');
    badge.className = `method-badge method-${entry.method}`;
    badge.textContent = entry.method;

    const middle = document.createElement('div');
    middle.className = 'grow';

    const url = document.createElement('div');
    url.className = 'history-url';
    url.textContent = entry.url;

    const meta = document.createElement('div');
    meta.className = 'history-meta';
    const status = entry.statusCode !== null && entry.statusCode !== undefined
      ? String(entry.statusCode)
      : 'FAILED';
    meta.textContent = `${status} · ${entry.responseTimeMs ?? '?'} ms · ${entry.executedAt}`;

    middle.append(url, meta);

    const removeBtn = document.createElement('button');
    removeBtn.type = 'button';
    removeBtn.className = 'row-btn danger';
    removeBtn.textContent = '×';
    removeBtn.title = 'Delete this history record';
    removeBtn.setAttribute('aria-label', 'Delete history record');
    removeBtn.addEventListener('click', async (event) => {
      event.stopPropagation();
      if (!confirm('Delete this history record?')) return;
      try {
        await window.API.del(`/api/history/${entry.id}`);
        await refresh();
      } catch (error) {
        window.showToast(error.message);
      }
    });

    row.append(badge, middle, removeBtn);
    row.addEventListener('click', () => open(entry.id));
    row.addEventListener('keydown', (event) => {
      if (event.key === 'Enter') open(entry.id);
    });
    return row;
  }

  /** Loads a full history record into the workspace (and shows its response). */
  async function open(id) {
    try {
      const detail = await window.API.get(`/api/history/${id}`);
      window.applyHistoryDetail(detail);
    } catch (error) {
      window.showToast(`Could not open history record: ${error.message}`);
    }
  }

  async function clearAll() {
    if (!confirm('Clear the complete request history? This cannot be undone.')) return;
    try {
      await window.API.del('/api/history');
      window.AppState.historyPage = 0;
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  /** Wires up inputs and buttons (called once by app.js). */
  function init() {
    window.$('#history-search').addEventListener('input', () => {
      // debounce: wait until the user stops typing before hitting the server
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        window.AppState.historyPage = 0;
        refresh();
      }, 300);
    });

    window.$('#history-method').addEventListener('change', () => {
      window.AppState.historyPage = 0;
      refresh();
    });
    window.$('#history-status').addEventListener('input', () => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        window.AppState.historyPage = 0;
        refresh();
      }, 300);
    });
    window.$('#history-sort').addEventListener('change', () => {
      window.AppState.historyPage = 0;
      refresh();
    });
    window.$('#history-prev').addEventListener('click', () => {
      if (window.AppState.historyPage > 0) {
        window.AppState.historyPage -= 1;
        refresh();
      }
    });
    window.$('#history-next').addEventListener('click', () => {
      window.AppState.historyPage += 1;
      refresh();
    });
    window.$('#clear-history-btn').addEventListener('click', clearAll);
  }

  return { init, refresh };
})();
