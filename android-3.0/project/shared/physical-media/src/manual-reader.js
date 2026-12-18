const WORDS = {
  en: { manual: 'Manual', close: 'Close manual', choose: 'Choose a manual', import: 'Import PDF', previous: 'Previous page', next: 'Next page', less: 'Zoom out', more: 'Zoom in', fit: 'Fit page', loading: 'Loading manual…', empty: 'No manual is available for this edition. You can import your PDF.', failed: 'This manual could not be opened. Choose another version or import a PDF.', page: 'Page', photo: 'Original cartridge / disc image', document: 'Manual pages', booklet: 'Printed instruction booklet', electronic: 'Electronic manual', quick: 'Quick-start guide', unknown: 'Edition not verified', password: 'This PDF is password protected.' },
  fr: { manual: 'Manuel', close: 'Fermer le manuel', choose: 'Choisir un manuel', import: 'Importer un PDF', previous: 'Page précédente', next: 'Page suivante', less: 'Réduire', more: 'Agrandir', fit: 'Page entière', loading: 'Chargement du manuel…', empty: 'Aucun manuel disponible pour cette édition. Vous pouvez importer votre PDF.', failed: 'Impossible d’ouvrir ce manuel. Choisissez une autre version ou importez un PDF.', page: 'Page', photo: 'Photo originale de la cartouche / du disque', document: 'Pages du manuel', booklet: 'Livret imprimé', electronic: 'Manuel électronique', quick: 'Guide de démarrage', unknown: 'Édition non vérifiée', password: 'Ce PDF est protégé par un mot de passe.' },
};

export function localManualUrl(value, base = document.baseURI) {
  if (typeof value !== 'string' || value.length > 4096) throw new Error('Invalid manual URL');
  const url = new URL(value, base), origin = new URL(base);
  if (url.username || url.password || url.hash) throw new Error('Invalid manual URL');
  if (origin.protocol === 'file:' && url.protocol === 'file:' && /\.pdf$/i.test(url.pathname)) return url.href;
  if (['https:', 'http:'].includes(origin.protocol) && url.origin === origin.origin && /\.pdf$/i.test(url.pathname)) return url.href;
  throw new Error('Manual must be supplied by the local host');
}

function element(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text) node.textContent = text;
  return node;
}

export function createManualReader(payload, emit, onClose, onCover) {
  const words = WORDS[String(payload.language || '').startsWith('fr') ? 'fr' : 'en'];
  const manuals = Array.isArray(payload.manuals) ? payload.manuals.filter(item => item && typeof item.id === 'string' && item.format === 'pdf').slice(0, 100) : [];
  const root = element('section', 'manual-reader');
  root.hidden = true;
  root.setAttribute('role', 'dialog'); root.setAttribute('aria-modal', 'true'); root.setAttribute('aria-label', words.manual);
  const top = element('div', 'manual-top');
  const heading = element('h2', '', words.manual);
  const closeButton = element('button', 'manual-close', words.close); closeButton.type = 'button';
  top.append(heading, closeButton);
  const chooser = element('div', 'manual-chooser');
  const select = element('select'); select.setAttribute('aria-label', words.choose);
  const kindName = item => ({ 'instruction-booklet': words.booklet, 'electronic-manual': words.electronic, 'quick-start-guide': words.quick })[item.kind] || words.manual;
  for (const item of manuals) {
    const option = element('option', '', [kindName(item), ...(item.languages || []), ...(item.regions || []), item.edition].filter(Boolean).join(' · '));
    option.value = item.id; select.append(option);
  }
  select.hidden = !manuals.length;
  const importButton = element('button', '', words.import); importButton.type = 'button';
  const photoButton = element('button', '', words.photo); photoButton.type = 'button'; photoButton.hidden = !/^data:image\/(png|jpeg|webp);base64,/i.test(payload.artwork?.mediaPhoto || '');
  chooser.append(select, importButton, photoButton);
  const provenance = element('p', 'manual-provenance');
  const status = element('p', 'manual-status'); status.setAttribute('role', 'status'); status.setAttribute('aria-live', 'polite');
  const viewport = element('div', 'manual-viewport'); viewport.tabIndex = 0; viewport.setAttribute('aria-label', words.manual);
  const controls = element('div', 'manual-controls');
  const previous = element('button', '', '‹'), next = element('button', '', '›');
  const less = element('button', '', '−'), more = element('button', '', '+'), fit = element('button', '', words.fit);
  for (const [button, label] of [[previous, words.previous], [next, words.next], [less, words.less], [more, words.more], [fit, words.fit]]) { button.type = 'button'; button.setAttribute('aria-label', label); }
  const counter = element('span', 'manual-counter'); counter.setAttribute('aria-live', 'polite');
  controls.append(previous, counter, next, less, more, fit);
  root.append(top, chooser, provenance, status, viewport, controls); document.body.append(root);
  let shown = false, destroyed = false, generation = 0, request = null, loading = null, pdf = null, renderTask = null;
  let page = 1, zoom = 1, renderGeneration = 0, current = null, focusBefore = null, resizeTimer = null, coverSent = false, photo = false;

  const updateControls = () => {
    previous.disabled = !pdf || page <= 1 || photo; next.disabled = !pdf || page >= pdf.numPages || photo;
    less.disabled = !pdf || zoom <= 1 || photo; more.disabled = !pdf || zoom >= 4 || photo; fit.disabled = !pdf || zoom === 1 || photo;
    counter.textContent = pdf && !photo ? `${words.page} ${page} / ${pdf.numPages}` : '';
  };
  function stopRender() { renderGeneration++; renderTask?.cancel(); renderTask = null; }
  function clearDocument() {
    generation++; stopRender(); clearTimeout(resizeTimer);
    const task = loading, document = pdf; loading = null; pdf = null;
    if (task) void task.destroy().catch(() => {});
    else if (document) void document.destroy().catch(() => {});
    viewport.replaceChildren(); updateControls();
  }
  function cancelRequest() {
    if (request) emit('manual-cancel', { id: request.id, requestId: request.requestId });
    request = null;
  }
  function metadata(item) {
    const source = item.source || {};
    let sourceHost = '';
    try { sourceHost = new URL(source.pageUrl).hostname; } catch {}
    provenance.textContent = [kindName(item), ...(item.languages || []), ...(item.regions || []), item.edition || words.unknown, source.provider, sourceHost].filter(Boolean).join(' · ');
  }
  function choose(item = null) {
    cancelRequest(); clearDocument(); photo = false; photoButton.textContent = words.photo;
    coverSent = false; page = 1; zoom = 1; current = item; onCover(null, item);
    status.textContent = words.loading; provenance.textContent = ''; viewport.scrollTo(0, 0);
    if (item) metadata(item);
    request = { id: item?.id || null, requestId: `${Date.now().toString(36)}-${generation}` };
    emit(item ? 'manual-request' : 'manual-import', { ...(item ? { id: item.id } : {}), requestId: request.requestId });
  }
  async function renderPage() {
    if (!shown || !pdf || photo || document.hidden) return;
    stopRender();
    const ticket = renderGeneration, doc = pdf, wantedPage = page;
    status.textContent = words.loading; updateControls();
    let pdfPage;
    try {
      pdfPage = await doc.getPage(wantedPage);
      if (ticket !== renderGeneration || !shown || pdf !== doc) { pdfPage.cleanup(); return; }
      const base = pdfPage.getViewport({ scale: 1 });
      const fitScale = Math.max(.1, Math.min((viewport.clientWidth - 24) / base.width, (viewport.clientHeight - 24) / base.height));
      const cssScale = fitScale * zoom;
      const density = Math.min(window.devicePixelRatio || 1, 2);
      const scale = Math.min(cssScale * density, Math.sqrt(6000000 / (base.width * base.height)));
      const size = pdfPage.getViewport({ scale });
      const canvas = element('canvas', 'manual-page');
      canvas.width = Math.ceil(size.width); canvas.height = Math.ceil(size.height);
      canvas.style.width = `${base.width * cssScale}px`; canvas.style.height = `${base.height * cssScale}px`;
      canvas.setAttribute('aria-label', `${words.page} ${wantedPage}`);
      viewport.replaceChildren(canvas);
      renderTask = pdfPage.render({ canvasContext: canvas.getContext('2d', { alpha: false }), viewport: size, annotationMode: 0, background: '#ffffff' });
      await renderTask.promise;
      if (ticket !== renderGeneration || !shown || pdf !== doc) return;
      renderTask = null; status.textContent = ''; updateControls();
      if (wantedPage === 1 && !coverSent) { coverSent = true; onCover(canvas, current); }
      emit('manual-page', { id: current?.id, page: wantedPage, pages: doc.numPages });
    } catch (error) {
      if (ticket === renderGeneration && shown && error?.name !== 'RenderingCancelledException') status.textContent = words.failed;
    } finally { pdfPage?.cleanup(); }
  }
  async function accept(result) {
    if (!shown || destroyed || !request || !result || typeof result !== 'object') return false;
    if (result.requestId && result.requestId !== request.requestId) return false;
    if (request.id && result.id && request.id !== result.id) return false;
    if (typeof result.error === 'string') { request = null; status.textContent = result.error ? result.error.slice(0, 240) : current ? words.choose : words.empty; updateControls(); return false; }
    const expected = request; let url;
    try { url = localManualUrl(result.url); } catch { status.textContent = words.failed; request = null; return false; }
    const ticket = generation;
    try {
      const pdfjs = await import('./pdf.mjs');
      if (!shown || destroyed || ticket !== generation || request !== expected) return false;
      pdfjs.GlobalWorkerOptions.workerSrc = new URL('./pdf.worker.mjs', document.baseURI).href;
      current = { ...current, ...result }; metadata(current);
      const task = pdfjs.getDocument({ url, isEvalSupported: false, enableXfa: false, stopAtErrors: true,
        cMapUrl: new URL('./cmaps/', document.baseURI).href, cMapPacked: true,
        standardFontDataUrl: new URL('./standard_fonts/', document.baseURI).href,
        wasmUrl: new URL('./wasm/', document.baseURI).href, useWorkerFetch: true,
        disableAutoFetch: true, disableStream: true, maxImageSize: 16000000, canvasMaxAreaInBytes: 24000000 });
      loading = task;
      task.onPassword = () => { if (ticket === generation) status.textContent = words.password; void task.destroy().catch(() => {}); };
      const documentProxy = await task.promise;
      if (!shown || destroyed || ticket !== generation || request !== expected) { await documentProxy.destroy(); return false; }
      pdf = documentProxy; request = null; page = 1; zoom = 1;
      await renderPage(); return true;
    } catch {
      if (ticket === generation && shown) { request = null; loading = null; status.textContent = words.failed; updateControls(); }
      return false;
    }
  }
  function open() {
    if (destroyed || shown) return;
    shown = true; focusBefore = document.activeElement; root.hidden = false; closeButton.focus({ preventScroll: true });
    if (manuals.length) choose(manuals.find(item => item.id === select.value) || manuals[0]);
    else { status.textContent = words.empty; provenance.textContent = ''; updateControls(); }
  }
  function close(notify = true) {
    if (!shown) return;
    shown = false; root.hidden = true; cancelRequest(); clearDocument();
    if (focusBefore?.isConnected) focusBefore.focus?.({ preventScroll: true });
    if (notify) onClose();
  }
  function move(delta) { if (!pdf || photo) return; page = Math.max(1, Math.min(pdf.numPages, page + delta)); viewport.scrollTo(0, 0); void renderPage(); }
  function magnify(value) { zoom = Math.max(1, Math.min(4, value)); void renderPage(); }
  function onKey(event) {
    if (!shown) return;
    if (event.key === 'Escape') { event.preventDefault(); event.stopImmediatePropagation(); close(); return; }
    if (event.target === select) return;
    if (['ArrowLeft', 'PageUp', 'ArrowRight', 'PageDown'].includes(event.key)) { event.preventDefault(); event.stopImmediatePropagation(); move(['ArrowLeft', 'PageUp'].includes(event.key) ? -1 : 1); }
    if (event.key === 'Tab') {
      const focusable = [...root.querySelectorAll('button,select,[tabindex]')].filter(node => !node.disabled && !node.hidden);
      const index = focusable.indexOf(document.activeElement);
      if (event.shiftKey && index <= 0) { event.preventDefault(); focusable.at(-1)?.focus(); }
      else if (!event.shiftKey && index === focusable.length - 1) { event.preventDefault(); focusable[0]?.focus(); }
    }
  }
  function onVisibility() { if (document.hidden) stopRender(); else if (shown && pdf) void renderPage(); }
  const resize = new ResizeObserver(() => { clearTimeout(resizeTimer); if (shown && pdf) resizeTimer = setTimeout(() => void renderPage(), 120); }); resize.observe(viewport);
  closeButton.onclick = () => close(); importButton.onclick = () => choose();
  select.onchange = () => choose(manuals.find(item => item.id === select.value));
  previous.onclick = () => move(-1); next.onclick = () => move(1); less.onclick = () => magnify(zoom - .5); more.onclick = () => magnify(zoom + .5); fit.onclick = () => magnify(1);
  photoButton.onclick = () => {
    photo = !photo; stopRender(); photoButton.textContent = photo ? words.document : words.photo;
    if (photo) { const image = element('img', 'manual-original'); image.alt = words.photo; image.src = payload.artwork.mediaPhoto; viewport.replaceChildren(image); status.textContent = ''; }
    else if (pdf) void renderPage(); else { viewport.replaceChildren(); status.textContent = manuals.length ? words.loading : words.empty; }
    updateControls();
  };
  window.addEventListener('keydown', onKey, true); document.addEventListener('visibilitychange', onVisibility);
  updateControls();
  return { open, close, accept, get shown() { return shown; }, dispose() { close(false); destroyed = true; resize.disconnect(); window.removeEventListener('keydown', onKey, true); document.removeEventListener('visibilitychange', onVisibility); root.remove(); } };
}
