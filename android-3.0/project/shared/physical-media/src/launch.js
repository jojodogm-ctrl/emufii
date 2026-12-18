import { isRoundDisc, profileFor, DURATION, frameAt, stackedFrameAt, stackedTimeline, stackedCues, bayFrameAt, bayTimeline, bayCues, cartridgeFrameAt, SINGLE_CARTRIDGE, singleCues } from './profiles.js';
import { createScene, preloadStacked } from './scene.js';

const stage = document.getElementById('stage');
const skip = document.getElementById('skip');
const status = document.getElementById('status');
const blackout = document.getElementById('blackout');
let active = null;
const embedded = location.hash === '#stacked';
let parentToken = null;
let lastDim = NaN;
const LOWER_SETTLED = 3300;
const LOWER_EXIT_MS = 380;
const SINGLE_HANDOVER = 1900;
// A page alone on its screen advances at most two of its usual frames past a late one: caught up, the media leapt.
const MAX_STEP_MS = 34;

/** Starts a scene played with `holdStart`: the host gives both screens' scenes the same first frame. */
function start(dim) {
  active?.start(dim);
}

function payloadFor(input) {
  const value = input && typeof input === 'object' ? input : {};
  return { ...value, title: typeof value.title === 'string' ? value.title.slice(0, 200) : 'Emufii', artwork: value.artwork || {} };
}

async function play(input, onInserted, onReady, onCue, onHandover, onMediaReady) {
  // Played again under the key it was staged with: the scene built while the player browsed starts as it is.
  const key = input && typeof input.key === 'string' ? input.key : null;
  if (key && active?.key === key && active.ready && !active.started && !input.staged) {
    if (input.handover) { active.handover = String(input.handover); active.handoverPx = input.handoverPx; }
    active.captureForReturn = input.captureForReturn === true;
    active.hold?.();
    if (active.ready) {
      try { window.EmufiiLaunchBridge?.ready?.(); } catch {}
      onReady?.();
    }
    return active.promise;
  }
  const payload = payloadFor(input);
  const view = ['upper', 'lower', 'bay'].includes(payload.view) ? payload.view : null;
  if (embedded && !view) return 'cancelled';
  active?.finish('cancelled');
  blackout.style.opacity = '0';
  document.body.style.transition = '';
  document.body.style.backgroundColor = '';
  stage.style.transition = '';
  stage.style.filter = '';
  stage.style.opacity = '';
  const profile = profileFor(payload.console);
  const optical = isRoundDisc(profile);
  const cartridge = profile.shape === 'carton';
  const timeline = view === 'bay' ? (time => bayFrameAt(time, optical, cartridge)) : view ? (time => stackedFrameAt(time, optical, cartridge))
    : cartridge ? cartridgeFrameAt : frameAt;
  const duration = view === 'bay' ? bayTimeline(optical, cartridge).end : view ? stackedTimeline(optical, cartridge).end
    : cartridge ? SINGLE_CARTRIDGE.end : DURATION;
  const cues = view === 'upper' ? stackedCues(optical, cartridge) : view === 'bay' ? bayCues(optical, cartridge)
    : view === 'lower' ? [] : singleCues(optical, cartridge);
  document.body.dataset.view = view || 'single';
  document.getElementById('console').textContent = profile.name;
  document.getElementById('title').textContent = payload.title;
  skip.textContent = payload.labels?.skip || 'Skip animation';
  skip.hidden = payload.hideControls === true;
  const labels = { opening: 'Opening game', inserting: 'Inserting game', launching: 'Ready to play', ...payload.labels };
  status.textContent = labels.opening;
  document.body.dataset.phase = 'opening';
  // Never substitute a different console's box when its actual model is absent.
  if (!profile.model || payload.reducedMotion || matchMedia('(prefers-reduced-motion: reduce)').matches) {
    if (payload.staged) return 'cancelled';
    if (payload.holdBlack) blackout.style.opacity = '1';
    return 'skipped';
  }
  const assets = new AbortController();
  let request;
  const promise = new Promise(resolve => {
    let scene, frame, timer, complete = false, start, frozen = false, inserted = false, cued = 0;
    let released = false, release = null;
    const announceInserted = () => {
      // The lower screen only shows the case: the upper one, where the media goes in, starts the game.
      if (view === 'lower' || inserted || complete || !scene) return;
      inserted = true;
      window.dispatchEvent(new CustomEvent('emufii-media-inserted', { detail: { console: payload.console } }));
      try { window.EmufiiLaunchBridge?.inserted?.(); } catch {}
      onInserted?.();
    };
    request = {
      key,
      started: false,
      handover: payload.handover ? String(payload.handover) : null,
      handoverPx: payload.handoverPx,
      captureForReturn: payload.captureForReturn === true,
      reverse: payload.reverse === true,
      start(dim) {
        if (Number.isFinite(dim)) payload.dim = dim;
        released = true;
        release?.();
      },
      finish(result) {
        if (complete) return;
        complete = true; clearTimeout(timer); cancelAnimationFrame(frame);
        assets.abort();
        release?.();
        if (result !== 'cancelled' && !request.handover && !request.reverse && (payload.holdBlack || result === 'completed')) blackout.style.opacity = '1';
        scene?.dispose();
        if (active === request) active = null;
        resolve(result);
      },
      skip() {
        announceInserted();
        request.finish('skipped');
      },
      seek(time) {
        frozen = true;
        clearTimeout(timer);
        const f = timeline(time);
        status.textContent = labels[f.phase]; document.body.dataset.phase = f.phase;
        blackout.style.opacity = String(f.blackout);
        scene?.render(time);
      },
      get ready() { return !!scene; },
      get triangles() { return scene?.triangles || 0; },
    };
    active = request;
    // A lost context or suspended animation never blocks launching the emulator; a staged scene waits for its start.
    if (!payload.holdStart) timer = setTimeout(() => request.finish('skipped'), 7000);
    createScene(stage, profile, payload, assets.signal).then(async value => {
      if (complete) { value.dispose(); return; }
      scene = value;
      // Played backwards, the scene starts where the handed-over one stopped: the media up on the top screen.
      // Both screens start back from the panel's last frame, as they set out together: the media holds where it
      // hovered until the case below has come back open under it.
      const from = request.reverse ? (view === 'lower' || view === 'upper' ? LOWER_SETTLED : handoverAt(view, optical, cartridge)) : 0;
      const shown = time => view === 'upper' ? Math.min(time, handoverAt(view, optical, cartridge)) : time;
      // One screen handing its media over, or taking it back: it stays held up while the case closes under it.
      const held = () => view === 'bay' && !!(request.handover || request.reverse);
      // No carousel under the page: the case comes out of nothing and goes back to it.
      const free = view === 'bay' && payload.handover === 'free';
      if (request.reverse) {
        // The host's own veil stays under the page and darkens the library: the case alone starts as dimmed as
        // the library under that veil.
        if (Number.isFinite(payload.dim)) lastDim = payload.dim;
        if (view === 'lower') {
          if (payload.handover === 'carousel') stage.style.filter = `brightness(${1 - (Number.isFinite(lastDim) ? lastDim : 0)})`;
          else stage.style.opacity = '0';
        }
      }
      let preparedMedia;
      if (payload.holdStart) {
        scene.prepare?.();
        if (onMediaReady && request.handover && view === 'bay' && !request.reverse) {
          preparedMedia = {
            width: innerWidth, height: innerHeight, density: devicePixelRatio,
            ready: captureMedia(scene, request.handoverPx, handoverAt(view, optical, cartridge)).then(data => {
              if (complete || !data.image) return false;
              onMediaReady(data);
              return true;
            }),
          };
        }
        if (free && !request.reverse) stage.style.opacity = '0';
        scene.render(shown(from), held());
        try {
          if (payload.staged) window.EmufiiLaunchBridge?.staged?.(key, true);
          else window.EmufiiLaunchBridge?.ready?.();
        } catch {}
        if (!payload.staged) onReady?.();
        // A retained reverse scene only needs a fresh frame when the host takes it.
        const refresh = () => { scene.invalidate?.(); scene.render(shown(from), held()); };
        let holding = 0;
        const hold = () => {
          if (complete || frozen) return;
          refresh();
          holding = requestAnimationFrame(hold);
        };
        if (!released) {
          request.hold = request.reverse ? refresh : () => { if (!holding) holding = requestAnimationFrame(hold); };
          if (!request.reverse && !payload.staged) request.hold();
          await new Promise(resolve => { release = resolve; });
        }
        cancelAnimationFrame(holding);
        release = null;
        if (complete) return;
        // The library under the page darkens as the scene starts, the case standing out of it: a scrim of the
        // host's own would not cover a WebView's layer.
        if (request.reverse) {
          stage.style.transition = `filter ${LOWER_EXIT_MS}ms ease-out, opacity ${LOWER_EXIT_MS}ms ease-out`;
          stage.style.filter = '';
          stage.style.opacity = '';
        } else if (Number.isFinite(payload.dim)) {
          if (free) {
            stage.style.transition = `opacity ${LOWER_EXIT_MS}ms ease-out`;
            stage.style.opacity = '';
          }
          lastDim = payload.dim;
          document.body.style.transition = 'background-color 320ms ease-out';
          document.body.style.backgroundColor = `rgba(0, 0, 0, ${Math.min(1, Math.max(0, payload.dim))})`;
        }
      }
      if (!payload.holdStart) {
        clearTimeout(timer);
        try { window.EmufiiLaunchBridge?.ready?.(); } catch {}
      }
      timer = setTimeout(() => request.finish('skipped'), duration + 1600);
      request.started = true;
      start = performance.now();
      // Two screens' pages keep to the wall clock: each paced alone, the media crossed the hinge out of step. A
      // machine steadily slower than the display raises the bound with it rather than playing in slow motion.
      const paced = payload.paced === true && view !== 'upper' && view !== 'lower';
      let clock = 0, lastNow = null, usual = 1000 / 60, throttled = false;
      const played = now => {
        if (!paced) return now - start;
        if (lastNow !== null) {
          const delta = Math.max(0, now - lastNow);
          const step = Math.min(delta, Math.max(MAX_STEP_MS, usual * 2));
          usual += (step - usual) * .2;
          // A background window can tick only once a second. Keep its cues on time.
          clock = throttled && delta >= 250 ? now - start : clock + step;
          throttled = delta >= 250;
        }
        lastNow = now;
        return clock;
      };
      // Handed over: the scene stops where the host's own media takes the game on, and draws nothing past it.
      const stop = request.handover ? handoverAt(view, optical, cartridge) : Infinity;
      function tick(now) {
        if (complete) return;
        if (!frozen && request.reverse) {
          const time = Math.max(0, from - played(now));
          scene.render(shown(time), held());
          if (time === 0) {
            // Back where the carousel holds it: the host lifts its veil, then takes the case back.
            frozen = true;
            clearTimeout(timer);
            requestAnimationFrame(() => requestAnimationFrame(() => { try { window.EmufiiLaunchBridge?.cue?.('returned'); } catch {} }));
            return;
          }
        } else if (!frozen) {
          const elapsed = Math.min(played(now), stop);
          if (elapsed >= stop) {
            frozen = true;
            clearTimeout(timer);
            scene.render(stop, true);
            const fallback = () => handOver(view, scene, request.handover, request.handoverPx, onHandover);
            if (preparedMedia && preparedMedia.width === innerWidth && preparedMedia.height === innerHeight && preparedMedia.density === devicePixelRatio) {
              preparedMedia.ready.then(ready => {
                if (complete) return;
                if (ready) onHandover({ prepared: true });
                else fallback();
              });
            } else fallback();
            return;
          }
          const current = timeline(elapsed);
          while (cued < cues.length && elapsed >= cues[cued].at && cues[cued].at < stop) {
            try { window.EmufiiLaunchBridge?.cue?.(cues[cued].name); } catch {}
            onCue?.(cues[cued].name);
            cued++;
          }
          const phase = current.phase;
          if (document.body.dataset.phase !== phase) { document.body.dataset.phase = phase; status.textContent = labels[phase]; }
          scene.render(elapsed, !!request.handover);
          if (!request.handover) blackout.style.opacity = String(current.blackout);
          if (current.inserted && !request.handover) announceInserted();
          if (elapsed >= duration) {
            if (request.captureForReturn && (view === 'upper' || view === 'bay')) {
              // Capture the return pose under the final blackout, after the insertion and its cues.
              captureMedia(scene, 0, handoverAt(view, optical, cartridge)).then(data => {
                if (complete) return;
                try { window.EmufiiLaunchBridge?.handover?.(JSON.stringify(data)); } catch {}
                request.finish('completed');
              });
            } else request.finish('completed');
            return;
          }
        }
        frame = requestAnimationFrame(tick);
      }
      frame = requestAnimationFrame(tick);
    }).catch(() => {
      if (complete) return;
      if (payload.staged) {
        try { window.EmufiiLaunchBridge?.staged?.(key, false); } catch {}
      }
      request.finish(payload.staged ? 'cancelled' : 'skipped');
    });
  });
  request.promise = promise;
  return promise;
}

/**
 * Where a handed-over scene stops: the media up on the top screen, or the case set back down on the panel. One
 * screen's bay does both: its media held up, its case set back down under it.
 */
function handoverAt(view, optical, cartridge = false) {
  if (view === 'upper') return stackedTimeline(optical, cartridge).rise[1];
  if (view === 'lower' || view === 'bay') return LOWER_SETTLED;
  return SINGLE_HANDOVER;
}

function handOver(view, scene, mode, wanted, onHandover) {
  if (view === 'lower') {
    // The case dims as the library under it is dimmed, or goes when no carousel holds it: the host's veil then
    // takes the panel over unchanged.
    stage.style.transition = mode === 'carousel' ? `filter ${LOWER_EXIT_MS}ms ease-out` : `opacity ${LOWER_EXIT_MS}ms ease-out`;
    if (mode === 'carousel') stage.style.filter = `brightness(${1 - (Number.isFinite(lastDim) ? lastDim : 0)})`;
    else stage.style.opacity = '0';
    setTimeout(() => { try { window.EmufiiLaunchBridge?.cue?.('settled'); } catch {} }, LOWER_EXIT_MS + 60);
    return;
  }
  captureMedia(scene, wanted).then(data => {
    try { window.EmufiiLaunchBridge?.handover?.(JSON.stringify(data)); } catch {}
    onHandover?.(data);
  });
}

function captureMedia(scene, wanted, at) {
  let shot;
  try { shot = scene.capture(Number(wanted) || 0, at); } catch {}
  if (!shot?.canvas) return Promise.resolve({});
  const { canvas, ...geometry } = shot;
  return new Promise(resolve => {
    canvas.toBlob(blob => {
      if (!blob) { resolve({}); return; }
      const reader = new FileReader();
      reader.onload = () => resolve({ ...geometry, image: reader.result });
      reader.onerror = () => resolve({});
      reader.readAsDataURL(blob);
    }, 'image/png');
  }).catch(() => ({}));
}

skip.addEventListener('click', () => active?.skip());
stage.addEventListener('webglcontextlost', event => { event.preventDefault(); active?.finish('skipped'); }, true);
window.addEventListener('pagehide', () => active?.finish('cancelled'));
window.EmufiiLaunch = {
  play, start, skip: () => active?.skip(), cancel: () => active?.finish('cancelled'),
  preload: (consoleName, view) => preloadStacked(profileFor(consoleName), view),
  // Deterministic frames support the shared renderer's visual regression checks.
  seek: time => active?.seek(time),
  get ready() { return !!active?.ready; },
  get triangles() { return active?.triangles || 0; },
};
window.addEventListener('message', event => {
  if (event.source !== window.parent || window.parent === window) return;
  const message = event.data;
  if (message?.type === 'emufii-launch-skip' && message.token === parentToken && parentToken !== null) {
    active?.skip();
    return;
  }
  if (message?.type === 'emufii-launch-go' && message.token === parentToken && parentToken !== null) {
    start();
    return;
  }
  if (message?.type !== 'emufii-launch-start' || typeof message.token !== 'string' || message.token.length > 100) return;
  parentToken = message.token;
  const target = event.origin === 'null' ? '*' : event.origin;
  const send = (type, extra = {}) => window.parent.postMessage({ type, token: message.token, ...extra }, target);
  play(message.payload, () => send('emufii-media-inserted'), () => send('emufii-launch-ready'),
    cue => send('emufii-launch-cue', { cue }), media => send('emufii-launch-handover', { media }),
    message.payload?.prepareMedia ? media => send('emufii-launch-media-ready', { media }) : undefined).then(result => {
    if (result === 'cancelled') return;
    window.parent.postMessage({ type: 'emufii-launch-complete', token: message.token, status: result }, target);
  });
});
