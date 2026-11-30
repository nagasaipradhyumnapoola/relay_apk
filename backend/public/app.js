/**
 * Relay Web Dashboard — app.js
 * Fetches release assets, checks provider key status, and powers the live command demo.
 */

const assetListEl   = document.getElementById('assetList');
const releaseMetaEl = document.getElementById('releaseMeta');
const ciBadgeEl     = document.getElementById('ciBadge');
const keyStatusEl   = document.getElementById('keyStatus');
const cmdInputEl    = document.getElementById('commandInput');
const sendBtnEl     = document.getElementById('sendBtn');
const demoResultEl  = document.getElementById('demoResult');

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function assetIcon(name) {
  if (name.endsWith('.apk')) return '🤖';
  if (name.endsWith('.exe')) return '🪟';
  if (name.endsWith('.sha256')) return '🔐';
  return '📦';
}

async function loadRelease() {
  try {
    const res = await fetch('/api/release');
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || data.error || 'Failed to load release');

    const mainAssets = (data.assets || []).filter(a => !a.name.endsWith('.sha256'));
    const displayAssets = mainAssets.length ? mainAssets : (data.assets || []);

    if (!displayAssets.length) {
      assetListEl.innerHTML = `<p class="loading">No downloadable files attached to ${escapeHtml(data.tag)} yet.</p>`;
    } else {
      assetListEl.innerHTML = displayAssets.map(a => `
        <div class="asset">
          <div class="asset-icon">${assetIcon(a.name)}</div>
          <div class="asset-info">
            <div class="asset-name">${escapeHtml(a.name)}</div>
            <div class="asset-meta">${a.size_mb} MB · ${escapeHtml(a.content_type || 'binary')}</div>
          </div>
          <a class="btn-dl" href="${escapeHtml(a.download_url)}" target="_blank" rel="noopener">Download</a>
        </div>
      `).join('');
    }

    const dateStr = data.published_at ? new Date(data.published_at).toLocaleDateString() : 'recently';
    releaseMetaEl.innerHTML = `Tag <code>${escapeHtml(data.tag)}</code> · Published ${escapeHtml(dateStr)} · <a href="${escapeHtml(data.html_url)}" target="_blank" rel="noopener">View on GitHub</a>`;
    ciBadgeEl.textContent = `✅ Release ${data.tag} live`;
  } catch (err) {
    assetListEl.innerHTML = `
      <div class="asset">
        <div class="asset-icon">🤖</div>
        <div class="asset-info">
          <div class="asset-name">Relay Android &amp; Windows Releases</div>
          <div class="asset-meta">Could not fetch live metadata (${escapeHtml(err.message)}). Visit GitHub Releases directly.</div>
        </div>
        <a class="btn-dl" href="https://github.com/nagasaipradhyumnapoola/relay_apk/releases" target="_blank" rel="noopener">Open Releases</a>
      </div>
    `;
    ciBadgeEl.textContent = '✅ Server online';
  }
}

async function loadProviders() {
  try {
    const res = await fetch('/api/providers');
    const data = await res.json();
    if (data.sarvam) {
      keyStatusEl.className = 'key-status ok';
      keyStatusEl.textContent = '✅ Sarvam AI key configured — live command planning is enabled.';
    } else {
      keyStatusEl.className = 'key-status warn';
      keyStatusEl.textContent = '⚠️ Key not set (SARVAM_API_KEY not configured). Set it in .env to run live AI command planning.';
    }
  } catch {
    keyStatusEl.className = 'key-status warn';
    keyStatusEl.textContent = '⚠️ Could not check provider status.';
  }
}

async function sendCommand() {
  const command = cmdInputEl.value.trim();
  if (!command) return;

  sendBtnEl.disabled = true;
  sendBtnEl.textContent = 'Planning…';
  demoResultEl.style.display = 'block';
  demoResultEl.innerHTML = '<p class="loading">Thinking…</p>';

  try {
    const res = await fetch('/api/decide', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ command }),
    });
    const data = await res.json();

    if (!res.ok) {
      if (data.error === 'key_not_set') {
        demoResultEl.innerHTML = `<div class="key-status warn">⚠️ <strong>Key not set:</strong> ${escapeHtml(data.message)}</div>`;
      } else {
        demoResultEl.innerHTML = `<div class="error-box">Error: ${escapeHtml(data.detail || data.error || 'Request failed')}</div>`;
      }
      return;
    }

    if (!data.ok || !data.result) {
      demoResultEl.innerHTML = `<div class="error-box">AI returned unexpected format:</div><pre class="raw-json">${escapeHtml(data.raw || '')}</pre>`;
      return;
    }

    const r = data.result;
    const actionsHtml = (r.actions || []).map(a => `
      <div class="action-item">
        <span class="action-type">${escapeHtml(a.type || 'step')}</span>
        <span class="action-detail"><strong>${escapeHtml(a.target || '')}</strong>${a.value ? ` → "${escapeHtml(a.value)}"` : ''}</span>
      </div>
    `).join('');

    demoResultEl.innerHTML = `
      <div class="result-label">Planned execution</div>
      <div class="result-summary">${escapeHtml(r.summary || 'Ready')}</div>
      <div class="action-list">${actionsHtml || '<p class="loading">No UI actions needed.</p>'}</div>
      ${r.confirmRequired ? '<div class="confirm-warn">🛡️ Confirmation required before running this consequential action.</div>' : ''}
      <pre class="raw-json">${escapeHtml(JSON.stringify(r, null, 2))}</pre>
    `;
  } catch (err) {
    demoResultEl.innerHTML = `<div class="error-box">Network error: ${escapeHtml(err.message)}</div>`;
  } finally {
    sendBtnEl.disabled = false;
    sendBtnEl.textContent = 'Send';
  }
}

window.tryExample = function (el) {
  cmdInputEl.value = el.textContent.trim();
  sendCommand();
};

sendBtnEl.addEventListener('click', sendCommand);
cmdInputEl.addEventListener('keydown', e => {
  if (e.key === 'Enter') sendCommand();
});

loadRelease();
loadProviders();
