/* ============================================================
   api.js - shared foundation
   - window.AppState : one state object used by every module
   - window.API      : fetch wrappers for our Spring Boot endpoints
   - tiny DOM helpers ($, $$) used across modules

   Load order in index.html: api.js first, app.js last.
   ============================================================ */

window.AppState = {
  /* ---- current request being edited in the workspace ---- */
  request: {
    method: 'GET',
    url: '',
    headers: [{ key: '', value: '', enabled: true }],
    queryParams: [{ key: '', value: '', enabled: true }],
    bodyType: 'NONE',
    body: '',
    formFields: [{ key: '', value: '', enabled: true }],
    auth: {
      type: 'NONE',
      token: '',
      username: '',
      password: '',
      keyName: '',
      keyValue: '',
      keyLocation: 'HEADER'
    },
    assertions: [{ type: 'STATUS_EQUALS', expected: 200, field: '' }],
    storePayloads: false
  },

  /* ---- last response received from POST /api/requests/execute ---- */
  response: null,

  /* ---- loaded server data ---- */
  environments: [],
  collections: [],
  activeEnvironmentId: null,

  /* ---- secret values of the active environment (memory only!) ---- */
  runtimeVariables: {},

  /* ---- history paging ---- */
  historyPage: 0,
  historyPageSize: 20
};

window.API = (() => {
  /** Reads the JSON body of a failed response so we can show the server message. */
  async function errorFrom(response) {
    let payload = null;
    try {
      payload = await response.json();
    } catch (ignored) {
      /* non-JSON error body */
    }
    const message = payload && payload.message
      ? payload.message
      : `Request failed with status ${response.status}`;
    const error = new Error(message);
    error.code = payload ? payload.errorCode : 'HTTP_' + response.status;
    error.status = response.status;
    return error;
  }

  async function request(path, options = {}) {
    const response = await fetch(path, {
      headers: { 'Content-Type': 'application/json' },
      ...options
    });
    if (!response.ok) {
      throw await errorFrom(response);
    }
    if (response.status === 204) {
      return null; // No Content
    }
    return response.json();
  }

  return {
    get: (path) => request(path),

    post: (path, body) => request(path, {
      method: 'POST',
      body: JSON.stringify(body)
    }),

    put: (path, body) => request(path, {
      method: 'PUT',
      body: JSON.stringify(body)
    }),

    del: (path) => request(path, { method: 'DELETE' }),

    /** Executes the configured request against the target API (via the backend). */
    execute: (payload) => request('/api/requests/execute', {
      method: 'POST',
      body: JSON.stringify(payload)
    })
  };
})();

/* --------------------------- DOM helpers --------------------------- */

/** document.querySelector shorthand. */
window.$ = (selector) => document.querySelector(selector);

/** document.querySelectorAll shorthand returning a real array. */
window.$$ = (selector) => Array.from(document.querySelectorAll(selector));

/**
 * Renders text safely: always textContent, never innerHTML.
 * Target APIs may return HTML/script - it must never execute here (XSS).
 */
window.setText = (element, text) => {
  element.textContent = text;
};

/** Shows a temporary message at the bottom of the screen. */
window.showToast = (message, kind = 'error') => {
  const toast = window.$('#toast');
  window.setText(toast, message);
  toast.classList.remove('hidden');
  toast.classList.toggle('warn', kind === 'warn');
  clearTimeout(window.__toastTimer);
  window.__toastTimer = setTimeout(() => toast.classList.add('hidden'), 5000);
};
