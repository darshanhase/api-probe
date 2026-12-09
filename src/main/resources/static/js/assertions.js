/* ============================================================
   assertions.js - the "Tests" tab editor + result renderer

   Assertion row shape sent to the backend:
     { type: 'STATUS_EQUALS', expected: 200, field: '' }
     { type: 'JSON_FIELD_EQUALS', expected: 'active', field: 'status' }

   The backend owns all evaluation logic (AssertionService);
   this file only edits the configuration and displays results.
   ============================================================ */

window.AssertionsTab = (() => {
  const TYPES = [
    { value: 'STATUS_EQUALS', label: 'Status code equals', needsField: false, numeric: true },
    { value: 'RESPONSE_TIME_BELOW', label: 'Response time below (ms)', needsField: false, numeric: true },
    { value: 'BODY_CONTAINS', label: 'Response body contains', needsField: false, numeric: false },
    { value: 'HEADER_EXISTS', label: 'Header exists', needsField: false, numeric: false },
    { value: 'JSON_FIELD_EQUALS', label: 'JSON field equals', needsField: true, numeric: false }
  ];

  const rowsContainer = () => window.$('#assertion-rows');

  function meta(type) {
    return TYPES.find((t) => t.value === type) || TYPES[0];
  }

  /** Renders all assertion rows from state. */
  function render() {
    const container = rowsContainer();
    container.replaceChildren();

    const assertions = window.AppState.request.assertions;
    if (assertions.length === 0) {
      const empty = document.createElement('p');
      empty.className = 'muted small';
      empty.textContent = 'No assertions yet. Add one to verify responses automatically.';
      container.appendChild(empty);
      return;
    }

    assertions.forEach((assertion, index) => {
      container.appendChild(renderRow(assertion, index));
    });
  }

  function renderRow(assertion, index) {
    const row = document.createElement('div');
    row.className = 'assertion-row';

    // type dropdown
    const typeSelect = document.createElement('select');
    typeSelect.setAttribute('aria-label', 'Assertion type');
    TYPES.forEach((t) => {
      const option = document.createElement('option');
      option.value = t.value;
      option.textContent = t.label;
      typeSelect.appendChild(option);
    });
    typeSelect.value = assertion.type;
    typeSelect.addEventListener('change', () => {
      assertion.type = typeSelect.value;
      // Reset expected to a sensible default for the new type.
      assertion.expected = meta(assertion.type).numeric ? 200 : '';
      if (!meta(assertion.type).needsField) {
        assertion.field = '';
      }
      render();
      window.updateResolvedUrlPreview && window.updateResolvedUrlPreview();
    });

    // optional field input (JSON_FIELD_EQUALS only)
    const fieldInput = document.createElement('input');
    fieldInput.className = 'assert-field';
    fieldInput.type = 'text';
    fieldInput.placeholder = 'field path (e.g. data.user.name)';
    fieldInput.setAttribute('aria-label', 'JSON field path');
    fieldInput.classList.toggle('hidden', !meta(assertion.type).needsField);
    fieldInput.value = assertion.field || '';
    fieldInput.addEventListener('input', () => { assertion.field = fieldInput.value.trim(); });

    // expected value
    const expectedInput = document.createElement('input');
    expectedInput.className = 'assert-expected';
    expectedInput.type = 'text';
    expectedInput.placeholder = 'expected value';
    expectedInput.setAttribute('aria-label', 'Expected value');
    expectedInput.value = assertion.expected === null || assertion.expected === undefined
      ? '' : String(assertion.expected);
    expectedInput.addEventListener('input', () => {
      const text = expectedInput.value.trim();
      // Numbers stay numbers so the backend compares with the correct JSON type.
      assertion.expected = meta(assertion.type).numeric
        ? (text === '' ? '' : Number(text))
        : text;
    });

    // remove button
    const removeBtn = document.createElement('button');
    removeBtn.type = 'button';
    removeBtn.className = 'kv-remove';
    removeBtn.textContent = '×';
    removeBtn.title = 'Remove assertion';
    removeBtn.setAttribute('aria-label', 'Remove assertion');
    removeBtn.addEventListener('click', () => {
      window.AppState.request.assertions.splice(index, 1);
      render();
    });

    row.append(typeSelect, fieldInput, expectedInput, removeBtn);
    return row;
  }

  function addRow() {
    window.AppState.request.assertions.push({
      type: 'STATUS_EQUALS',
      expected: 200,
      field: ''
    });
    render();
  }

  /** Renders assertion outcomes into the response "Results" tab. */
  function renderResults(results) {
    const container = window.$('#resp-results');
    container.replaceChildren();

    const summary = window.$('#test-summary');
    if (!results || results.length === 0) {
      window.setText(summary, '');
      summary.className = 'test-summary';
      const empty = document.createElement('p');
      empty.className = 'muted';
      empty.textContent = 'No assertions configured for this request.';
      container.appendChild(empty);
      return;
    }

    const passed = results.filter((r) => r.passed).length;
    window.setText(summary, `Tests: ${passed}/${results.length} passed`);
    summary.className = 'test-summary ' + (passed === results.length ? 'ok' : 'err');

    results.forEach((result) => {
      const line = document.createElement('div');
      line.className = 'assertion-result ' + (result.passed ? 'pass' : 'fail');

      const verdict = document.createElement('span');
      verdict.className = 'verdict';
      verdict.textContent = result.passed ? 'PASS' : 'FAIL';

      const message = document.createElement('span');
      message.textContent = result.message;

      const detail = document.createElement('span');
      detail.className = 'detail';
      detail.textContent = result.passed
        ? ''
        : ` (expected: ${format(result.expected)}, actual: ${format(result.actual)})`;

      line.append(verdict, message, detail);
      container.appendChild(line);
    });
  }

  function format(value) {
    if (value === null || value === undefined) return 'null';
    if (typeof value === 'object') return JSON.stringify(value);
    return String(value);
  }

  /** Validates the rows locally so obviously broken assertions are caught early. */
  function validate() {
    const assertions = window.AppState.request.assertions;
    for (const assertion of assertions) {
      const m = meta(assertion.type);
      if (m.numeric && (assertion.expected === '' || Number.isNaN(Number(assertion.expected)))) {
        return `${m.label} needs a number.`;
      }
      if (!m.numeric && (assertion.expected === '' || assertion.expected === null)) {
        return `${m.label} needs an expected value.`;
      }
      if (m.needsField && !assertion.field) {
        return 'JSON field equals needs a field name (e.g. data.user.name).';
      }
    }
    return null;
  }

  return { render, addRow, renderResults, validate };
})();
