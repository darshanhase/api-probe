/* ============================================================
   app.js - workspace controller
   Owns: request builder rendering, tabs, sending requests,
   response rendering, theme, and application start-up.

   Loaded last: it calls init() on the other modules.
   ============================================================ */

(() => {
  const state = window.AppState;

  /* ================================================================
     Ready-made example requests
     These target FreeAPI.app, a free public API with no key or sign-up.
     Loading one only fills the editor - nothing is sent until "Send".
     ================================================================ */

  const FREEAPI_BASE = 'https://prod-main-api-704464-00tre1p1erm.compute.instacloud-edge.com/api/v1';

  function emptyAuth() {
    return {
      type: 'NONE', token: '', username: '', password: '',
      keyName: '', keyValue: '', keyLocation: 'HEADER'
    };
  }

  /** Base shape of an editable request; each example overrides a few fields. */
  function exampleRequest(overrides) {
    return {
      method: 'GET',
      url: '',
      headers: [],
      queryParams: [],
      bodyType: 'NONE',
      body: '',
      formFields: [],
      auth: emptyAuth(),
      assertions: [{ type: 'STATUS_EQUALS', expected: 200, field: '' }],
      storePayloads: false,
      ...overrides
    };
  }

  /** GET one FreeAPI public endpoint with the common success checks. */
  function publicDataExample(path, extraAssertions = []) {
    return exampleRequest({
      url: `${FREEAPI_BASE}${path}`,
      assertions: [
        { type: 'STATUS_EQUALS', expected: 200, field: '' },
        { type: 'JSON_FIELD_EQUALS', expected: true, field: 'success' },
        ...extraAssertions,
        { type: 'HEADER_EXISTS', expected: 'content-type', field: '' }
      ]
    });
  }

  const EXAMPLES = {
    'freeapi-quote': publicDataExample('/public/quotes/quote/random'),

    'freeapi-joke': publicDataExample('/public/randomjokes/joke/random', [
      { type: 'BODY_CONTAINS', expected: 'joke', field: '' }
    ]),

    'freeapi-product': publicDataExample('/public/randomproducts/product/random', [
      { type: 'BODY_CONTAINS', expected: 'product', field: '' }
    ]),

    'freeapi-meal': publicDataExample('/public/meals/meal/random', [
      { type: 'BODY_CONTAINS', expected: 'Meal fetched successfully', field: '' }
    ]),

    'freeapi-dog': publicDataExample('/public/dogs/dog/random'),

    'freeapi-cat': publicDataExample('/public/cats/cat/random'),

    'freeapi-stock': publicDataExample('/public/stocks/stock/random', [
      { type: 'BODY_CONTAINS', expected: 'Stock fetched successfully', field: '' }
    ]),

    'freeapi-random-user': publicDataExample('/public/randomusers/user/random'),

    'freeapi-users': exampleRequest({
      url: `${FREEAPI_BASE}/public/randomusers`,
      queryParams: [
        { key: 'page', value: '1', enabled: true },
        { key: 'limit', value: '3', enabled: true }
      ],
      assertions: [
        { type: 'STATUS_EQUALS', expected: 200, field: '' },
        { type: 'JSON_FIELD_EQUALS', expected: true, field: 'success' },
        { type: 'JSON_FIELD_EQUALS', expected: 1, field: 'data.page' },
        { type: 'HEADER_EXISTS', expected: 'content-type', field: '' }
      ]
    }),

    'freeapi-books': exampleRequest({
      url: `${FREEAPI_BASE}/public/books`,
      queryParams: [
        { key: 'page', value: '1', enabled: true },
        { key: 'limit', value: '2', enabled: true }
      ],
      assertions: [
        { type: 'STATUS_EQUALS', expected: 200, field: '' },
        { type: 'JSON_FIELD_EQUALS', expected: 2, field: 'data.limit' },
        { type: 'RESPONSE_TIME_BELOW', expected: 5000, field: '' }
      ]
    }),

    'freeapi-youtube': exampleRequest({
      url: `${FREEAPI_BASE}/public/youtube/videos`,
      queryParams: [
        { key: 'page', value: '1', enabled: true },
        { key: 'limit', value: '2', enabled: true }
      ],
      assertions: [
        { type: 'STATUS_EQUALS', expected: 200, field: '' },
        { type: 'JSON_FIELD_EQUALS', expected: true, field: 'success' },
        { type: 'JSON_FIELD_EQUALS', expected: 1, field: 'data.page' },
        { type: 'JSON_FIELD_EQUALS', expected: 2, field: 'data.limit' }
      ]
    })
  };

  function loadExample(key) {
    const example = EXAMPLES[key];
    if (!example) return;

    // Deep copy so editing the workspace never mutates the preset itself.
    state.request = JSON.parse(JSON.stringify(example));
    refreshWorkspaceFromState();
    resetResponseArea();
    window.showToast('Example loaded. Press Send to execute it.', 'warn');
  }

  /* ================================================================
     Key/value row editors (params, headers, form data)
     ================================================================ */

  function renderKeyValues(container, rows, onChange) {
    container.replaceChildren();

    rows.forEach((row, index) => {
      const line = document.createElement('div');
      line.className = 'kv-row';

      const enabled = document.createElement('input');
      enabled.type = 'checkbox';
      enabled.className = 'kv-enabled';
      enabled.checked = row.enabled !== false;
      enabled.title = 'Enable this row';
      enabled.setAttribute('aria-label', 'Row enabled');
      enabled.addEventListener('change', () => {
        row.enabled = enabled.checked;
        onChange();
      });

      const key = document.createElement('input');
      key.className = 'kv-key';
      key.type = 'text';
      key.placeholder = 'Key';
      key.value = row.key || '';
      key.spellcheck = false;
      key.setAttribute('aria-label', 'Key');
      key.addEventListener('input', () => { row.key = key.value; onChange(); });

      const value = document.createElement('input');
      value.className = 'kv-value';
      value.type = 'text';
      value.placeholder = 'Value';
      value.value = row.value || '';
      value.spellcheck = false;
      value.setAttribute('aria-label', 'Value');
      value.addEventListener('input', () => { row.value = value.value; onChange(); });

      const remove = document.createElement('button');
      remove.type = 'button';
      remove.className = 'kv-remove';
      remove.textContent = '×';
      remove.title = 'Remove row';
      remove.setAttribute('aria-label', 'Remove row');
      remove.addEventListener('click', () => {
        rows.splice(index, 1);
        onChange(true); // structural change -> re-render
      });

      line.append(enabled, key, value, remove);
      container.appendChild(line);
    });
  }

  function renderAllKeyValueRows() {
    renderKeyValues(window.$('#params-rows'), state.request.queryParams, onParamsChanged);
    renderKeyValues(window.$('#headers-rows'), state.request.headers, updateResolvedUrlPreview);
    renderKeyValues(window.$('#form-rows'), state.request.formFields, updateResolvedUrlPreview);
  }

  function onParamsChanged(structural) {
    if (structural) renderKeyValues(window.$('#params-rows'), state.request.queryParams, onParamsChanged);
    updateResolvedUrlPreview();
  }

  /* ================================================================
     URL preview: shows what will really be requested
     ================================================================ */

  /** Best-effort client-side substitution so the preview matches the backend. */
  function previewSubstitute(text) {
    return text.replace(/\{\{([a-zA-Z0-9_.\-]+)\}\}/g, (whole, name) => {
      if (Object.prototype.hasOwnProperty.call(state.runtimeVariables, name)
          && state.runtimeVariables[name]) {
        return state.runtimeVariables[name];
      }
      const env = state.environments.find(
        (e) => String(e.id) === String(state.activeEnvironmentId));
      const variable = env && env.variables.find((v) => v.name === name);
      if (variable && !variable.secret && variable.value) return variable.value;
      if (variable && variable.secret) return `{{${name}}}`;
      return whole; // unknown -> keep the placeholder visible in the preview
    });
  }

  function updateResolvedUrlPreview() {
    const element = window.$('#resolved-url');
    if (!element) return;

    let url = previewSubstitute(window.$('#url-input').value.trim());
    const enabled = state.request.queryParams.filter(
      (p) => p.enabled !== false && p.key && p.key.trim());

    if (enabled.length > 0) {
      const hashIndex = url.indexOf('#');
      const fragment = hashIndex >= 0 ? url.slice(hashIndex) : '';
      const base = hashIndex >= 0 ? url.slice(0, hashIndex) : url;
      const pairs = enabled.map(
        (p) => `${encodeURIComponent(p.key.trim())}=${encodeURIComponent(p.value ?? '')}`);
      const separator = base.includes('?') ? (/[?&]$/.test(base) ? '' : '&') : '?';
      url = base + separator + pairs.join('&') + fragment;
    }

    element.textContent = url ? `→ ${url}` : '';
  }
  window.updateResolvedUrlPreview = updateResolvedUrlPreview;

  /* ================================================================
     Request tabs (Params / Headers / Body / Auth / Tests)
     ================================================================ */

  function initRequestTabs() {
    $$('.request-config .tab-btn').forEach((button) => {
      button.addEventListener('click', () => {
        $$('.request-config .tab-btn').forEach((b) => {
          b.classList.toggle('active', b === button);
          b.setAttribute('aria-selected', String(b === button));
        });
        $$('.request-config .tab-panel').forEach((panel) => {
          panel.classList.toggle('hidden', panel.id !== `tab-${button.dataset.tab}`);
        });
      });
    });
  }

  /* ================================================================
     Body / Auth editors
     ================================================================ */

  function syncBodyEditor() {
    const type = state.request.bodyType;
    window.$('#body-none-hint').classList.toggle('hidden', type !== 'NONE');
    window.$('#body-text').classList.toggle('hidden', type === 'NONE' || type === 'FORM');
    window.$('#form-editor').classList.toggle('hidden', type !== 'FORM');
    window.$('#format-json-btn').classList.toggle('hidden', type !== 'JSON');
    window.$('#body-text').placeholder = type === 'JSON'
      ? '{ "hello": "world" }' : 'Plain text body';
  }

  function syncAuthEditor() {
    const type = state.request.auth.type;
    window.$('#auth-none-hint').classList.toggle('hidden', type !== 'NONE');
    window.$('#auth-bearer').classList.toggle('hidden', type !== 'BEARER');
    window.$('#auth-basic').classList.toggle('hidden', type !== 'BASIC');
    window.$('#auth-apikey').classList.toggle('hidden', type !== 'API_KEY');
  }

  function formatJsonBody() {
    const textarea = window.$('#body-text');
    const errorBox = window.$('#json-error');
    try {
      const parsed = JSON.parse(textarea.value);
      textarea.value = JSON.stringify(parsed, null, 2);
      state.request.body = textarea.value;
      errorBox.classList.add('hidden');
    } catch (error) {
      window.setText(errorBox, `Invalid JSON: ${error.message}`);
      errorBox.classList.remove('hidden');
    }
  }

  /* ================================================================
     Building the payload sent to the backend
     ================================================================ */

  /**
   * Reads the whole workspace into one JSON payload.
   * @param forSaving true when the payload goes to a collection
   *        (environment/runtime secrets are then left out on purpose)
   */
  function buildExecutePayload({ forSaving = false } = {}) {
    state.request.method = window.$('#method-select').value;
    state.request.url = window.$('#url-input').value.trim();
    state.request.body = window.$('#body-text').value;
    state.request.storePayloads = window.$('#store-payloads').checked;

    const payload = {
      method: state.request.method,
      url: state.request.url,
      headers: state.request.headers,
      queryParams: state.request.queryParams,
      bodyType: state.request.bodyType,
      body: state.request.bodyType === 'FORM' ? null : state.request.body,
      formFields: state.request.formFields,
      auth: state.request.auth,
      assertions: state.request.assertions
    };

    if (forSaving) {
      payload.body = state.request.body; // raw text kept for JSON/TEXT
      return payload;
    }

    payload.environmentId = state.activeEnvironmentId;
    payload.runtimeVariables = { ...state.runtimeVariables };
    payload.storePayloads = state.request.storePayloads;
    return payload;
  }
  window.buildExecutePayload = buildExecutePayload;

  /* ================================================================
     Sending
     ================================================================ */

  function validateBeforeSend() {
    if (!window.$('#url-input').value.trim()) {
      return 'Please enter a URL before sending.';
    }
    const assertionError = window.AssertionsTab.validate();
    if (assertionError) return assertionError;
    return null;
  }

  async function sendCurrentRequest() {
    const problem = validateBeforeSend();
    if (problem) {
      window.showToast(problem);
      return;
    }

    const sendButton = window.$('#send-btn');
    const sendLabel = window.$('#send-label');
    sendButton.disabled = true;
    window.setText(sendLabel, 'Sending…');

    try {
      const response = await window.API.execute(buildExecutePayload());
      state.response = response;
      renderResponse(response);
      window.HistoryPanel.refresh();

      if (response.historyWarning) {
        window.showToast(response.historyWarning, 'warn');
      }
    } catch (error) {
      // Validation or server errors: show them where the response would be.
      renderExecutionError(error);
    } finally {
      sendButton.disabled = false;
      window.setText(sendLabel, 'Send');
    }
  }
  window.sendCurrentRequest = sendCurrentRequest;

  /* ================================================================
     Response rendering
     ================================================================ */

  function formatBytes(bytes) {
    if (bytes === null || bytes === undefined) return '-- bytes';
    if (bytes < 1024) return `${bytes} bytes`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  }

  function statusClass(code) {
    if (code === null || code === undefined) return 'err';
    if (code >= 200 && code < 300) return 'ok';
    if (code >= 300 && code < 400) return 'warn';
    return 'err';
  }

  function renderResponse(response) {
    window.$('#response-placeholder').classList.add('hidden');

    const pill = window.$('#response-status');
    if (response.responseReceived) {
      window.setText(pill, `${response.statusCode} ${response.statusText || ''}`.trim());
      pill.className = `status-pill ${statusClass(response.statusCode)}`;
    } else {
      window.setText(pill, 'Network failure');
      pill.className = 'status-pill err';
    }

    window.setText(window.$('#response-time'), `${response.responseTimeMs ?? '?'} ms`);
    window.setText(window.$('#response-size'), formatBytes(response.responseSizeBytes));

    // --- body views ---
    const pretty = window.$('#resp-pretty');
    const raw = window.$('#resp-raw');

    if (!response.responseReceived) {
      // Distinguish a network failure from an HTTP error response.
      const text = `Request failed before a response was received.\n\n${response.errorMessage || 'Unknown network error.'}`;
      window.setText(pretty, text);
      window.setText(raw, text);
    } else if (response.bodyEncoding === 'base64') {
      const note = `[Binary response: ${formatBytes(response.responseSizeBytes)}, content-type: ${response.contentType || 'unknown'}]\n\nUse Copy or Download to get the data.`;
      window.setText(pretty, note);
      window.setText(raw, note);
    } else {
      const body = response.body ?? '';
      window.setText(pretty, prettyPrint(body));
      window.setText(raw, body);
    }

    // --- headers table ---
    renderHeaderTable(window.$('#resp-headers'), response.headers || {});

    // --- assertion results ---
    window.AssertionsTab.renderResults(response.testResults);

    // show the first response tab
    activateResponseTab('pretty');

    const hasBody = Boolean(response.body);
    window.$('#copy-response-btn').disabled = !hasBody;
    window.$('#download-response-btn').disabled = !hasBody;

    // remember for copy/download
    state.lastResponse = response;
  }

  /** Shows a backend validation error (400/404/...) in the response area. */
  function renderExecutionError(error) {
    window.$('#response-placeholder').classList.add('hidden');
    const pill = window.$('#response-status');
    window.setText(pill, `Error ${error.status || ''}`.trim());
    pill.className = 'status-pill err';
    window.setText(window.$('#response-time'), '-- ms');
    window.setText(window.$('#response-size'), '-- bytes');

    const text = `${error.code || 'ERROR'}\n${error.message}`;
    window.setText(window.$('#resp-pretty'), text);
    window.setText(window.$('#resp-raw'), text);
    renderHeaderTable(window.$('#resp-headers'), {});
    window.AssertionsTab.renderResults([]);
    activateResponseTab('pretty');

    window.$('#copy-response-btn').disabled = true;
    window.$('#download-response-btn').disabled = true;
    state.lastResponse = null;
    window.showToast(error.message);
  }

  /** Formats JSON when possible; otherwise returns the text unchanged. */
  function prettyPrint(text) {
    if (!text) return '';
    try {
      return JSON.stringify(JSON.parse(text), null, 2);
    } catch (notJson) {
      return text;
    }
  }

  function renderHeaderTable(container, headers) {
    container.replaceChildren();
    const names = Object.keys(headers);
    if (names.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'muted';
      empty.textContent = 'No response headers.';
      container.appendChild(empty);
      return;
    }

    const table = document.createElement('table');
    const head = document.createElement('tr');
    ['Header', 'Value'].forEach((label) => {
      const th = document.createElement('th');
      th.textContent = label;
      head.appendChild(th);
    });
    table.appendChild(head);

    names.forEach((name) => {
      const tr = document.createElement('tr');
      const keyCell = document.createElement('td');
      keyCell.textContent = name;
      const valueCell = document.createElement('td');
      valueCell.textContent = (headers[name] || []).join(', ');
      tr.append(keyCell, valueCell);
      table.appendChild(tr);
    });
    container.appendChild(table);
  }

  function activateResponseTab(name) {
    $$('[data-resp-tab]').forEach((button) => {
      const active = button.dataset.respTab === name;
      button.classList.toggle('active', active);
      button.setAttribute('aria-selected', String(active));
    });
    window.$('#resp-pretty').classList.toggle('hidden', name !== 'pretty');
    window.$('#resp-raw').classList.toggle('hidden', name !== 'raw');
    window.$('#resp-headers').classList.toggle('hidden', name !== 'headers');
    window.$('#resp-results').classList.toggle('hidden', name !== 'results');
  }

  function copyResponse() {
    const response = state.lastResponse;
    if (!response || !response.body) return;
    navigator.clipboard.writeText(response.body)
      .then(() => window.showToast('Response copied to clipboard', 'warn'))
      .catch(() => window.showToast('Could not access the clipboard.'));
  }

  function downloadResponse() {
    const response = state.lastResponse;
    if (!response || !response.body) return;

    let blob;
    let extension = 'txt';
    if (response.bodyEncoding === 'base64') {
      const binary = atob(response.body);
      const bytes = new Uint8Array(binary.length);
      for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
      blob = new Blob([bytes], { type: response.contentType || 'application/octet-stream' });
      extension = 'bin';
    } else {
      const type = response.contentType || 'text/plain';
      blob = new Blob([response.body], { type });
      if (type.includes('json')) extension = 'json';
    }

    const link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = `response-${Date.now()}.${extension}`;
    link.click();
    URL.revokeObjectURL(link.href);
  }

  /* ================================================================
     Loading history records and saved requests into the workspace
     ================================================================ */

  function applyHistoryDetail(detail) {
    state.request.method = detail.method;
    state.request.url = detail.url;
    state.request.queryParams = (detail.queryParams && detail.queryParams.length)
      ? detail.queryParams : [{ key: '', value: '', enabled: true }];
    state.request.headers = (detail.headers && detail.headers.length)
      ? detail.headers : [{ key: '', value: '', enabled: true }];
    state.request.bodyType = detail.bodyType || 'NONE';
    state.request.formFields = (detail.formFields && detail.formFields.length)
      ? detail.formFields : [{ key: '', value: '', enabled: true }];
    state.request.assertions = detail.assertionResults
      ? detail.assertionResults.map((r) => ({ type: r.type, expected: r.expected, field: r.field || '' }))
      : [];
    // History never stores credentials: reset the auth tab deliberately.
    state.request.auth = { type: 'NONE', token: '', username: '', password: '', keyName: '', keyValue: '', keyLocation: 'HEADER' };
    state.request.body = detail.bodyType === 'FORM' ? '' : (detail.requestBody || '');
    state.request.storePayloads = Boolean(detail.payloadsStored);

    refreshWorkspaceFromState();

    // Show the stored response (if payload storage was enabled).
    if (detail.statusCode !== null && detail.statusCode !== undefined) {
      renderResponse({
        responseReceived: true,
        statusCode: detail.statusCode,
        statusText: detail.statusText,
        responseTimeMs: detail.responseTimeMs,
        responseSizeBytes: detail.responseSizeBytes,
        headers: detail.responseHeaders || {},
        body: detail.responseBody,
        bodyEncoding: 'utf8',
        contentType: null,
        testResults: detail.assertionResults || [],
        historyWarning: null
      });
      if (!detail.payloadsStored && detail.bodyType !== 'NONE') {
        window.showToast('Payloads were not stored for this execution (storage is opt-in).', 'warn');
      }
    } else if (detail.errorMessage) {
      renderExecutionError({
        code: 'EXECUTION_FAILED',
        message: detail.errorMessage,
        status: 0
      });
    }
  }
  window.applyHistoryDetail = applyHistoryDetail;

  function loadSavedRequest(saved) {
    window.CollectionsPanel.loadSaved(saved);
  }
  window.loadSavedRequest = loadSavedRequest;

  /** Re-renders every workspace control from state.request. */
  function refreshWorkspaceFromState() {
    window.$('#method-select').value = state.request.method;
    window.$('#url-input').value = state.request.url;
    window.$('#body-type-select').value = state.request.bodyType;
    window.$('#body-text').value = state.request.body || '';
    window.$('#store-payloads').checked = state.request.storePayloads;

    window.$('#auth-type-select').value = state.request.auth.type || 'NONE';
    window.$('#auth-token').value = state.request.auth.token || '';
    window.$('#auth-username').value = state.request.auth.username || '';
    window.$('#auth-password').value = state.request.auth.password || '';
    window.$('#auth-key-name').value = state.request.auth.keyName || '';
    window.$('#auth-key-value').value = state.request.auth.keyValue || '';
    window.$('#auth-key-location').value = state.request.auth.keyLocation || 'HEADER';

    renderAllKeyValueRows();
    window.AssertionsTab.render();
    syncBodyEditor();
    syncAuthEditor();
    updateResolvedUrlPreview();
  }
  window.refreshWorkspaceFromState = refreshWorkspaceFromState;

  function populateSaveCollectionSelect() {
    const select = window.$('#save-collection-select');
    select.replaceChildren();
    state.collections.forEach((collection) => {
      const option = document.createElement('option');
      option.value = String(collection.id);
      option.textContent = collection.name;
      select.appendChild(option);
    });
  }
  window.populateSaveCollectionSelect = populateSaveCollectionSelect;

  function resetWorkspace() {
    state.request = {
      method: 'GET',
      url: '',
      headers: [{ key: '', value: '', enabled: true }],
      queryParams: [{ key: '', value: '', enabled: true }],
      bodyType: 'NONE',
      body: '',
      formFields: [{ key: '', value: '', enabled: true }],
      auth: { type: 'NONE', token: '', username: '', password: '', keyName: '', keyValue: '', keyLocation: 'HEADER' },
      assertions: [{ type: 'STATUS_EQUALS', expected: 200, field: '' }],
      storePayloads: false
    };
    refreshWorkspaceFromState();
    window.$('#url-input').focus();
  }

  /** Clears the response viewer so a loaded example does not show stale results. */
  function resetResponseArea() {
    activateResponseTab('pretty');
    ['#resp-pretty', '#resp-raw', '#resp-headers', '#resp-results'].forEach((selector) => {
      window.$(selector).classList.add('hidden');
    });

    const placeholder = window.$('#response-placeholder');
    placeholder.classList.remove('hidden');
    window.setText(placeholder, 'Execute a request to see its response here.');

    const pill = window.$('#response-status');
    window.setText(pill, 'No response');
    pill.className = 'status-pill idle';
    window.setText(window.$('#response-time'), '-- ms');
    window.setText(window.$('#response-size'), '-- bytes');
    window.setText(window.$('#test-summary'), '');

    window.$('#copy-response-btn').disabled = true;
    window.$('#download-response-btn').disabled = true;
    state.response = null;
    state.lastResponse = null;
  }

  /* ================================================================
     Theme
     ================================================================ */

  function initTheme() {
    const saved = localStorage.getItem('apiprobe-theme'); // harmless UI preference only
    if (saved === 'light' || saved === 'dark') {
      document.documentElement.dataset.theme = saved;
    }
    window.$('#theme-toggle').addEventListener('click', () => {
      const current = document.documentElement.dataset.theme === 'light' ? 'dark' : 'light';
      document.documentElement.dataset.theme = current;
      localStorage.setItem('apiprobe-theme', current);
    });
  }

  /* ================================================================
     Start-up
     ================================================================ */

  function initWorkspaceControls() {
    // method + url
    window.$('#method-select').addEventListener('change', () => {
      state.request.method = window.$('#method-select').value;
    });
    window.$('#url-input').addEventListener('input', updateResolvedUrlPreview);

    // send / save / new
    window.$('#send-btn').addEventListener('click', sendCurrentRequest);
    window.$('#url-input').addEventListener('keydown', (event) => {
      if (event.key === 'Enter') sendCurrentRequest();
    });
    window.$('#new-request-btn').addEventListener('click', resetWorkspace);
    window.$('#examples-select').addEventListener('change', (event) => {
      loadExample(event.target.value);
      event.target.value = ''; // allow loading the same example again
    });

    // add-row buttons
    window.$('#add-param-btn').addEventListener('click', () => {
      state.request.queryParams.push({ key: '', value: '', enabled: true });
      renderKeyValues(window.$('#params-rows'), state.request.queryParams, onParamsChanged);
    });
    window.$('#add-header-btn').addEventListener('click', () => {
      state.request.headers.push({ key: '', value: '', enabled: true });
      renderKeyValues(window.$('#headers-rows'), state.request.headers, updateResolvedUrlPreview);
    });
    window.$('#add-form-btn').addEventListener('click', () => {
      state.request.formFields.push({ key: '', value: '', enabled: true });
      renderKeyValues(window.$('#form-rows'), state.request.formFields, updateResolvedUrlPreview);
    });

    // body editor
    window.$('#body-type-select').addEventListener('change', () => {
      state.request.bodyType = window.$('#body-type-select').value;
      syncBodyEditor();
    });
    window.$('#body-text').addEventListener('input', () => {
      state.request.body = window.$('#body-text').value;
      const errorBox = window.$('#json-error');
      if (state.request.bodyType === 'JSON' && state.request.body.trim()) {
        try {
          JSON.parse(state.request.body);
          errorBox.classList.add('hidden');
        } catch (error) {
          window.setText(errorBox, `Invalid JSON: ${error.message}`);
          errorBox.classList.remove('hidden');
        }
      } else {
        errorBox.classList.add('hidden');
      }
    });
    window.$('#format-json-btn').addEventListener('click', formatJsonBody);
    window.$('#store-payloads').addEventListener('change', () => {
      state.request.storePayloads = window.$('#store-payloads').checked;
    });

    // auth editor
    window.$('#auth-type-select').addEventListener('change', () => {
      state.request.auth.type = window.$('#auth-type-select').value;
      syncAuthEditor();
    });
    window.$('#auth-token').addEventListener('input', (e) => { state.request.auth.token = e.target.value; });
    window.$('#auth-username').addEventListener('input', (e) => { state.request.auth.username = e.target.value; });
    window.$('#auth-password').addEventListener('input', (e) => { state.request.auth.password = e.target.value; });
    window.$('#auth-key-name').addEventListener('input', (e) => { state.request.auth.keyName = e.target.value; });
    window.$('#auth-key-value').addEventListener('input', (e) => { state.request.auth.keyValue = e.target.value; });
    window.$('#auth-key-location').addEventListener('change', (e) => { state.request.auth.keyLocation = e.target.value; });

    // response tabs + actions
    $$('[data-resp-tab]').forEach((button) => {
      button.addEventListener('click', () => activateResponseTab(button.dataset.respTab));
    });
    window.$('#copy-response-btn').addEventListener('click', copyResponse);
    window.$('#download-response-btn').addEventListener('click', downloadResponse);

    // assertions
    window.$('#add-assertion-btn').addEventListener('click', () => window.AssertionsTab.addRow());
  }

  document.addEventListener('DOMContentLoaded', () => {
    initTheme();
    initRequestTabs();
    initWorkspaceControls();
    refreshWorkspaceFromState();

    // panels wire themselves up, then load data
    window.HistoryPanel.init();
    window.CollectionsPanel.init();
    window.EnvironmentsPanel.init();

    window.HistoryPanel.refresh();
    window.CollectionsPanel.refresh();
    window.EnvironmentsPanel.refresh();
  });
})();
