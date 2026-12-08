(() => {
  const STORAGE_KEY = 'tella-library-v1';
  let titles = load();
  const $ = (id) => document.getElementById(id);
  const pages = ['inicio','series','filmes','lista','historico'];
  let toastTimer;

  function load() {
    try { const value = JSON.parse(localStorage.getItem(STORAGE_KEY) || '[]'); return Array.isArray(value) ? value : []; }
    catch { return []; }
  }
  function save() { localStorage.setItem(STORAGE_KEY, JSON.stringify(titles)); }
  function notify(message) {
    const toast = $('toast'); toast.textContent = message; toast.classList.add('show');
    clearTimeout(toastTimer); toastTimer = setTimeout(() => toast.classList.remove('show'), 2400);
  }
  function navigate(page) {
    if (!pages.includes(page)) return;
    document.querySelectorAll('.page').forEach(el => el.classList.toggle('active', el.id === 'page-' + page));
    document.querySelectorAll('[data-page]').forEach(el => el.classList.toggle('active', el.dataset.page === page));
    window.scrollTo({top:0,behavior:'smooth'});
  }
  function escapeHtml(value) {
    return String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  }
  function statusLabel(status) {
    return ({acompanhando:'Acompanhando',quero:'Quero assistir',assistido:'Assistido',pausado:'Pausado'})[status] || status;
  }
  function card(item) {
    const letter = escapeHtml((item.name || '?').trim().charAt(0).toUpperCase());
    const meta = item.kind === 'serie' ? (item.season ? 'Temporada ' + item.season + ' · Episódio ' + item.episode : 'Série') : 'Filme';
    const progress = item.status === 'acompanhando' && item.kind === 'serie' ? '<button class="mini-button" data-action="episode" data-id="' + item.id + '">＋ Episódio</button>' : '';
    const done = item.status !== 'assistido' ? '<button class="mini-button" data-action="done" data-id="' + item.id + '">Marcar assistido</button>' : '<button class="mini-button" data-action="restore" data-id="' + item.id + '">Reabrir</button>';
    return '<article class="title-card"><div class="poster"><span class="poster-badge">' + escapeHtml(statusLabel(item.status)) + '</span><span class="poster-letter">' + letter + '</span></div><div class="card-body"><div class="card-title" title="' + escapeHtml(item.name) + '">' + escapeHtml(item.name) + '</div><div class="card-meta">' + meta + '</div>' + (item.notes ? '<div class="card-meta">' + escapeHtml(item.notes) + '</div>' : '') + '<div class="card-actions">' + progress + done + '<button class="mini-button danger" data-action="delete" data-id="' + item.id + '" aria-label="Excluir ' + escapeHtml(item.name) + '">×</button></div></div></article>';
  }
  function empty(message, detail) {
    return '<div class="empty-state"><strong>' + message + '</strong>' + detail + '</div>';
  }
  function renderGrid(id, items, message, detail) {
    const el = $(id); if (!el) return;
    el.innerHTML = items.length ? items.map(card).join('') : empty(message, detail);
  }
  function render() {
    const series = titles.filter(x => x.kind === 'serie');
    const movies = titles.filter(x => x.kind === 'filme');
    const watching = titles.filter(x => x.status === 'acompanhando');
    const watchlist = titles.filter(x => x.status === 'quero');
    const watched = titles.filter(x => x.status === 'assistido');
    $('stat-series').textContent = series.length;
    $('stat-movies').textContent = movies.length;
    $('stat-done').textContent = watched.length;
    renderGrid('continue-grid', watching.slice(0,4), 'Sua lista está esperando por você', 'Adicione uma série e acompanhe seu progresso por aqui.');
    renderGrid('watchlist-grid', watchlist.slice(0,4), 'Nenhum título por enquanto', 'Guarde aqui o que você quer assistir depois.');
    renderGrid('series-grid', series, 'Nenhuma série cadastrada', 'Use “Adicionar série” para começar sua biblioteca.');
    renderGrid('movies-grid', movies, 'Nenhum filme cadastrado', 'Adicione filmes para organizar seu acervo pessoal.');
    renderGrid('list-grid', watchlist, 'Sua lista está vazia', 'Adicione títulos que pretende assistir.');
    renderGrid('history-grid', watched, 'Seu histórico ainda está vazio', 'Quando marcar um título como assistido, ele aparecerá aqui.');
  }
  function openDialog(kind) {
    $('title-form').reset();
    $('title-kind').value = kind || 'serie';
    $('title-status').value = 'acompanhando';
    $('title-season').value = 1; $('title-episode').value = 0;
    toggleEpisodeFields();
    $('title-dialog').showModal();
    setTimeout(() => $('title-name').focus(), 50);
  }
  function toggleEpisodeFields() {
    $('episode-fields').hidden = $('title-kind').value !== 'serie';
  }
  function findTitle(id) { return titles.find(x => x.id === id); }

  document.addEventListener('click', event => {
    const pageButton = event.target.closest('[data-page]');
    if (pageButton) { navigate(pageButton.dataset.page); return; }
    const actionButton = event.target.closest('[data-action]');
    if (!actionButton) return;
    const action = actionButton.dataset.action;
    if (action === 'add') { openDialog(actionButton.dataset.kind); return; }
    const item = findTitle(actionButton.dataset.id);
    if (!item) return;
    if (action === 'delete') {
      if (!confirm('Excluir "' + item.name + '" da sua biblioteca?')) return;
      titles = titles.filter(x => x.id !== item.id); save(); render(); notify('Título removido.');
    } else if (action === 'done') {
      item.status = 'assistido'; save(); render(); notify('Marcado como assistido.');
    } else if (action === 'restore') {
      item.status = item.kind === 'serie' ? 'acompanhando' : 'quero'; save(); render(); notify('Título atualizado.');
    } else if (action === 'episode') {
      item.episode = Number(item.episode || 0) + 1;
      save(); render(); notify('Episódio atualizado.');
    }
  });

  $('title-kind').addEventListener('change', toggleEpisodeFields);
  $('close-dialog').addEventListener('click', () => $('title-dialog').close());
  $('title-form').addEventListener('submit', event => {
    event.preventDefault();
    const name = $('title-name').value.trim();
    if (!name) return;
    const kind = $('title-kind').value;
    titles.unshift({
      id: (window.crypto && crypto.randomUUID) ? crypto.randomUUID() : String(Date.now()) + Math.random(),
      name, kind, status: $('title-status').value,
      season: kind === 'serie' ? Math.max(1, Number($('title-season').value) || 1) : null,
      episode: kind === 'serie' ? Math.max(0, Number($('title-episode').value) || 0) : null,
      notes: $('title-notes').value.trim(), createdAt: new Date().toISOString()
    });
    save(); render(); $('title-dialog').close(); notify('Título salvo na sua biblioteca.');
  });

  $('global-search').addEventListener('input', event => {
    const query = event.target.value.trim().toLocaleLowerCase('pt-BR');
    if (!query) { render(); return; }
    const found = titles.filter(x => x.name.toLocaleLowerCase('pt-BR').includes(query));
    renderGrid('continue-grid', found, 'Nenhum resultado encontrado', 'Tente outro nome.');
    renderGrid('watchlist-grid', [], ' ', ' ');
    navigate('inicio');
  });
  document.querySelectorAll('.page-search').forEach(input => input.addEventListener('input', () => {
    const query = input.value.trim().toLocaleLowerCase('pt-BR');
    const all = input.dataset.target === 'series-grid' ? titles.filter(x => x.kind === 'serie') : input.dataset.target === 'movies-grid' ? titles.filter(x => x.kind === 'filme') : titles.filter(x => x.status === 'quero');
    const found = query ? all.filter(x => x.name.toLocaleLowerCase('pt-BR').includes(query)) : all;
    renderGrid(input.dataset.target, found, 'Nenhum resultado encontrado', 'Tente outro nome.');
  }));

  render();
})();