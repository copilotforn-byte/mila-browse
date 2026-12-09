(function () {
  'use strict';
  const $ = id => document.getElementById(id);
  const state = { private: false, quickLinks: [] };
  const expanded = { quick: true, bookmarks: true, recent: true };
  const rendered = { bookmarks: false, recent: false };
  const panelData = { bookmarks: [], recent: [] };
  const fullList = { bookmarks: false, recent: false };
  const iconRefresh = new Map();

  function safeUrl(value) {
    try {
      const url = new URL(String(value || ''));
      return (url.protocol === 'https:' || url.protocol === 'http:') && !!url.hostname;
    } catch (_) { return false; }
  }

  function host(value) {
    try { return new URL(value).hostname.replace(/^www\./i, ''); }
    catch (_) { return ''; }
  }

  function iconSources(value) {
    const url = new URL(value);
    const refresh = iconRefresh.get(url.hostname);
    const suffix = refresh ? '?mila_refresh=' + refresh : '';
    return [
      url.origin + '/favicon.ico' + suffix,
      'https://www.google.com/s2/favicons?domain_url=' + encodeURIComponent(url.origin) + '&sz=128' + (refresh ? '&mila_refresh=' + refresh : '')
    ];
  }

  function faviconNode(value, title, compact) {
    const sizeClass = compact ? 'link-favicon' : 'shortcut-favicon';
    const fallbackClass = compact ? 'link-fallback' : 'shortcut-fallback';
    const fallback = document.createElement('span');
    fallback.className = fallbackClass;
    fallback.textContent = (String(title || host(value) || '?').trim().charAt(0) || '?').toUpperCase();
    fallback.setAttribute('aria-hidden', 'true');
    if (!safeUrl(value)) return fallback;

    const image = document.createElement('img');
    image.className = sizeClass;
    image.alt = '';
    image.decoding = 'async';
    image.loading = 'lazy';
    image.referrerPolicy = 'no-referrer';
    const sources = iconSources(value);
    let index = 0;
    image.onerror = function () {
      index += 1;
      if (index < sources.length) image.src = sources[index];
      else image.replaceWith(fallback);
    };
    image.src = sources[0];
    return image;
  }

  function applyTheme() {
    const accent = /^#[0-9a-f]{6}$/i.test(state.accent || '') ? state.accent : '#20a88f';
    const strength = Math.max(0.10, Math.min(0.85, Number(state.accentStrength) || 0.26));
    document.documentElement.style.setProperty('--accent', accent);
    document.documentElement.style.setProperty('--accent-ink', /^#[0-9a-f]{6}$/i.test(state.accentForeground || '') ? state.accentForeground : '#ffffff');
    document.documentElement.style.setProperty('--panel-tint', (strength * 24).toFixed(1) + '%');
    document.documentElement.style.setProperty('--border-tint', (strength * 42).toFixed(1) + '%');
    document.documentElement.style.setProperty('--background-tint', (strength * 12).toFixed(1) + '%');
    document.body.classList.toggle('light', state.theme === 'light');
    document.body.classList.toggle('private', !!state.private);
    let wallpaper = '';
    const path = String(state.wallpaper || '');
    if (/^\/(assets\/wallpapers|profile-wallpapers)\/[A-Za-z0-9%_./-]+$/.test(path)) {
      wallpaper = 'url("' + path.replace(/"/g, '') + '")';
    } else if (state.wallpaperGradient && typeof state.wallpaperGradient === 'object') {
      const colors = [state.wallpaperGradient.start, state.wallpaperGradient.middle, state.wallpaperGradient.end];
      if (colors.every(color => /^#[0-9a-f]{6}$/i.test(String(color || '')))) {
        wallpaper = 'linear-gradient(145deg,' + colors.join(',') + ')';
      }
    }
    document.body.style.backgroundImage = wallpaper || 'none';
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.content = state.theme === 'light' ? '#eef2f6' : '#171d23';
  }

  function drawShortcuts(items) {
    const root = $('shortcuts');
    root.replaceChildren();
    const valid = (items || []).filter(item => item && safeUrl(item.url));
    valid.forEach(item => {
      const card = document.createElement('div');
      card.className = 'shortcut-card';
      const open = document.createElement('button');
      open.className = 'shortcut';
      open.type = 'button';
      open.append(faviconNode(item.url, item.title, false));
      const label = document.createElement('span');
      label.className = 'shortcut-name';
      label.textContent = item.title || host(item.url);
      open.append(label);
      open.addEventListener('click', () => Mila.openUrl(item.url));

      const more = document.createElement('button');
      more.className = 'shortcut-more';
      more.type = 'button';
      more.setAttribute('aria-label', 'Options');
      more.addEventListener('click', event => {
        event.preventDefault();
        event.stopPropagation();
        Mila.manageShortcut(item.url);
      });
      card.append(open, more);
      root.append(card);
    });
    const empty = $('quick-empty');
    if (empty) empty.hidden = valid.length !== 0;
  }

  function drawList(id, items, limit) {
    const root = $(id);
    root.replaceChildren();
    const valid = (items || []).map(item => typeof item === 'string'
      ? { url: item, title: host(item) } : item).filter(item => item && safeUrl(item.url));
    if (!valid.length) {
      const empty = document.createElement('div');
      empty.className = 'empty-label simple';
      empty.textContent = id === 'bookmarks' ? 'No bookmarks' : 'No recent visits';
      root.append(empty);
      return;
    }
    valid.slice(0, limit).forEach(item => {
      const button = document.createElement('button');
      button.className = 'link-item';
      button.type = 'button';
      button.append(faviconNode(item.url, item.title || host(item.url), true));
      const label = document.createElement('span');
      label.className = 'link-label';
      label.textContent = item.title || host(item.url);
      button.append(label);
      button.addEventListener('click', () => Mila.openUrl(item.url));
      root.append(button);
    });
  }

  function fetchPanel(id) {
    if (rendered[id] || state.private) return;
    try { panelData[id] = JSON.parse(Mila.getPanelData(id) || '[]'); }
    catch (_) { panelData[id] = []; }
    drawList(id, panelData[id], 3);
    const view = $(id + '-card').querySelector('.section-view');
    if (view) view.hidden = panelData[id].length <= 3;
    rendered[id] = true;
  }

  function setExpanded(id, value) {
    expanded[id] = !!value;
    const panel = $(id + '-panel');
    const card = $(id + '-card');
    const button = card.querySelector('.section-toggle');
    if (expanded[id] && (id === 'bookmarks' || id === 'recent')) fetchPanel(id);
    if (id === 'quick' && expanded[id]) drawShortcuts(state.quickLinks || []);
    panel.hidden = !expanded[id];
    button.setAttribute('aria-expanded', String(expanded[id]));
  }

  window.togglePanel = id => {
    if (id in expanded) setExpanded(id, !expanded[id]);
  };

  window.showAll = function (id) {
    if (id !== 'bookmarks' && id !== 'recent') return;
    fetchPanel(id);
    fullList[id] = !fullList[id];
    drawList(id, panelData[id], fullList[id] ? 60 : 3);
    const view = $(id + '-card').querySelector('.section-view');
    if (view) {
      view.textContent = fullList[id] ? 'Show less' : 'View all';
      view.setAttribute('aria-expanded', String(fullList[id]));
    }
  };

  window.doSearch = function (event) {
    event.preventDefault();
    const query = $('query').value.trim();
    if (query) Mila.search(query);
  };

  window.addShortcut = () => { if (!state.private) Mila.requestAddShortcut(); };

  window.reloadShortcutFavicon = function (value) {
    const normalized = host(value);
    if (normalized) iconRefresh.set(normalized, Date.now());
    drawShortcuts(state.quickLinks || []);
  };

  window.refreshMilaHome = function () {
    try { Object.assign(state, JSON.parse(Mila.getHomeData() || '{}')); }
    catch (_) { state.private = false; state.quickLinks = []; }
    applyTheme();
    drawShortcuts(state.private ? [] : (state.quickLinks || []));
    ['bookmarks', 'recent'].forEach(id => {
      rendered[id] = false;
      panelData[id] = [];
      fullList[id] = false;
    });
    if (state.private) {
      ['quick-card', 'bookmarks-card', 'recent-card'].forEach(id => { $(id).hidden = true; });
    } else {
      ['quick-card', 'bookmarks-card', 'recent-card'].forEach(id => { $(id).hidden = false; });
      setExpanded('quick', true);
      setExpanded('bookmarks', true);
      setExpanded('recent', true);
    }
  };

  window.refreshMilaHome();
})();
