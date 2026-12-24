import { inspectProfile } from './retail-formats.js';
import { createInspectScene } from './inspect-scene.js';
import { createManualReader } from './manual-reader.js';

// The box viewer: the same page skeleton as the launch, driven step by step by the host instead of
// playing once. Shares launch.js's bundle (one copy of the models) and its element ids.
const stage = document.getElementById('stage');
const status = document.getElementById('status');
let session = null;

function payloadFor(input) {
  const value = input && typeof input === 'object' ? input : {};
  return { ...value, title: typeof value.title === 'string' ? value.title.slice(0, 200) : 'Emufii', artwork: value.artwork || {} };
}

function post(event, detail = {}) {
  const message = { type: 'emufii-inspect-event', token: session?.token ?? null, event, ...detail };
  if (window.parent && window.parent !== window) window.parent.postMessage(message, '*');
  if (window.EmufiiInspectBridge?.event) window.EmufiiInspectBridge.event(JSON.stringify(message));
}

async function open(input, token = null) {
  close();
  const payload = payloadFor(input);
  const profile = inspectProfile(payload.console);
  const labels = { inserting: 'Inserting game', launching: 'Ready to play', ...payload.labels };
  // In a host's zoom the page stays unseen until the host reveals it, and the host names the game itself.
  if (payload.host) { document.body.dataset.host = payload.host; document.documentElement.style.opacity = '0'; }
  if (payload.appearancePreview) document.body.dataset.host = 'studio';
  document.getElementById('console').textContent = profile.name;
  document.getElementById('title').textContent = payload.title;
  document.body.dataset.phase = 'inspect';
  status.textContent = '';
  if (!profile.model) { post('unavailable', { token }); return 'unavailable'; }
  const current = { token, labels, scene: null, reader: null, closed: false };
  session = current;
  try {
    const scene = await createInspectScene(stage, profile, payload, (event, detail) => {
      if (session !== current) return;
      if (event === 'inserted') { status.textContent = labels.launching; document.body.dataset.phase = 'launching'; }
      post(event, detail);
    });
    if (current.closed) { scene.dispose(); return 'closed'; }
    current.scene = scene;
    if (!payload.appearancePreview) current.reader = createManualReader(payload,
      (event, detail) => { if (session === current) post(event, detail); },
      () => { if (session === current) scene.set({ manual: false }); },
      (canvas, metadata) => { if (session === current) scene.setManualCover(canvas, metadata); });
    post('ready', { state: scene.state });
    return 'ready';
  } catch (error) {
    console.warn('Box viewer unavailable:', error?.message || error);
    current.reader?.dispose();
    current.scene?.dispose();
    if (session === current) {
      session = null;
      post('unavailable', { token });
    }
    return 'unavailable';
  }
}

function close() {
  const current = session;
  if (!current) return;
  current.closed = true;
  current.reader?.dispose();
  session = null;
  current.scene?.dispose();
  document.body.dataset.phase = 'inspect';
  status.textContent = '';
}

function insert() {
  const current = session;
  if (!current?.scene) return Promise.resolve('skipped');
  current.reader?.close(false);
  status.textContent = current.labels.inserting;
  document.body.dataset.phase = 'inserting';
  return current.scene.insert();
}

function set(state = {}) {
  const current = session;
  if (!current?.scene) return null;
  if (state.manual === true) { state = { ...state, open: true, autoRotate: false }; current.reader?.open(); }
  else if (state.manual === false || state.open === false) current.reader?.close(false);
  return current.scene.set(state);
}

stage.addEventListener('webglcontextlost', () => { if (session) { post('unavailable', {}); close(); } }, true);
window.addEventListener('pagehide', close);
window.EmufiiInspect = {
  open, close, insert,
  set,
  appearance: (colors, pose) => session?.scene?.appearance(colors, pose),
  manual: result => session?.reader?.accept(result) ?? Promise.resolve(false),
  spin: (yaw, pitch) => session?.scene?.spin(yaw, pitch),
  settle: (time) => session?.scene?.settle(time),
  caseRect: () => session?.scene?.caseRect() ?? null,
  view: (zoom, x, y, ms, ease) => session?.scene?.view(zoom, x, y, ms, ease),
  // The fade is the compositor's own, not a value stepped from the host on every frame.
  reveal: (shown, ms = 0) => {
    const root = document.documentElement.style;
    root.transition = ms > 0 ? `opacity ${ms}ms linear` : 'none';
    root.opacity = String(shown === true ? 1 : shown === false ? 0 : Math.min(1, Math.max(0, Number(shown) || 0)));
  },
  get settled() { return session?.scene?.settled ?? true; },
  get ready() { return !!session?.scene; },
  get state() { return session?.scene?.state ?? null; },
  get triangles() { return session?.scene?.triangles || 0; },
  get hasBooklet() { return !!session?.scene?.hasBooklet; },
};
window.addEventListener('message', event => {
  if (event.source !== window.parent || window.parent === window) return;
  const message = event.data;
  if (message?.type !== 'emufii-inspect' || typeof message.token !== 'string' || message.token.length > 100) return;
  if (message.command === 'open') { void open(message.payload, message.token); return; }
  if (!session || session.token !== message.token) return;
  if (message.command === 'set') set(message.payload || {});
  else if (message.command === 'manual') void session.reader?.accept(message.payload);
  else if (message.command === 'spin') session.scene?.spin(Number(message.payload?.yaw) || 0, Number(message.payload?.pitch) || 0);
  else if (message.command === 'insert') void insert();
  else if (message.command === 'close') close();
});
