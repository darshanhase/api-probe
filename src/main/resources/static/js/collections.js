/* ============================================================
   collections.js - sidebar collections + saved requests + save modal

   Talks to:
     GET/POST         /api/collections
     PUT/DELETE       /api/collections/{id}
     GET/POST         /api/collections/{id}/requests
     GET/PUT/DELETE   /api/saved-requests/{id}
   ============================================================ */

window.CollectionsPanel = (() => {
  /** Collections currently expanded in the sidebar. */
  const expanded = new Set();

  const listContainer = () => window.$('#collections-list');

  /* ------------------------- sidebar rendering ------------------------- */

  async function refresh() {
    try {
      window.AppState.collections = await window.API.get('/api/collections');
      render();
      window.populateSaveCollectionSelect();
    } catch (error) {
      window.showToast(`Could not load collections: ${error.message}`);
    }
  }

  function render() {
    const container = listContainer();
    container.replaceChildren();

    const collections = window.AppState.collections;
    if (collections.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'empty-state';
      empty.textContent = 'No collections yet. Create one with "+ New".';
      container.appendChild(empty);
      return;
    }

    collections.forEach((collection) => {
      container.appendChild(renderCollection(collection));
      if (expanded.has(String(collection.id))) {
        container.appendChild(renderChildrenPlaceholder(collection.id));
        loadRequests(collection.id);
      }
    });
  }

  function renderCollection(collection) {
    const row = document.createElement('div');
    row.className = 'list-row';
    row.tabIndex = 0;

    const caret = document.createElement('span');
    caret.textContent = expanded.has(String(collection.id)) ? '▾' : '▸';

    const name = document.createElement('span');
    name.className = 'grow collection-head';
    name.textContent = collection.name;
    name.title = collection.description || collection.name;

    const actions = document.createElement('span');
    actions.className = 'row-actions';
    actions.append(
      smallButton('✎', 'Rename collection', () => renameCollection(collection)),
      smallButton('✕', 'Delete collection (and its saved requests)', () => deleteCollection(collection))
    );

    row.append(caret, name, actions);

    const toggle = () => {
      const key = String(collection.id);
      if (expanded.has(key)) expanded.delete(key); else expanded.add(key);
      render();
    };
    row.addEventListener('click', toggle);
    row.addEventListener('keydown', (event) => { if (event.key === 'Enter') toggle(); });
    return row;
  }

  function renderChildrenPlaceholder(collectionId) {
    const holder = document.createElement('div');
    holder.id = `collection-requests-${collectionId}`;
    holder.style.display = 'flex';
    holder.style.flexDirection = 'column';
    holder.style.gap = '2px';
    const loading = document.createElement('p');
    loading.className = 'empty-state';
    loading.style.paddingLeft = '1rem';
    loading.textContent = 'Loading...';
    holder.appendChild(loading);
    return holder;
  }

  /** Loads saved requests of one collection into its placeholder div. */
  async function loadRequests(collectionId) {
    try {
      const requests = await window.API.get(`/api/collections/${collectionId}/requests`);
      const holder = window.$(`#collection-requests-${collectionId}`);
      if (!holder) return; // collapsed again while the request was in flight
      holder.replaceChildren();

      if (requests.length === 0) {
        const empty = document.createElement('p');
        empty.className = 'empty-state';
        empty.style.paddingLeft = '1.1rem';
        empty.textContent = 'No saved requests.';
        holder.appendChild(empty);
        return;
      }
      requests.forEach((saved) => holder.appendChild(renderSavedRequest(saved)));
    } catch (error) {
      window.showToast(error.message);
    }
  }

  function renderSavedRequest(saved) {
    const row = document.createElement('div');
    row.className = 'list-row saved-request-row';
    row.tabIndex = 0;
    row.title = 'Click to load this request into the workspace';

    const badge = document.createElement('span');
    badge.className = `method-badge method-${saved.method}`;
    badge.textContent = saved.method;

    const name = document.createElement('span');
    name.className = 'grow';
    name.textContent = saved.name;

    const actions = document.createElement('span');
    actions.className = 'row-actions';
    actions.append(
      smallButton('▶', 'Execute this saved request', (event) => {
        event.stopPropagation();
        window.loadSavedRequest(saved);
        window.sendCurrentRequest();
      }),
      smallButton('↑', 'Overwrite with the current workspace configuration', async (event) => {
        event.stopPropagation();
        await updateSavedRequest(saved);
      }),
      smallButton('✕', 'Delete saved request', async (event) => {
        event.stopPropagation();
        await deleteSavedRequest(saved);
      })
    );

    row.append(badge, name, actions);
    row.addEventListener('click', () => window.loadSavedRequest(saved));
    row.addEventListener('keydown', (event) => { if (event.key === 'Enter') window.loadSavedRequest(saved); });
    return row;
  }

  function smallButton(text, title, onClick) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'row-btn';
    button.textContent = text;
    button.title = title;
    button.setAttribute('aria-label', title);
    button.addEventListener('click', onClick);
    return button;
  }

  /* ------------------------- collection CRUD --------------------------- */

  async function createCollection() {
    const name = prompt('Collection name:');
    if (!name || !name.trim()) return;
    try {
      const created = await window.API.post('/api/collections', {
        name: name.trim(),
        description: ''
      });
      expanded.add(String(created.id));
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  async function renameCollection(collection) {
    const name = prompt('New collection name:', collection.name);
    if (!name || !name.trim()) return;
    try {
      await window.API.put(`/api/collections/${collection.id}`, {
        name: name.trim(),
        description: collection.description || ''
      });
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  async function deleteCollection(collection) {
    const ok = confirm(
      `Delete collection "${collection.name}"?\n\nAll saved requests inside it will be deleted too.`);
    if (!ok) return;
    try {
      await window.API.del(`/api/collections/${collection.id}`);
      expanded.delete(String(collection.id));
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  /* --------------------- saved request operations ---------------------- */

  /** Puts a saved request into the workspace builder. */
  function loadSaved(saved) {
    const r = window.AppState.request;
    r.method = saved.method;
    r.url = saved.url || '';
    r.headers = (saved.headers && saved.headers.length)
      ? saved.headers : [{ key: '', value: '', enabled: true }];
    r.queryParams = (saved.queryParams && saved.queryParams.length)
      ? saved.queryParams : [{ key: '', value: '', enabled: true }];
    r.bodyType = saved.bodyType || 'NONE';
    r.body = saved.requestBody || '';
    r.formFields = (saved.formFields && saved.formFields.length)
      ? saved.formFields : [{ key: '', value: '', enabled: true }];
    r.auth = saved.auth || { type: 'NONE' };
    r.assertions = saved.assertions || [];

    window.refreshWorkspaceFromState(saved.name);
    window.showToast(`Loaded "${saved.name}"`, 'warn');
  }

  async function updateSavedRequest(saved) {
    const payload = window.buildExecutePayload({ forSaving: true });
    payload.name = saved.name;
    try {
      await window.API.put(`/api/saved-requests/${saved.id}`, payload);
      window.showToast(`Updated "${saved.name}"`, 'warn');
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  async function deleteSavedRequest(saved) {
    if (!confirm(`Delete saved request "${saved.name}"?`)) return;
    try {
      await window.API.del(`/api/saved-requests/${saved.id}`);
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  /* --------------------------- save modal ------------------------------ */

  function openSaveModal() {
    const modal = window.$('#save-modal');
    modal.classList.remove('hidden');
    window.$('#save-request-name').value = '';
    window.populateSaveCollectionSelect();
    window.$('#save-request-name').focus();
  }

  function closeSaveModal() {
    window.$('#save-modal').classList.add('hidden');
  }

  async function confirmSave() {
    const name = window.$('#save-request-name').value.trim();
    const collectionId = Number(window.$('#save-collection-select').value);
    if (!name) {
      window.showToast('Please enter a name for the request.');
      return;
    }
    if (!collectionId) {
      window.showToast('Please create a collection first.');
      return;
    }

    const payload = window.buildExecutePayload({ forSaving: true });
    payload.name = name;
    try {
      await window.API.post(`/api/collections/${collectionId}/requests`, payload);
      closeSaveModal();
      window.showToast(`Saved "${name}"`, 'warn');
      expanded.add(String(collectionId));
      await refresh();
    } catch (error) {
      window.showToast(error.message);
    }
  }

  function init() {
    window.$('#new-collection-btn').addEventListener('click', createCollection);
    window.$('#save-request-btn').addEventListener('click', openSaveModal);
    window.$('#save-modal-cancel').addEventListener('click', closeSaveModal);
    window.$('#save-modal-confirm').addEventListener('click', confirmSave);
    // Enter inside the name field confirms the dialog.
    window.$('#save-request-name').addEventListener('keydown', (event) => {
      if (event.key === 'Enter') confirmSave();
    });
  }

  return { init, refresh, loadSaved };
})();
