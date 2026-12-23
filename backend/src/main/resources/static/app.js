'use strict';

const $ = (id) => document.getElementById(id);

// ---------- Chiamate al server ----------

const cookie = (name) => document.cookie.split('; ').find((c) => c.startsWith(name + '='))?.slice(name.length + 1);

async function api(url, { method = 'GET', body } = {}) {
  const headers = {};
  if (method !== 'GET') {
    headers['X-XSRF-TOKEN'] = decodeURIComponent(cookie('XSRF-TOKEN') || '');
  }
  if (body && !(body instanceof FormData) && !(body instanceof URLSearchParams)) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch(url, { method, headers, body });
  } catch {
    throw new Error('Il server non risponde: controlla che sia avviato.');
  }
  if (response.status === 401 && !url.startsWith('/api/auth/')) {
    showLogin('La sessione è scaduta: accedi di nuovo.');
    throw new Error('Sessione scaduta.');
  }
  const text = await response.text();
  if (!response.ok) {
    let message;
    try { message = JSON.parse(text).message; } catch { /* risposta senza dettagli */ }
    const error = new Error(message || 'Errore del server (' + response.status + ').');
    error.status = response.status;
    throw error;
  }
  return text ? JSON.parse(text) : null;
}

// ---------- Aiuti per la pagina ----------

function element(tag, { text, css, ...properties } = {}, ...children) {
  const node = document.createElement(tag);
  if (text !== undefined) { node.textContent = text; }
  if (css) { node.className = css; }
  Object.assign(node, properties);
  node.append(...children);
  return node;
}

function message(id, text, css = '') {
  $(id).className = 'message ' + css;
  $(id).textContent = text;
}

/** Blocca i comandi del riquadro finché il lavoro non finisce e mostra lì l'eventuale errore. */
async function busy(container, messageId, waiting, work) {
  const controls = [...container.querySelectorAll('button, select, input, textarea')];
  controls.forEach((c) => { c.disabled = true; });
  message(messageId, waiting);
  try {
    await work();
  } catch (error) {
    message(messageId, error.message, 'error');
  } finally {
    controls.forEach((c) => { c.disabled = false; });
  }
}

const pdfUrl = (documentId, page) => '/api/documents/' + documentId + '/file' + (page ? '#page=' + page : '');

const pdfLink = (documentId, filename, page) => element('a', {
  text: filename + (page ? ', pagina ' + page : ''), href: pdfUrl(documentId, page), target: '_blank', rel: 'noopener'
});

const formatDate = (iso) => new Date(iso).toLocaleDateString('it-IT', { day: 'numeric', month: 'long', year: 'numeric' });

// ---------- Accesso ----------

let registering = false;

function setRegistering(value) {
  registering = value;
  $('login-title').textContent = value ? 'Crea il tuo account' : 'Accedi';
  $('login-submit').textContent = value ? 'Crea account' : 'Accedi';
  $('login-switch').textContent = value ? 'Ho già un account' : 'Crea un nuovo account';
  $('password').autocomplete = value ? 'new-password' : 'current-password';
  $('password-hint').hidden = !value;
  message('login-message', '');
}

function showLogin(text = '') {
  clearTimeout(libraryTimer);
  $('app').hidden = true;
  $('login').hidden = false;
  message('login-message', text);
}

async function start() {
  let session;
  try {
    session = await api('/api/auth/me');
  } catch (error) {
    showLogin(error.message);
    return;
  }
  if (!session.username) {
    $('login-switch').hidden = !session.registrationOpen;
    setRegistering(session.firstUser && session.registrationOpen);
    showLogin();
    return;
  }
  $('user-name').textContent = session.username;
  $('login').hidden = true;
  $('app').hidden = false;
  await openView('library');
}

$('login-switch').addEventListener('click', () => setRegistering(!registering));

$('login-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const username = $('username').value;
  const password = $('password').value;
  busy($('login'), 'login-message', '', async () => {
    if (registering) {
      await api('/api/auth/register', { method: 'POST', body: { username, password } });
      setRegistering(false);
    }
    try {
      await api('/api/auth/login', { method: 'POST', body: new URLSearchParams({ username, password }) });
    } catch (error) {
      throw error.status === 401 ? new Error('Nome utente o password non corretti.') : error;
    }
    $('password').value = '';
    await start();
  });
});

$('logout').addEventListener('click', async () => {
  try {
    await api('/api/auth/logout', { method: 'POST' });
  } finally {
    // Si riparte da una pagina pulita: niente dati dell'utente precedente
    location.reload();
  }
});

// ---------- Sezioni ----------

let currentView = null;

async function openView(name) {
  currentView = name;
  document.querySelectorAll('.view').forEach((v) => { v.hidden = v.id !== 'view-' + name; });
  document.querySelectorAll('nav button').forEach((b) => {
    if (b.dataset.view === name) { b.setAttribute('aria-current', 'page'); } else { b.removeAttribute('aria-current'); }
  });
  await loadLibrary();
  if (name === 'graph') { await loadGraph(); }
  if (name === 'maps') { await loadMaps(); }
}

document.querySelectorAll('nav button').forEach((b) => b.addEventListener('click', () => openView(b.dataset.view)));

// ---------- I miei PDF ----------

let libraryTimer = null;

async function loadLibrary() {
  clearTimeout(libraryTimer);
  let library;
  try {
    library = await api('/api/documents');
  } catch (error) {
    if (!$('app').hidden) {
      message('upload-message', error.message, 'error');
      libraryTimer = setTimeout(loadLibrary, 5000);
    }
    return;
  }
  const { documents, modelAvailable } = library;
  const working = documents.some((d) => d.learned < d.chunks);
  $('model-warning').hidden = modelAvailable || !working;
  $('library-empty').hidden = documents.length > 0;
  $('library').replaceChildren(...documents.map(libraryItem));
  fillDocumentSelects(documents);
  if (working && currentView === 'library') {
    libraryTimer = setTimeout(loadLibrary, 5000);
  }
}

function libraryItem(d) {
  const remove = element('button', { type: 'button', text: 'Elimina', css: 'link' });
  remove.addEventListener('click', async () => {
    if (!confirm('Eliminare "' + d.filename + '"? Si perdono anche le sue domande, i suoi concetti e le sue mappe.')) {
      return;
    }
    remove.disabled = true;
    try {
      await api('/api/documents/' + d.id, { method: 'DELETE' });
      await loadLibrary();
    } catch (error) {
      message('upload-message', error.message, 'error');
      remove.disabled = false;
    }
  });
  const item = element('li', {},
    element('div', { css: 'row' }, pdfLink(d.id, d.filename), element('span', { css: 'actions' }, remove)),
    element('div', { css: 'small', text: (d.pages === 1 ? '1 pagina' : d.pages + ' pagine') + ', caricato il ' + formatDate(d.createdAt) }));

  const indexing = d.indexed < d.chunks;
  if (indexing || d.learned < d.chunks) {
    const done = indexing ? d.indexed : d.learned;
    const label = indexing ? 'Indicizzazione' : 'Puoi già fare domande. Studio dei concetti';
    item.append(
      element('div', { css: 'small', text: label + ': ' + Math.floor(100 * done / d.chunks) + '%' }),
      element('progress', { max: d.chunks, value: done, ariaLabel: label }));
  } else {
    item.append(element('div', { css: 'small ok', text: 'Studiato' }));
  }
  return item;
}

function fillDocumentSelects(documents) {
  document.querySelectorAll('select.documents').forEach((select) => {
    const selected = select.value;
    select.replaceChildren(new Option('Tutti i miei PDF', ''), ...documents.map((d) => new Option(d.filename, d.id)));
    if (documents.some((d) => d.id === selected)) { select.value = selected; }
  });
}

$('upload-form').addEventListener('submit', (event) => {
  event.preventDefault();
  const body = new FormData();
  body.append('file', $('file').files[0]);
  busy($('upload-form'), 'upload-message', 'Caricamento in corso...', async () => {
    await api('/api/documents', { method: 'POST', body });
    $('upload-form').reset();
    message('upload-message', 'Caricato. Ora lo studio in background: puoi continuare a usare le altre sezioni.', 'ok');
    await loadLibrary();
  });
});

// ---------- Chiedi ----------

$('ask-form').addEventListener('submit', (event) => {
  event.preventDefault();
  $('ask-sources').hidden = true;
  busy($('ask-form'), 'ask-message', 'Sto cercando nei documenti...', async () => {
    const data = await api('/api/questions', {
      method: 'POST', body: { documentId: $('ask-document').value || null, question: $('question').value }
    });
    message('ask-message', data.answer);
    $('sources').replaceChildren(...data.sources.map((s) => element('li', {},
      pdfLink(s.documentId, s.filename, s.page), element('p', { css: 'small excerpt', text: s.excerpt }))));
    $('ask-sources').hidden = data.sources.length === 0;
  });
});

// ---------- Interrogami ----------

const VERDICTS = {
  CORRETTA: { label: 'Corretta', css: 'ok' },
  PARZIALE: { label: 'Parziale', css: 'partial' },
  SBAGLIATA: { label: 'Da ripassare', css: 'error' }
};

let quizId = null;
const score = { CORRETTA: 0, PARZIALE: 0, SBAGLIATA: 0 };

function resetQuestion() {
  quizId = null;
  ['quiz-question', 'quiz-form', 'quiz-result'].forEach((id) => { $(id).hidden = true; });
}

$('quiz-document').addEventListener('change', () => {
  resetQuestion();
  message('quiz-message', '');
  $('quiz-next').textContent = 'Fammi una domanda';
});

$('quiz-next').addEventListener('click', async () => {
  resetQuestion();
  await busy($('quiz-card'), 'quiz-message', 'Sto preparando la domanda...', async () => {
    const data = await api('/api/quiz', { method: 'POST', body: { documentId: $('quiz-document').value || null } });
    quizId = data.id;
    $('quiz-question').textContent = data.question;
    $('quiz-answer').value = '';
    $('quiz-question').hidden = false;
    $('quiz-form').hidden = false;
    $('quiz-next').textContent = 'Cambia domanda';
    message('quiz-message', '');
  });
  if (quizId) { $('quiz-answer').focus(); }
});

function sendAnswer(answer) {
  busy($('quiz-card'), 'quiz-message', 'Sto valutando la risposta...', async () => {
    const data = await api('/api/quiz/' + quizId + '/answer', { method: 'POST', body: { answer } });
    const verdict = VERDICTS[data.verdict];
    $('quiz-given').textContent = answer ? 'Hai risposto: ' + answer : '';
    $('quiz-verdict').textContent = verdict.label;
    $('quiz-verdict').className = verdict.css;
    $('quiz-comment').textContent = data.comment;
    $('quiz-expected').textContent = data.expectedAnswer;
    $('quiz-source').textContent = 'Rileggi: ' + data.filename + ', pagina ' + data.page;
    $('quiz-source').href = pdfUrl(data.documentId, data.page);
    $('quiz-form').hidden = true;
    $('quiz-result').hidden = false;
    score[data.verdict]++;
    $('quiz-score').textContent = 'Corrette: ' + score.CORRETTA + ', parziali: ' + score.PARZIALE + ', da ripassare: ' + score.SBAGLIATA;
    $('quiz-score').hidden = false;
    $('quiz-next').textContent = 'Prossima domanda';
    message('quiz-message', '');
  });
}

$('quiz-form').addEventListener('submit', (event) => {
  event.preventDefault();
  sendAnswer($('quiz-answer').value.trim());
});
$('quiz-skip').addEventListener('click', () => sendAnswer(''));

// ---------- Schema neurale ----------

const FONT = 'Atkinson Hyperlegible Next, system-ui, sans-serif';
const COLORS = { ink: '#16302f', muted: '#506664', line: '#b9c8c5', petrol: '#0b6b60', pale: '#dcebe7', mark: '#ffe14d', markEdge: '#b99700' };
let graph = null;

/** Meglio dover trascinare lo schema che avere scritte illeggibili. */
function keepReadable(diagram) {
  if (diagram.zoom() < 0.8) {
    diagram.zoom(0.8);
    diagram.center();
  }
  if (diagram.zoom() > 1.2) {
    diagram.zoom(1.2);
    diagram.center();
  }
}

async function loadGraph() {
  $('concept').hidden = true;
  const documentId = $('graph-document').value;
  let data;
  try {
    data = await api('/api/concepts' + (documentId ? '?documentId=' + documentId : ''));
  } catch (error) {
    $('graph-message').textContent = error.message;
    return;
  }
  graph?.destroy();
  graph = null;
  const empty = data.nodes.length === 0;
  $('graph').hidden = empty;
  $('graph-legend').hidden = empty;
  $('graph-message').textContent = empty
    ? 'Non ho ancora imparato concetti: lo schema si riempie man mano che studio i PDF. L\'avanzamento è in "I miei PDF".'
    : data.totalConcepts > data.nodes.length
      ? 'Mostro i ' + data.nodes.length + ' concetti più importanti su ' + data.totalConcepts + '.'
      : 'Concetti imparati: ' + data.totalConcepts + '.';
  if (empty) { return; }

  await document.fonts.ready;
  graph = cytoscape({
    container: $('graph'),
    elements: [
      ...data.nodes.map((n) => ({ data: { id: String(n.id), name: n.name, size: 18 + 8 * Math.sqrt(n.mentions) }, classes: n.documents > 1 ? 'many' : '' })),
      ...data.edges.map((e) => ({ data: { source: String(e.source), target: String(e.target), label: e.label } }))
    ],
    minZoom: 0.2,
    maxZoom: 3,
    style: [
      { selector: 'node', style: { width: 'data(size)', height: 'data(size)', 'background-color': '#7fb3aa', label: 'data(name)', 'font-family': FONT, 'font-size': 14, color: COLORS.ink, 'text-valign': 'bottom', 'text-margin-y': 4, 'text-wrap': 'wrap', 'text-max-width': 110, 'text-background-color': '#fff', 'text-background-opacity': 0.8 } },
      { selector: 'node.many', style: { 'background-color': COLORS.mark, 'border-width': 2, 'border-color': COLORS.markEdge } },
      { selector: 'edge', style: { width: 1.5, 'line-color': COLORS.line, 'target-arrow-color': COLORS.line, 'target-arrow-shape': 'triangle', 'arrow-scale': 0.8, 'curve-style': 'bezier' } },
      { selector: 'edge.near', style: { 'line-color': COLORS.petrol, 'target-arrow-color': COLORS.petrol, label: 'data(label)', 'font-family': FONT, 'font-size': 12, color: COLORS.petrol, 'text-background-color': '#fff', 'text-background-opacity': 0.9, 'text-wrap': 'wrap', 'text-max-width': 100 } },
      { selector: '.far', style: { opacity: 0.2 } }
    ],
    layout: { name: 'cose', animate: false, nodeDimensionsIncludeLabels: true, idealEdgeLength: 40, nodeRepulsion: 4000, componentSpacing: 30, padding: 30 }
  });
  keepReadable(graph);
  graph.on('tap', 'node', (event) => showConcept(event.target));
  graph.on('tap', (event) => { if (event.target === graph) { clearConcept(); } });
}

function clearConcept() {
  graph.elements().removeClass('near far');
  $('concept').hidden = true;
}

async function showConcept(node) {
  const near = node.closedNeighborhood();
  graph.elements().removeClass('near far').not(near).addClass('far');
  node.connectedEdges().addClass('near');
  try {
    const data = await api('/api/concepts/' + node.id());
    $('concept-name').textContent = data.name;
    $('concept-description').textContent = data.description;
    $('concept-mentions').replaceChildren(...data.mentions.map((m) => element('li', {}, pdfLink(m.documentId, m.filename, m.page))));
    $('concept').hidden = false;
    graph.resize();
    graph.center(node);
  } catch (error) {
    $('graph-message').textContent = error.message;
  }
}

$('graph-document').addEventListener('change', loadGraph);
$('graph-refresh').addEventListener('click', loadGraph);
$('concept-map').addEventListener('click', async () => {
  $('map-topic').value = $('concept-name').textContent;
  const documentId = $('graph-document').value;
  await openView('maps');
  $('map-document').value = documentId;
  $('map-form').requestSubmit();
});

// ---------- Mappe concettuali ----------

let map = null;

async function loadMaps() {
  try {
    const maps = await api('/api/maps');
    $('maps-saved').hidden = maps.length === 0;
    $('maps').replaceChildren(...maps.map(mapItem));
  } catch (error) {
    message('map-message', error.message, 'error');
  }
}

function mapItem(summary) {
  const open = element('button', { type: 'button', text: summary.title, css: 'link' });
  open.addEventListener('click', async () => {
    try {
      showMap(await api('/api/maps/' + summary.id));
      $('map-view').scrollIntoView();
    } catch (error) {
      message('map-message', error.message, 'error');
    }
  });
  const remove = element('button', { type: 'button', text: 'Elimina', css: 'link', ariaLabel: 'Elimina la mappa ' + summary.title });
  remove.addEventListener('click', async () => {
    if (!confirm('Eliminare la mappa "' + summary.title + '"?')) { return; }
    try {
      await api('/api/maps/' + summary.id, { method: 'DELETE' });
      if (map?.data('id') === summary.id) { $('map-view').hidden = true; }
      await loadMaps();
    } catch (error) {
      message('map-message', error.message, 'error');
    }
  });
  return element('li', {}, element('div', { css: 'row' }, open,
    element('span', { css: 'actions' }, element('span', { css: 'small', text: formatDate(summary.createdAt) }), remove)));
}

const COLUMN_WIDTH = 330;
const ROW_GAP = 18;

const boxHeight = (name) => 8 + 18 * Math.ceil(name.length / 13);

/** La mappa si legge come un albero: un concetto richiamato da più rami viene ripetuto in ognuno. */
function toTree({ nodes, edges }) {
  const names = new Map(nodes.map((n) => [n.id, n.name]));
  const root = nodes[0].id;
  const children = new Map([[root, []]]);
  const links = [];
  const left = new Set(edges);
  const queue = [root];
  while (queue.length) {
    const node = queue.shift();
    for (const e of [...left].filter((x) => x.source === node || x.target === node)) {
      left.delete(e);
      const other = e.source === node ? e.target : e.source;
      let id = other;
      if (children.has(other)) {
        id = other + '#' + links.length;
        names.set(id, names.get(other));
      } else {
        queue.push(other);
      }
      children.set(id, []);
      children.get(node).push(id);
      links.push(e.source === node ? { source: node, target: id, label: e.label } : { source: id, target: node, label: e.label, back: true });
    }
  }
  return { root, names, children, links };
}

/** Albero da sinistra a destra: ogni livello è una colonna e ogni ramo occupa lo spazio che gli serve. */
function treePositions({ root, names, children }) {
  const heights = new Map([...names].map(([id, name]) => [id, boxHeight(name) + 20]));
  const space = (node) => Math.max(heights.get(node) + ROW_GAP, children.get(node).reduce((sum, c) => sum + space(c), 0));
  const positions = {};
  const place = (node, depth, top) => {
    const own = space(node);
    positions[node] = { x: depth * COLUMN_WIDTH, y: top + own / 2 };
    let y = top + (own - children.get(node).reduce((sum, c) => sum + space(c), 0)) / 2;
    for (const child of children.get(node)) {
      place(child, depth + 1, y);
      y += space(child);
    }
  };
  place(root, 0, 0);
  return { positions, height: space(root) };
}

function showMap({ id, title, content }) {
  $('map-title').textContent = title;
  $('map-view').hidden = false;
  map?.destroy();
  const tree = toTree(content);
  const { positions, height } = treePositions(tree);
  $('map').style.height = Math.max(320, height + 60) + 'px';
  map = cytoscape({
    container: $('map'),
    data: { id },
    elements: [
      ...[...tree.names].map(([id, name]) => ({ data: { id, name, height: boxHeight(name) }, classes: id === tree.root ? 'root' : '' })),
      ...tree.links.map((e) => ({ data: e, classes: e.back ? 'back' : '' }))
    ],
    minZoom: 0.2,
    maxZoom: 3,
    // La pagina deve poter scorrere anche con il puntatore sopra la mappa
    userZoomingEnabled: false,
    style: [
      { selector: 'node', style: { shape: 'round-rectangle', width: 120, height: 'data(height)', padding: 10, 'background-color': COLORS.pale, 'border-width': 1, 'border-color': '#8fb9b1', label: 'data(name)', 'font-family': FONT, 'font-size': 14, color: COLORS.ink, 'text-valign': 'center', 'text-wrap': 'wrap', 'text-max-width': 115 } },
      { selector: 'node.root', style: { 'background-color': COLORS.petrol, 'border-color': COLORS.petrol, color: '#fff', 'font-weight': 'bold' } },
      // Ad angolo retto, con la scritta sull'ultimo tratto: ogni relazione resta sulla riga del suo concetto
      { selector: 'edge', style: { width: 1.5, 'line-color': COLORS.line, 'target-arrow-color': COLORS.line, 'target-arrow-shape': 'triangle', 'curve-style': 'taxi', 'taxi-direction': 'horizontal', 'taxi-turn': 28, 'target-label': 'data(label)', 'target-text-offset': 82, 'font-family': FONT, 'font-size': 12, color: COLORS.muted, 'text-background-color': '#fff', 'text-background-opacity': 1, 'text-background-padding': 2, 'text-wrap': 'wrap', 'text-max-width': 105 } },
      // Relazione che va dal concetto figlio al padre: la scritta resta sulla riga del figlio
      { selector: 'edge.back', style: { 'target-label': '', 'source-label': 'data(label)', 'source-text-offset': 82, 'taxi-turn': -28 } }
    ],
    layout: { name: 'preset', positions: (node) => positions[node.id()], padding: 30 }
  });
  keepReadable(map);
  if (map.elements().renderedBoundingBox().x1 < 0) {
    // Più larga dello schermo: si parte dal titolo, che è in posizione 0
    map.pan({ x: 80, y: map.pan().y });
  }
}

$('map-form').addEventListener('submit', (event) => {
  event.preventDefault();
  busy($('map-form'), 'map-message', 'Sto disegnando la mappa...', async () => {
    showMap(await api('/api/maps', {
      method: 'POST', body: { documentId: $('map-document').value || null, topic: $('map-topic').value }
    }));
    message('map-message', '');
    await loadMaps();
  });
});

$('map-download').addEventListener('click', () => {
  element('a', { href: map.png({ full: true, scale: 2, bg: '#fff' }), download: 'mappa.png' }).click();
});

start();
