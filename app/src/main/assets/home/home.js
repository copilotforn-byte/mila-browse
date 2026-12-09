(function () {
  'use strict';
  const $ = id => document.getElementById(id);
  const state = { private: false, quickLinks: [] };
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
      url.origin + '/apple-touch-icon.png' + suffix,
      url.origin + '/android-chrome-512x512.png' + suffix,
      url.origin + '/favicon-192x192.png' + suffix,
      url.origin + '/favicon.png' + suffix
    ];
  }

  function faviconNode(value, title) {
    const fallback = document.createElement('span');
    fallback.className = 'quick-fallback';
    fallback.textContent = (String(title || host(value) || '?').trim().charAt(0) || '?').toUpperCase();
    fallback.setAttribute('aria-hidden', 'true');
    if (!safeUrl(value)) return fallback;

    const image = document.createElement('img');
    image.className = 'quick-favicon';
    image.alt = '';
    image.decoding = 'async';
    image.loading = 'lazy';
    image.referrerPolicy = 'no-referrer';
    const sources = iconSources(value);
    let index = 0;
    let bestSmallUrl = '';
    let bestSmallSide = 0;
    function finishIconSearch() {
      if (bestSmallUrl && image.src !== bestSmallUrl) {
        image.src = bestSmallUrl;
        return;
      }
      if (bestSmallSide > 0) {
        const size = Number(state.quickAccessIconSizeDp) || 38;
        image.style.width = Math.min(size, image.naturalWidth || bestSmallSide) + 'px';
        image.style.height = Math.min(size, image.naturalHeight || bestSmallSide) + 'px';
      } else image.replaceWith(fallback);
    }
    function nextIconSource() {
      index += 1;
      if (index < sources.length) image.src = sources[index];
      else finishIconSearch();
    }
    image.onerror = nextIconSource;
    image.onload = function () {
      const width = image.naturalWidth || 0;
      const height = image.naturalHeight || 0;
      const shortSide = Math.min(width, height);
      if (width >= 144 && height >= 144) {
        const size = Number(state.quickAccessIconSizeDp) || 38;
        image.style.width = Math.min(size, width) + 'px';
        image.style.height = Math.min(size, height) + 'px';
        return;
      }
      // 16/32px favicons are still real website icons. Keep the best small source
      // as a fallback if every high-resolution touch icon is absent.
      if (shortSide >= 16 && shortSide > bestSmallSide) {
        bestSmallSide = shortSide;
        bestSmallUrl = image.currentSrc || image.src;
      }
      nextIconSource();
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
    const iconRadius = Math.max(8, Math.min(48, Number(state.iconCornerRadiusPercent) || 23.5));
    const iconSize = Math.max(28, Math.min(48, Number(state.quickAccessIconSizeDp) || 38));
    document.documentElement.style.setProperty('--profile-icon-radius', iconRadius.toFixed(1) + '%');
    document.documentElement.style.setProperty('--quick-access-icon-size', iconSize.toFixed(0) + 'px');
    document.body.classList.toggle('light', state.theme === 'light');
    document.body.classList.toggle('private', !!state.private);
    let wallpaper = '';
    const path = String(state.wallpaper || '');
    if (/^\/(assets\/wallpapers|profile-wallpapers|app-wallpapers)\/[A-Za-z0-9%_./-]+$/.test(path)) {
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

  // One profile-aware Quick Access renderer is used by every normal profile.
  // The same 23.5% icon radius and icon-first layout as the profile Apps view.
  function renderQuickAccess(items) {
    const root = $('shortcuts');
    root.replaceChildren();
    const valid = (items || []).filter(item => item && safeUrl(item.url));
    valid.forEach(item => {
      const card = document.createElement('article');
      card.className = 'quick-item';
      const open = document.createElement('button');
      open.className = 'quick-open';
      open.type = 'button';
      open.setAttribute('aria-label', 'Open ' + (item.title || host(item.url)));
      open.append(faviconNode(item.url, item.title));
      const label = document.createElement('span');
      label.className = 'quick-name';
      label.textContent = item.title || host(item.url);
      open.append(label);
      open.addEventListener('click', () => Mila.openUrl(item.url));

      const more = document.createElement('button');
      more.className = 'quick-more';
      more.type = 'button';
      more.setAttribute('aria-label', 'Options for ' + (item.title || host(item.url)));
      more.textContent = '⋮';
      more.addEventListener('click', event => {
        event.preventDefault();
        event.stopPropagation();
        Mila.manageShortcut(item.url);
      });
      card.append(open, more);
      root.append(card);
    });
    $('quick-empty').hidden = valid.length !== 0;
    $('add-shortcut-button').hidden = !!state.private;
    $('quick-access').hidden = !!state.private;
  }

  window.doSearch = function (event) {
    event.preventDefault();
    const query = $('query').value.trim();
    if (query) Mila.search(query);
  };

  window.addShortcut = () => { if (!state.private) Mila.requestAddShortcut(); };

  window.reloadShortcutFavicon = function (value) {
    const normalized = host(value);
    if (normalized) iconRefresh.set(normalized, Date.now());
    renderQuickAccess(state.quickLinks || []);
  };

  window.refreshMilaHome = function () {
    try { Object.assign(state, JSON.parse(Mila.getHomeData() || '{}')); }
    catch (_) { state.private = false; state.quickLinks = []; }
    document.body.classList.toggle('private', !!state.private);
    applyTheme();
    renderQuickAccess(state.quickLinks || []);
  };

  window.refreshMilaHome();
})();
