(function () {
  'use strict';

  const $ = id => document.getElementById(id);
  const safeUrl = value => /^https?:\/\//i.test(value || '');
  const rendered = { bookmarks: false, recent: false };
  const expanded = { quick: true, bookmarks: true, recent: true };
  const fullList = { bookmarks: false, recent: false };
  const panelData = { bookmarks: [], recent: [] };
  let state = {};

  function host(value) {
    try { return new URL(value).hostname.replace(/^www\./i, ''); }
    catch (_) { return value || ''; }
  }

  function faviconSources(rawUrl) {
    const parsed = new URL(rawUrl);
    const origin = parsed.origin;
    const hostname = parsed.hostname.toLowerCase();
    const key = 'mila-favicon-v7:' + hostname;
    const candidates = [];
    try {
      const cached = localStorage.getItem(key);
      if (cached) candidates.push(cached);
    } catch (_) { /* Storage can be disabled by the WebView provider. */ }
    candidates.push(
      'https://www.google.com/s2/favicons?domain_url=' + encodeURIComponent(origin) + '&sz=128',
      origin + '/favicon.ico',
      'https://icons.duckduckgo.com/ip3/' + hostname + '.ico'
    );
    return { key, candidates: [...new Set(candidates)] };
  }

  // The downloaded favicon is the displayed app icon itself: no colored backing tile,
  // inset padding, emoji, extra pictogram, or nested decorative container.
  function faviconNode(url, label, small) {
    const fallback = document.createElement('span');
    fallback.className = small ? 'link-favicon-fallback' : 'shortcut-favicon-fallback';
    fallback.setAttribute('aria-hidden', 'true');
    fallback.textContent = Array.from((label || host(url) || '?').trim())[0]?.toUpperCase() || '?';

    let sources;
    try { sources = faviconSources(url); }
    catch (_) { return fallback; }

    const image = document.createElement('img');
    image.className = small ? 'link-favicon' : 'shortcut-favicon';
    image.alt = '';
    image.loading = 'lazy';
    image.decoding = 'async';
    image.referrerPolicy = 'no-referrer';
    image.fetchPriority = small ? 'low' : 'auto';
    image.width = small ? 36 : 43;
    image.height = small ? 36 : 43;

    let index = 0;
    const tryNext = () => {
      if (index >= sources.candidates.length) {
        image.replaceWith(fallback);
        return;
      }
      image.src = sources.candidates[index++];
    };
    image.onerror = tryNext;
    image.onload = () => {
      if (image.naturalWidth > 0 && image.naturalHeight > 0) {
        try { localStorage.setItem(sources.key, image.src); } catch (_) { /* Best effort cache. */ }
      } else {
        tryNext();
      }
    };
    tryNext();
    return image;
  }

  function applyTheme() {
    const root = document.documentElement;
    const accent = state.accent || '#087f6f';
    root.style.setProperty('--accent', accent);
    root.style.setProperty('--accent-ink', state.accentForeground || '#ffffff');
    root.style.setProperty('--accent-secondary', state.accentSecondary || accent);
    root.style.setProperty('--accent-tertiary', state.accentTertiary || state.accentSecondary || accent);
    const strength = Math.max(0.0, Math.min(1.0, Number(state.accentStrength) || 0.56));
    const tint = (base, range) => (base + strength * range).toFixed(1) + '%';
    root.style.setProperty('--tint-background', tint(2, 8));
    root.style.setProperty('--tint-panel', tint(3, 12));
    root.style.setProperty('--tint-card', tint(4, 15));
    root.style.setProperty('--tint-border', tint(5, 16));
    const themeMeta = document.querySelector('meta[name="theme-color"]');
    if (themeMeta) themeMeta.content = getComputedStyle(root).getPropertyValue('--bg').trim() || '#1c2026';

    document.body.classList.toggle('light', state.theme === 'light');
    document.body.classList.toggle('private', !!state.private);

    const wallpaper = typeof state.wallpaper === 'string' ? state.wallpaper : '';
    const gradient = state.wallpaperGradient;
    if (!state.private && gradient &&
      /^#[0-9a-f]{6}$/i.test(gradient.start || '') &&
      /^#[0-9a-f]{6}$/i.test(gradient.middle || '') &&
      /^#[0-9a-f]{6}$/i.test(gradient.end || '')) {
      document.body.style.backgroundImage = `linear-gradient(135deg,${gradient.start},${gradient.middle},${gradient.end})`;
    } else if (!state.private && /^\/(assets|profile-wallpapers)\/[A-Za-z0-9_./%-]+$/.test(wallpaper)) {
      const overlay = 'linear-gradient(145deg,color-mix(in srgb,var(--accent) var(--tint-background),transparent),transparent 72%)';
      document.body.style.backgroundImage = `${overlay},url(${JSON.stringify(wallpaper)})`;
    } else {
      document.body.style.backgroundImage = '';
    }
    document.body.style.backgroundSize = document.body.style.backgroundImage ? 'cover' : '';
    document.body.style.backgroundPosition = document.body.style.backgroundImage ? 'center' : '';
    document.body.style.backgroundRepeat = document.body.style.backgroundImage ? 'no-repeat' : '';

    const add = $('add-shortcut-button');
    if (add) add.hidden = !!state.private;
    const input = $('query');
    if (input) input.placeholder = state.private ? 'Search privately or enter address' : 'Search or enter address';
  }

  function drawShortcuts(items) {
    const root = $('shortcuts');
    root.replaceChildren();
    const valid = (items || []).filter(item => item && safeUrl(item.url)).slice(0, 24);

    valid.forEach(item => {
      const title = item.title || host(item.url);
      const card = document.createElement('div');
      card.className = 'shortcut-card';

      const button = document.createElement('button');
      button.className = 'shortcut';
      button.type = 'button';
      button.append(faviconNode(item.url, title, false));
      const label = document.createElement('span');
      label.className = 'shortcut-name';
      label.textContent = title;
      button.append(label);
      button.addEventListener('click', event => {
        event.preventDefault();
        event.stopPropagation();
        Mila.openUrl(item.url);
      });

      const more = document.createElement('button');
      more.type = 'button';
      more.className = 'shortcut-more';
      more.setAttribute('aria-label', 'Manage ' + title);
      more.textContent = '⋮';
      more.addEventListener('click', event => {
        event.preventDefault();
        event.stopPropagation();
        Mila.manageShortcut(item.url);
      });

      card.append(button, more);
      root.append(card);
    });

    const empty = $('quick-empty');
    if (empty) {
      empty.hidden = valid.length > 0;
      empty.textContent = valid.length ? '' : 'Add a website to Quick access';
    }
  }

  function drawList(id, items, limit = 3) {
    const root = $(id);
    root.replaceChildren();
    const valid = (items || []).map(item => typeof item === 'string'
      ? { url: item, title: host(item) }
      : item).filter(item => item && safeUrl(item.url));

    if (!valid.length) {
      const empty = document.createElement('div');
      empty.className = 'empty-state';
      empty.textContent = id === 'bookmarks' ? 'Your saved pages will appear here' : 'Pages you visit will appear here';
      root.append(empty);
      return;
    }

    valid.slice(0, limit).forEach(item => {
      const title = item.title || host(item.url);
      const button = document.createElement('button');
      button.className = 'link-item';
      button.type = 'button';
      button.append(faviconNode(item.url, title, true));
      const labels = document.createElement('span');
      labels.className = 'link-labels';
      const name = document.createElement('span');
      name.className = 'link-title';
      name.textContent = title;
      const domain = document.createElement('span');
      domain.className = 'link-domain';
      domain.textContent = host(item.url);
      labels.append(name, domain);
      button.append(labels);
      button.addEventListener('click', event => {
        event.preventDefault();
        event.stopPropagation();
        Mila.openUrl(item.url);
      });
      root.append(button);
    });
  }

  function fetchPanel(id) {
    if (rendered[id]) return;
    let items = [];
    if (!state.private) {
      try { items = JSON.parse(Mila.getPanelData(id) || '[]'); }
      catch (_) { items = []; }
    }
    panelData[id] = items;
    drawList(id, items, fullList[id] ? 60 : 3);
    const viewAll = $(id + '-card')?.querySelector('.section-view');
    if (viewAll) viewAll.hidden = items.length <= 3;
    rendered[id] = true;
  }

  function setExpanded(id, value) {
    expanded[id] = !!value;
    const panel = $(id + '-panel');
    const card = $(id + '-card') || panel?.closest('.pill-card');
    const button = card?.querySelector('.pill-toggle');
    if (id === 'bookmarks' || id === 'recent') {
      if (expanded[id]) fetchPanel(id);
    }
    if (id === 'quick' && expanded[id]) drawShortcuts(state.quickLinks || []);
    if (panel) panel.hidden = !expanded[id];
    if (button) button.setAttribute('aria-expanded', String(expanded[id]));
    const viewAll = card?.querySelector('.section-view');
    if (viewAll) viewAll.setAttribute('aria-expanded', String(fullList[id] || false));
  }

  window.showAll = function (id) {
    if (id !== 'bookmarks' && id !== 'recent') return;
    if (!rendered[id]) fetchPanel(id);
    fullList[id] = !fullList[id];
    drawList(id, panelData[id], fullList[id] ? 60 : 3);
    const button = $(id + '-card')?.querySelector('.section-view');
    if (button) {
      button.textContent = fullList[id] ? 'Show less' : 'View all';
      button.setAttribute('aria-expanded', String(fullList[id]));
    }
  };

  window.doSearch = function (event) {
    event.preventDefault();
    const query = $('query').value.trim();
    if (query) Mila.search(query);
  };

  window.addShortcut = () => { if (!state.private) Mila.requestAddShortcut(); };
  window.togglePanel = id => setExpanded(id, !expanded[id]);

  window.reloadShortcutFavicon = function (url) {
    try {
      const hostname = new URL(url).hostname.toLowerCase();
      localStorage.removeItem('mila-favicon-v7:' + hostname);
    } catch (_) { /* Invalid old shortcuts are ignored. */ }
    drawShortcuts(state.quickLinks || []);
  };

  window.refreshMilaHome = function () {
    try { state = JSON.parse(Mila.getHomeData() || '{}'); }
    catch (_) { state = {}; }
    applyTheme();
    drawShortcuts(state.private ? [] : (state.quickLinks || []));
    rendered.bookmarks = false;
    rendered.recent = false;
    panelData.bookmarks = [];
    panelData.recent = [];
    fullList.bookmarks = false;
    fullList.recent = false;
    if (state.private) {
      ['quick-card', 'bookmarks-card', 'recent-card'].forEach(id => { const node = $(id); if (node) node.hidden = true; });
    } else {
      ['quick-card', 'bookmarks-card', 'recent-card'].forEach(id => { const node = $(id); if (node) node.hidden = false; });
      setExpanded('quick', true);
      setExpanded('bookmarks', true);
      setExpanded('recent', true);
      fetchPanel('bookmarks');
      fetchPanel('recent');
    }
  };

  window.refreshMilaHome();
})();
