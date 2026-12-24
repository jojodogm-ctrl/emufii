import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.dirname(fileURLToPath(import.meta.url));
let build;
try { ({ build } = await import('esbuild')); }
catch { throw new Error('Run npm ci in shared/physical-media before building either client.'); }
const args = process.argv.slice(2);
const release = args[0] === '--android-release-output';
const android = release || args[0] === '--android-output';
let output = path.join(root, 'dist');
if (args.length) {
  if (args.length !== 2 || (!android && args[0] !== '--desktop-output')) {
    throw new Error('Usage: node build.mjs [--android-output|--android-release-output|--desktop-output directory]');
  }
  output = release ? path.resolve(args[1], 'physical-media') : path.resolve(args[1]);
}
const approved = release ? await import('../release-catalogue/stage.mjs') : null;
const reviewed = approved?.approvedCatalogue();
await fs.mkdir(output, { recursive: true });
if (release) await fs.writeFile(path.resolve(args[1], 'compat.json'), reviewed.get('compat.json'));
const retail = path.join(root, 'build/retail');
await (await import('./shelf.mjs')).buildRetailCases(retail, { android });

await build({
  stdin: { contents: "import './src/launch.js'; import './src/inspect.js';", resolveDir: root, sourcefile: 'entry.js' },
  outfile: path.join(output, 'launch.js'), bundle: true, minify: true,
  format: 'iife', platform: 'browser', target: ['chrome100'],
  external: ['./pdf.mjs'],
  assetNames: 'models/[name]',
  loader: { '.glb': android ? 'file' : 'dataurl' }, legalComments: 'eof',
});
for (const name of ['index.html', 'launch.css', 'inspect.html', 'inspect.css']) {
  await fs.copyFile(path.join(root, 'src', name), path.join(output, name));
}
const audio = path.join(output, 'audio');
try {
  for (const name of await fs.readdir(audio)) {
    if (/^boot-[a-z0-9]+\.(wav|mp3)$/.test(name) || name === 'NOTICE.md') await fs.unlink(path.join(audio, name));
  }
} catch (error) { if (error.code !== 'ENOENT') throw error; }
for (const name of ['pdf.mjs', 'pdf.worker.mjs']) {
  await fs.copyFile(path.join(root, 'node_modules/pdfjs-dist/legacy/build', name), path.join(output, name));
}
const pdfjs = path.join(root, 'node_modules/pdfjs-dist');
await fs.cp(path.join(pdfjs, 'cmaps'), path.join(output, 'cmaps'), { recursive: true });
const wasm = path.join(output, 'wasm');
const decoders = [
  'jbig2.wasm', 'jbig2_nowasm_fallback.js', 'LICENSE_JBIG2', 'LICENSE_PDFJS_JBIG2',
  'openjpeg.wasm', 'openjpeg_nowasm_fallback.js', 'LICENSE_OPENJPEG', 'LICENSE_PDFJS_OPENJPEG',
  'qcms_bg.wasm', 'LICENSE_QCMS', 'LICENSE_PDFJS_QCMS',
];
await fs.mkdir(wasm, { recursive: true });
// Older outputs also contain the PDF scripting engine. The manual reader only uses image decoders.
for (const name of await fs.readdir(wasm)) {
  if (decoders.includes(name)) continue;
  if (name !== 'quickjs-eval.js' && name !== 'quickjs-eval.wasm') {
    throw new Error(`Unexpected file in PDF decoder output: ${name}`);
  }
  await fs.unlink(path.join(wasm, name));
}
for (const name of decoders) {
  await fs.copyFile(path.join(pdfjs, 'wasm', name), path.join(wasm, name));
}
const standardFonts = path.join(output, 'standard_fonts');
const bundledFonts = path.join(pdfjs, 'standard_fonts');
await fs.cp(path.join(root, 'assets/fonts'), standardFonts, { recursive: true });
for (const name of await fs.readdir(bundledFonts)) {
  if (name === 'LICENSE_FOXIT' || /^Foxit\w+\.pfb$/.test(name)) {
    await fs.copyFile(path.join(bundledFonts, name), path.join(standardFonts, name));
  }
}
await fs.copyFile(path.join(pdfjs, 'LICENSE'), path.join(output, 'PDFJS-LICENSE.txt'));
await fs.copyFile(path.join(root, 'assets/PDFJS-NOTICES.txt'), path.join(output, 'PDFJS-NOTICES.txt'));
if (release) await fs.writeFile(path.join(output, 'manuals.json'), approved.approvedManuals());
else {
  try { await fs.copyFile(path.join(root, 'manuals.json'), path.join(output, 'manuals.json')); }
  catch (error) { if (error.code !== 'ENOENT') throw error; }
}
const catalogues = path.join(root, 'catalogue');
try {
  await (await import('./android-catalogue.mjs')).buildCatalogues(catalogues, path.join(output, 'catalogue'), {
    android, reviewed,
  });
}
catch (error) { if (release || error.code !== 'ENOENT') throw error; }
const provenance = await fs.readFile(path.join(root, 'assets/LICENSES.md'), 'utf8');
const licenseFiles = (await fs.readdir(path.join(root, 'assets/models'))).filter(name => /^CC.*\.txt$/.test(name)).sort();
const licenseTexts = await Promise.all(licenseFiles.map(async name => `\n\n${name}\n\n${await fs.readFile(path.join(root, 'assets/models', name), 'utf8')}`));
await fs.writeFile(path.join(output, 'LICENSES.txt'), provenance + licenseTexts.join(''));
await fs.copyFile(path.join(root, 'node_modules/three/LICENSE'), path.join(output, 'THREE-LICENSE.txt'));
if (android) {
  await (await import('./shelf.mjs')).buildShelf(path.join(output, 'shelf'), { android: true });
  await fs.cp(retail, path.join(output, 'shelf'), { recursive: true });
  await fs.copyFile(path.join(root, 'assets/models/gba-silver.png'), path.join(output, 'shelf/gba-silver.png'));
  await (await import('./jingle-titles.mjs')).buildJingleTitles(path.join(output, 'jingle-titles'), reviewed);
}
// The desktop draws the shelf cases itself: the same closed models, bundled with their renderer.
if (!android) {
  await (await import('./shelf.mjs')).buildShelf(path.join(root, 'build/shelf'));
  await build({
    entryPoints: [path.join(root, 'src/stage.js')],
    outfile: path.join(output, 'stage.js'), bundle: true, minify: true,
    format: 'iife', platform: 'browser', target: ['chrome100'],
    loader: { '.glb': 'dataurl' }, legalComments: 'eof',
  });
}
console.log(`Physical media renderer built: ${output}`);
