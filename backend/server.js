/**
 * Relay Web Dashboard — server.js
 *
 * Express server that powers the Relay project web UI:
 *   GET  /                   → landing page (static)
 *   GET  /api/health         → liveness probe
 *   GET  /api/release        → latest GitHub release metadata + asset URLs
 *   POST /api/decide         → proxy a voice command through the Sarvam AI reasoning API
 *   GET  /api/providers      → list which cloud providers are configured (keys present)
 *
 * Environment variables (all optional — app starts and serves without any):
 *   PORT              HTTP port to listen on           (default: 3000)
 *   SARVAM_API_KEY    Sarvam AI key for /api/decide    (feature disabled if absent)
 *   GITHUB_TOKEN      GitHub PAT for higher rate-limit on /api/release
 *   GITHUB_REPO       owner/repo to fetch releases for (default: nagasaipradhyumnapoola/relay_apk)
 */

import 'dotenv/config';
import express from 'express';
import { fileURLToPath } from 'url';
import { dirname, join } from 'path';
import { createServer } from 'http';

const __dirname = dirname(fileURLToPath(import.meta.url));
const app = express();
app.use(express.json());
app.use(express.static(join(__dirname, 'public')));

// ── constants ────────────────────────────────────────────────────────────────
const PORT        = parseInt(process.env.PORT ?? '3000', 10);
const SARVAM_KEY  = process.env.SARVAM_API_KEY ?? '';
const GH_TOKEN    = process.env.GITHUB_TOKEN ?? '';
const GH_REPO     = process.env.GITHUB_REPO ?? 'nagasaipradhyumnapoola/relay_apk';
const SARVAM_URL  = 'https://api.sarvam.ai/v2/chat/completions';
const SARVAM_MODEL = 'sarvam-105b-conversations';

const SYSTEM_PROMPT = `You are Relay, an accessibility-first voice AI for Android and Windows.
Given a voice command from the user, respond in JSON with this exact shape:
{
  "summary": "<one sentence: what you will do>",
  "actions": [
    { "type": "<tap|type|open|scroll|wait|confirm>", "target": "<element or app name>", "value": "<optional text>" }
  ],
  "confirmRequired": <true if the action is destructive or sends/pays/deletes>
}
Only return valid JSON. No markdown, no explanation outside the JSON object.`;

// ── helpers ──────────────────────────────────────────────────────────────────
function ghHeaders() {
  const h = { Accept: 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28' };
  if (GH_TOKEN) h['Authorization'] = `Bearer ${GH_TOKEN}`;
  return h;
}

async function fetchJson(url, options = {}) {
  const { default: fetch } = await import('node-fetch');
  const res = await fetch(url, options);
  if (!res.ok) throw Object.assign(new Error(`HTTP ${res.status}`), { status: res.status });
  return res.json();
}

function safeProviders() {
  return {
    sarvam:  !!SARVAM_KEY,
    github:  !!GH_TOKEN,
    repo:    GH_REPO,
  };
}

// ── routes ───────────────────────────────────────────────────────────────────

// Liveness probe — used by Docker health-check and load balancers
app.get('/api/health', (_req, res) => {
  res.json({ status: 'ok', version: '0.1.1', ts: new Date().toISOString() });
});

// Which providers are live (without leaking keys)
app.get('/api/providers', (_req, res) => {
  res.json(safeProviders());
});

// Latest release from GitHub — returns name, body, published_at, assets[]
app.get('/api/release', async (_req, res) => {
  try {
    const data = await fetchJson(
      `https://api.github.com/repos/${GH_REPO}/releases/latest`,
      { headers: ghHeaders() }
    );
    const assets = (data.assets ?? []).map(a => ({
      name:         a.name,
      download_url: a.browser_download_url,
      size_mb:      +(a.size / 1_048_576).toFixed(1),
      content_type: a.content_type,
    }));
    res.json({
      tag:          data.tag_name,
      name:         data.name,
      published_at: data.published_at,
      prerelease:   data.prerelease,
      body:         data.body,
      html_url:     data.html_url,
      assets,
    });
  } catch (err) {
    res.status(502).json({ error: 'Could not fetch release info', detail: err.message });
  }
});

// Live AI command demo — proxies to Sarvam reasoning API
app.post('/api/decide', async (req, res) => {
  if (!SARVAM_KEY) {
    return res.status(503).json({
      error: 'key_not_set',
      message: 'SARVAM_API_KEY is not configured. Set it in your .env file to enable the live demo.',
    });
  }

  const command = (req.body?.command ?? '').trim();
  if (!command) return res.status(400).json({ error: 'command is required' });
  if (command.length > 500) return res.status(400).json({ error: 'command too long (max 500 chars)' });

  try {
    const payload = {
      model: SARVAM_MODEL,
      messages: [
        { role: 'system', content: SYSTEM_PROMPT },
        { role: 'user',   content: command },
      ],
      temperature: 0.1,
      max_tokens: 512,
    };

    const { default: fetch } = await import('node-fetch');
    const upstream = await fetch(SARVAM_URL, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'api-subscription-key': SARVAM_KEY,
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(15_000),
    });

    if (!upstream.ok) {
      const text = await upstream.text();
      return res.status(502).json({ error: 'upstream_error', detail: text.slice(0, 300) });
    }

    const json = await upstream.json();
    const raw  = json?.choices?.[0]?.message?.content ?? '';

    // Parse the AI's JSON reply; return it directly or wrap the error
    try {
      const parsed = JSON.parse(raw);
      return res.json({ ok: true, command, result: parsed });
    } catch {
      return res.json({ ok: false, command, raw, error: 'ai_returned_non_json' });
    }
  } catch (err) {
    if (err.name === 'TimeoutError') return res.status(504).json({ error: 'timeout' });
    return res.status(500).json({ error: 'internal', detail: err.message });
  }
});

// Catch-all: return index.html for client-side routing
app.get('*', (_req, res) => {
  res.sendFile(join(__dirname, 'public', 'index.html'));
});

// ── start ────────────────────────────────────────────────────────────────────
const server = createServer(app);
server.listen(PORT, '0.0.0.0', () => {
  console.log(`✅ Relay web dashboard running on http://0.0.0.0:${PORT}`);
  console.log(`   Sarvam AI demo : ${SARVAM_KEY ? '✅ enabled' : '⚠️  disabled (SARVAM_API_KEY not set)'}`);
  console.log(`   GitHub release : ${GH_REPO}`);
});

server.on('error', err => {
  console.error('Server error:', err);
  process.exit(1);
});
