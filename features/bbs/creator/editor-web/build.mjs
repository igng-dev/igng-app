import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import esbuild from 'esbuild';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const srcDir = process.env.EDITOR_WEB_SRC || path.join(__dirname, 'src');
const outDir =
  process.env.EDITOR_WEB_OUT ||
  path.resolve(__dirname, '../src/main/assets/bbs_editor');

fs.mkdirSync(outDir, { recursive: true });

await esbuild.build({
  entryPoints: [path.join(srcDir, 'editor.js')],
  bundle: true,
  nodePaths: [path.join(__dirname, 'node_modules')],
  format: 'iife',
  target: ['es2020', 'chrome90'],
  minify: true,
  sourcemap: false,
  legalComments: 'none',
  outfile: path.join(outDir, 'editor.js'),
  define: {
    'process.env.NODE_ENV': '"production"',
  },
});

// Replace literal trailing spaces inside template literals (e.g. hardBreak `  \n`)
// with `\x20\x20\n` so `git diff --check` never flags minified bundle lines as trailing whitespace.
const jsOutPath = path.join(outDir, 'editor.js');
const rawJs = fs.readFileSync(jsOutPath, 'utf8');
const cleanJs = rawJs.replace(/[ \t]+\n/g, (m) => m.slice(0, -1).replace(/ /g, '\\x20').replace(/\t/g, '\\t') + '\n');
fs.writeFileSync(jsOutPath, cleanJs, 'utf8');

await esbuild.build({
  entryPoints: [path.join(srcDir, 'editor.css')],
  bundle: true,
  minify: true,
  sourcemap: false,
  legalComments: 'none',
  outfile: path.join(outDir, 'editor.css'),
});

fs.copyFileSync(
  path.join(srcDir, 'index.html'),
  path.join(outDir, 'index.html')
);

for (const name of ['index.html', 'editor.css', 'editor.js']) {
  const bytes = fs.statSync(path.join(outDir, name)).size;
  console.log(`${name}: ${(bytes / 1024).toFixed(1)} KiB`);
}
