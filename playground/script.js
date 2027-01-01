// Cake Playground: Cake の処理系（cake.jar）を、ブラウザー用の JVM（CheerpJ）で動かす

const EXAMPLES = [
  ['hello', 'はじめに'],
  ['functions', '関数と呼び出し'],
  ['records', 'レコード'],
  ['enum', 'enum と match'],
  ['patterns', 'いろいろなパターン'],
  ['maybe', 'T?（ないかもしれない値）'],
  ['result', 'Result（失敗を受け止める）'],
  ['seq', '列（Seq）'],
  ['dict', '表と集合（Dict と Set）'],
  ['json', 'JSON'],
  ['traits', 'trait と演算子'],
  ['time', '日付と時刻'],
  ['matrices', '行列'],
  ['pi', '乱数で円周率'],
  ['typeerror', '型エラー'],
];
const STORE = 'cake-playground-source';
const STOPPED = '停止しました'; // Playground.kt の STOPPED と同じ
const MAX_OUTPUT = 200_000; // 画面に出す文字数の上限

const $ = id => document.getElementById(id);
const source = $('source'), highlight = $('highlight'), gutter = $('gutter'), output = $('output');
const runButton = $('run'), stopButton = $('stop'), examples = $('examples'), status = $('status');

// ---------- エディタ ----------

const TOKEN = new RegExp([
  /(?<c>\/\/[^\n]*)/,
  /(?<s>"(?:\\[^]|[^"\\])*"?|`[^`\n]*`?)/,
  /(?<n>\b\d+(?:\.\d+)?[LfF]?\b)/,
  /(?<k>\b(?:let|var|use|namespace|enum|trait|impl|match|return|inline|self|Self|super|Super|true|false|unit)\b)/,
  /(?<t>\b[A-Z]\w*)/,
  /(?<o>=>|->|<-|\.\.<?|&&|\|\||[~@$#?!&|=<>+\-*/%])/,
].map(r => r.source).join('|'), 'g');

const escapeHtml = s => s.replace(/[&<>]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;' })[c]);

function paint() {
  const text = source.value;
  let html = '', at = 0;
  for (const m of text.matchAll(TOKEN)) {
    const kind = Object.keys(m.groups).find(k => m.groups[k] !== undefined);
    html += escapeHtml(text.slice(at, m.index)) + `<span class="${kind}">${escapeHtml(m[0])}</span>`;
    at = m.index + m[0].length;
  }
  highlight.innerHTML = html + escapeHtml(text.slice(at)) + '\n';
  gutter.textContent = Array.from({ length: text.split('\n').length }, (_, i) => i + 1).join('\n') + '\n';
  scroll();
}

function scroll() {
  highlight.style.transform = `translate(${-source.scrollLeft}px, ${-source.scrollTop}px)`;
  gutter.scrollTop = source.scrollTop;
}

function setSource(text) {
  source.value = text.replace(/\r\n?/g, '\n');
  source.setSelectionRange(0, 0);
  source.scrollTo(0, 0);
  paint();
}

// execCommand で入れると、元に戻す（Ctrl+Z）が効く
const insert = text => document.execCommand('insertText', false, text);

let leaving = false; // Esc の次の Tab は、字下げではなく、次の部品への移動に使う
source.addEventListener('keydown', e => {
  if (e.isComposing) return;
  if (e.key === 'Escape') { leaving = true; return; }
  if (e.key === 'Tab' && !e.shiftKey && !e.ctrlKey && !e.altKey && !leaving) {
    e.preventDefault();
    insert('    ');
  } else if (e.key === 'Enter' && !e.ctrlKey && !e.metaKey && !e.shiftKey) {
    const before = source.value.slice(0, source.selectionStart);
    const line = before.slice(before.lastIndexOf('\n') + 1);
    e.preventDefault();
    insert('\n' + line.match(/^ */)[0] + (/[{(\[|]\s*$/.test(line) ? '    ' : ''));
  }
  if (e.key !== 'Shift') leaving = false;
});
source.addEventListener('input', () => {
  paint();
  save(source.value);
  // 共有リンクのソースを書き換えたら、読み込み直したときに元へ戻らないようにする
  if (location.hash) history.replaceState(null, '', location.pathname + location.search);
});
source.addEventListener('scroll', scroll);

/** 1 から数える行と桁へ移る */
function jump(line, column) {
  const lines = source.value.split('\n');
  const at = lines.slice(0, line - 1).reduce((n, l) => n + l.length + 1, 0) + column - 1;
  source.focus();
  source.setSelectionRange(at, at);
  const height = parseFloat(getComputedStyle(source).lineHeight);
  source.scrollTop = Math.max(0, (line - 4) * height);
}

// ---------- 保存と共有 ----------

// 保存を禁止しているブラウザーでは、覚えないだけにする
function save(text) { try { localStorage.setItem(STORE, text); } catch {} }
function saved() { try { return localStorage.getItem(STORE); } catch { return null; } }

function encode(text) {
  const bytes = new TextEncoder().encode(text);
  let s = '';
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}
function decode(code) {
  const s = atob(code.replace(/-/g, '+').replace(/_/g, '/'));
  return new TextDecoder('utf-8', { fatal: true }).decode(Uint8Array.from(s, c => c.charCodeAt(0)));
}
function shared() {
  const m = location.hash.match(/^#code=([\w-]+)$/);
  if (!m) return null;
  try { return decode(m[1]); } catch { return null; }
}

$('share').addEventListener('click', async () => {
  const url = location.href.split('#')[0] + '#code=' + encode(source.value);
  history.replaceState(null, '', url);
  try {
    await navigator.clipboard.writeText(url);
    status.textContent = 'リンクをコピーしました';
  } catch {
    status.textContent = 'アドレス欄のリンクをコピーしてください';
  }
});
addEventListener('hashchange', () => { const s = shared(); if (s !== null) setSource(s); });

for (const [file, title] of EXAMPLES) examples.add(new Option(title, file));

async function loadExample(file) {
  const res = await fetch(`examples/${file}.cake`);
  if (!res.ok) throw new Error(`例を読み込めませんでした（${res.status}）`);
  return res.text();
}
examples.addEventListener('change', async () => {
  const file = examples.value;
  examples.value = '';
  if (!file) return;
  try {
    const text = await loadExample(file);
    // 選んだときも Ctrl+Z で前のソースに戻れるように、入力として入れる
    source.focus();
    source.select();
    insert(text.replace(/\r\n?/g, '\n'));
    source.setSelectionRange(0, 0);
    source.scrollTo(0, 0);
  } catch (e) {
    status.textContent = e.message;
  }
});

// ---------- 出力 ----------

let written = 0;

function append(text, kind) {
  const bottom = output.scrollHeight - output.scrollTop - output.clientHeight < 40;
  const span = document.createElement('span');
  if (kind) span.className = kind;
  span.append(text);
  output.append(span);
  if (bottom) output.scrollTop = output.scrollHeight;
}

function write(text) {
  if (written >= MAX_OUTPUT) return;
  append(text.slice(0, MAX_OUTPUT - written));
  written += text.length;
  if (written >= MAX_OUTPUT) append('\n（出力が長いので、ここから先は表示しません）\n', 'note');
}

/** エラーの説明。main.cake:行:桁 は、押すとその場所へ移るボタンにする */
function writeError(message) {
  const body = document.createDocumentFragment();
  let at = 0;
  for (const m of message.matchAll(/main\.cake:(\d+):(\d+)/g)) {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = m[0];
    b.addEventListener('click', () => jump(+m[1], +m[2]));
    body.append(message.slice(at, m.index), b);
    at = m.index + m[0].length;
  }
  body.append(message.slice(at));
  if (!message.startsWith('エラー: ')) append('エラー: ', 'error');
  append(body, 'error');
}

// ---------- 処理系 ----------

let stopping = false;

/** 画面の処理に順番をゆずる（setTimeout より待ち時間が短い）*/
const breathe = () => new Promise(done => {
  const c = new MessageChannel();
  c.port1.onmessage = () => { c.port1.close(); done(); };
  c.port2.postMessage(null);
});

async function start() {
  if (typeof cheerpjInit !== 'function') throw new Error('CheerpJ を読み込めませんでした。通信の状態を確かめて、ページを読み込み直してください');
  await cheerpjInit({
    version: 25,
    status: 'none',
    natives: {
      async Java_org_crpth_cake_Playground_write(lib, text) { write(text); },
      async Java_org_crpth_cake_Playground_pause() { await breathe(); return stopping; },
    },
  });
  // CheerpJ の /app/ は、サーバーのいちばん上を指す
  const lib = await cheerpjRunLibrary('/app' + new URL('cake.jar', location.href).pathname);
  const cake = await lib.org.crpth.cake.Playground;
  await cake.prepare();
  return cake;
}

let ready = null;
let running = false;

async function run() {
  if (running) return;
  running = true;
  stopping = false;
  runButton.disabled = true;
  output.replaceChildren();
  written = 0;
  try {
    const cake = await ready;
    stopButton.disabled = false;
    status.textContent = '実行中…';
    await breathe();
    const t = performance.now();
    const error = await cake.run(source.value);
    const ms = Math.round(performance.now() - t);
    const stopped = error === STOPPED;
    if (stopped) append(STOPPED, 'note');
    else if (error) writeError(error);
    else if (!written) append('（出力はありません。値を表示するには ~ outln に渡します）', 'note');
    status.textContent = (stopped ? STOPPED : error ? 'エラー' : '完了') + `（${ms} ミリ秒）`;
    stopButton.disabled = true;
    await cake.prepare(); // 次の実行の準備
  } catch (e) {
    writeError(String(e?.message ?? e));
    status.textContent = '動かせませんでした';
  } finally {
    running = false;
    runButton.disabled = false;
    stopButton.disabled = true;
  }
}

runButton.addEventListener('click', run);
stopButton.addEventListener('click', () => { stopping = true; status.textContent = '停止しています…'; });
addEventListener('keydown', e => {
  if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); run(); }
});

// ---------- 始める ----------

setSource(shared() ?? saved() ?? await loadExample('hello').catch(() => '"Hello, Cake!" ~ outln\n'));
status.textContent = '準備中…（初めてのときは、少し時間がかかります）';
ready = start();
ready.then(
  () => { if (!running) status.textContent = '準備ができました'; },
  e => { if (!running) { writeError(String(e?.message ?? e)); status.textContent = '動かせませんでした'; } },
);
