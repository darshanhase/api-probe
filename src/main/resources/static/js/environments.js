/* ============================================================
   environments.js - environment selector, secret inputs and the
   environment manager modal.

   Talks to:
     GET/POST/PUT/DELETE /api/environments

   Security rules enforced here:
     - secret values typed by the user live ONLY in
       AppState.runtimeVariables (plain JS memory - never localStorage,
       never sent anywhere except with the next execute call)
     - the server strips secret values on save, so loading an
       environment always returns empty values for secret keys.
   ============================================================ */

window.EnvironmentsPanel = (() => {
  /** Variables of the environment currently being edited in the modal. */
  let editingId = null;
  let editingVars = [];

  const select = () => window.$('#environment-select');

  /* ------------------------- selector + secrets ------------------------ */

  async function refresh() {
    try {
      window.AppState.environments = await window.API.get('/api/environments');
      renderSelect();
      renderSecretsBar();
    } catch (error) {
      window.showToast(`Could not load environments: ${error.message}`);
    }
  }

  function renderSelect() {
    const current = String(window.AppState.activeEnvironmentId || '');
    const element = select();
    element.replaceChildren();

    const none = document.createElement('option');
    none.value = '';
    none.textContent = 'No environment';
    element.appendChild(none);

    window.AppState.environments.forEach((env) => {
      const option = document.createElement('option');
      option.value = String(env.id);
      option.textContent = env.name;
      element.appendChild(option);
    });

    element.value = current; // keep the selection across refreshes
    if (element.value !== current) {
      // selected environment was deleted
      window.AppState.activeEnvironmentId = null;
      window.AppState.runtimeVariables = {};
      element.value = '';
    }
  }

  /** Shows an input for every secret variable of the active environment. */
  function renderSecretsBar() {
    const bar = window.$('#secrets-bar');
    bar.replaceChildren();

    const env = activeEnvironment();
    const secrets = env ? env.variables.filter((v) => v.secret) : [];
    if (!env || secrets.length === 0) {
      bar.classList.add('hidden');
      window.updateResolvedUrlPreview && window.updateResolvedUrlPreview();
      return;
    }

    const label = document.createElement('span');
    label.textContent = 'Secrets (memory only):';
    bar.appendChild(label);

    secrets.forEach((variable) => {
      const wrap = document.createElement('label');
      const name = document.createElement('span');
      name.textContent = variable.name;
      const input = document.createElement('input');
      input.type = 'password';
      input.autocomplete = 'new-password';
      input.placeholder = 'enter value';
      input.value = window.AppState.runtimeVariables[variable.name] || '';
      input.setAttribute('aria-label', `Secret value for ${variable.name}`);
      input.addEventListener('input', () => {
        // Plain object in memory - never written to localStorage or the DB.
        window.AppState.runtimeVariables[variable.name] = input.value;
        window.updateResolvedUrlPreview && window.updateResolvedUrlPreview();
      });
      wrap.append(name, input);
      bar.appendChild(wrap);
    });

    bar.classList.remove('hidden');
    window.updateResolvedUrlPreview && window.updateResolvedUrlPreview();
  }

  function activeEnvironment() {
    const id = window.AppState.activeEnvironmentId;
    if (!id) return null;
    return window.AppState.environments.find((env) => String(env.id) === String(id)) || null;
  }

  function onSelectionChanged() {
    const value = select().value;
    window.AppState.activeEnvironmentId = value ? Number(value) : null;
    window.AppState.runtimeVariables = {}; // fresh memory for a new environment
    renderSecretsBar();
    window.updateResolvedUrlPreview && window.updateResolvedUrlPreview();
  }

  /* ------------------------ manager modal ------------------------------ */

  function openModal() {
    window.$('#environment-modal').classList.remove('hidden');
    renderEnvList();
    if (editingId === null) {
      startNewEnvironment();
    } else {
      loadIntoEditor(activeEnvironment() || window.AppState.environments[0]);
    }
  }

  function closeModal() {
    window.$('#environment-modal').classList.add('hidden');
  }

  function renderEnvList() {
    const list = window.$('#env-list');
    list.replaceChildren();

    if (window.AppState.environments.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'empty-state';
      empty.textContent = 'No environments yet.';
      list.appendChild(empty);
      return;
    }

    window.AppState.environments.forEach((env) => {
      const row = document.createElement('div');
      row.className = 'list-row' + (String(env.id) === String(editingId) ? ' active' : '');
      row.tabIndex = 0;
      const name = document.createElement('span');
      name.className = 'grow';
      name.textContent = env.name;
      row.appendChild(name);
      row.addEventListener('click', () => loadIntoEditor(env));
      row.addEventListener('keydown', (event) => { if (event.key === 'Enter') loadIntoEditor(env); });
      list.appendChild(row);
    });
  }

  function startNewEnvironment() {
    editingId = null;
    editingVars = [
      { name: '', value: '', secret: false },
      { name: '', value: '', secret: false }
    ];
    window.$('#env-name').value = '';
    renderVarRows();
    renderEnvList();
  }

  function loadIntoEditor(env) {
    if (!env) {
      startNewEnvironment();
      return;
    }
    editingId = env.id;
    // Deep copy so edits are not applied until "Save environment".
    editingVars = env.variables.map((v) => ({ ...v }));
    if (editingVars.length === 0) {
      editingVars.push({ name: '', value: '', secret: false });
    }
    window.$('#env-name').value = env.name;
    renderVarRows();
    renderEnvList();
  }

  function renderVarRows() {
    const container = window.$('#env-var-rows');
    container.replaceChildren();

    editingVars.forEach((variable, index) => {
      const row = document.createElement('div');
      row.className = 'kv-row';

      const enabled = document.createElement('span');
      enabled.className = 'kv-enabled';
      enabled.textContent = `${index + 1}.`;

      const key = document.createElement('input');
      key.className = 'kv-key';
      key.type = 'text';
      key.placeholder = 'variable name';
      key.value = variable.name;
      key.setAttribute('aria-label', 'Variable name');
      key.addEventListener('input', () => { variable.name = key.value; });

      const value = document.createElement('input');
      value.className = 'kv-value';
      value.type = 'text';
      value.placeholder = variable.secret ? 'value not stored' : 'value';
      value.value = variable.value || '';
      value.disabled = variable.secret; // secrets are never edited here
      value.setAttribute('aria-label', 'Variable value');
      value.addEventListener('input', () => { variable.value = value.value; });

      const secretLabel = document.createElement('label');
      secretLabel.className = 'secret-check';
      const secretCheck = document.createElement('input');
      secretCheck.type = 'checkbox';
      secretCheck.checked = variable.secret;
      secretCheck.addEventListener('change', () => {
        variable.secret = secretCheck.checked;
        variable.value = ''; // never keep a value for a secret
        renderVarRows();
      });
      secretLabel.append(secretCheck, document.createTextNode('secret'));

      const remove = document.createElement('button');
      remove.type = 'button';
      remove.className = 'kv-remove';
      remove.textContent = '×';
      remove.title = 'Remove variable';
      remove.setAttribute('aria-label', 'Remove variable');
      remove.addEventListener('click', () => {
        editingVars.splice(index, 1);
        renderVarRows();
      });

      row.append(enabled, key, value, secretLabel, remove);
      container.appendChild(row);
    });
  }

  async function saveEnvironment() {
    const name = window.$('#env-name').value.trim();
    if (!name) {
      window.showToast('Environment name is required.');
      return;
    }
    const variables = editingVars
      .filter((v) => v.name.trim())
      .map((v) => ({
        name: v.name.trim(),
        value: v.secret ? '' : (v.value || ''),
        secret: v.secret
      }));

    try {
      const payload = { name, variables };
      const saved = editingId
        ? await window.API.put(`/api/environments/${editingId}`, payload)
        : await window.API.post('/api/environments', payload);
      editingId = saved.id;
      await refresh();
      renderEnvList();
      loadIntoEditor(saved);
      window.showToast(`Environment "${saved.name}" saved`, 'warn');
    } catch (error) {
      window.showToast(error.message);
    }
  }

  async function deleteEnvironment() {
    if (editingId === null) {
      startNewEnvironment();
      return;
    }
    const env = window.AppState.environments.find((e) => String(e.id) === String(editingId));
    if (!confirm(`Delete environment "${env ? env.name : editingId}"?`)) return;
    try {
      await window.API.del(`/api/environments/${editingId}`);
      editingId = null;
      await refresh();
      startNewEnvironment();
      window.showToast('Environment deleted', 'warn');
    } catch (error) {
      window.showToast(error.message);
    }
  }

  function init() {
    select().addEventListener('change', onSelectionChanged);
    window.$('#manage-environments-btn').addEventListener('click', openModal);
    window.$('#env-close-btn').addEventListener('click', closeModal);
    window.$('#env-new-btn').addEventListener('click', startNewEnvironment);
    window.$('#env-add-var-btn').addEventListener('click', () => {
      editingVars.push({ name: '', value: '', secret: false });
      renderVarRows();
    });
    window.$('#env-save-btn').addEventListener('click', saveEnvironment);
    window.$('#env-delete-btn').addEventListener('click', deleteEnvironment);
  }

  return { init, refresh };
})();
