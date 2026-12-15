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

  const packagedIcons = {
    'chatgpt.com': '/assets/home/icons/chatgpt.png',
    'google.com': '/assets/home/icons/google.png',
    'youtube.com': '/assets/home/icons/youtube.png',
    'gmail.com': '/assets/home/icons/gmail.png',
    'whatsapp.com': '/assets/home/icons/whatsapp.webp',
    'instagram.com': '/assets/home/icons/instagram.webp',
    'facebook.com': '/assets/home/icons/facebook.png',
    'reddit.com': '/assets/home/icons/reddit.png'
  };

  function siteIconKey(hostname) {
    const value = String(hostname || '').toLowerCase().replace(/^www\./, '');
    if (value === 'mail.google.com' || value.endsWith('.gmail.com')) return 'gmail.com';
    return Object.keys(packagedIcons).find(domain => value === domain || value.endsWith('.' + domain)) || '';
  }

  function iconSources(value) {
    const url = new URL(value);
    const refresh = iconRefresh.get(url.hostname);
    const suffix = refresh ? '?mila_refresh=' + refresh : '';
    const key = siteIconKey(url.hostname);
    const packaged = key ? packagedIcons[key] : '';
    const candidates = [
      packaged,
      url.origin + '/apple-touch-icon.png' + suffix,
      url.origin + '/apple-touch-icon-precomposed.png' + suffix,
      url.origin + '/android-chrome-512x512.png' + suffix,
      url.origin + '/favicon-192x192.png' + suffix,
      url.origin + '/favicon.png' + suffix,
      url.origin + '/favicon.ico' + suffix
    ];
    return [...new Set(candidates.filter(Boolean))];
  }

  function fallbackIcon() {
    const fallback = document.createElement('span');
    fallback.className = 'quick-fallback';
    fallback.setAttribute('aria-hidden', 'true');
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', '1.7');
    svg.setAttribute('stroke-linecap', 'round');
    svg.setAttribute('stroke-linejoin', 'round');
    const paths = [
      ['circle', { cx: '12', cy: '12', r: '9' }],
      ['path', { d: 'M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18' }]
    ];
    paths.forEach(([tag, attributes]) => {
      const element = document.createElementNS('http://www.w3.org/2000/svg', tag);
      Object.entries(attributes).forEach(([name, item]) => element.setAttribute(name, item));
      svg.append(element);
    });
    fallback.append(svg);
    return fallback;
  }

  function faviconNode(value) {
    const fallback = fallbackIcon();
    if (!safeUrl(value)) return fallback;

    const image = document.createElement('img');
    image.className = 'quick-favicon';
    image.alt = '';
    image.decoding = 'async';
    image.loading = 'eager';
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
    const strength = Math.max(0.10, Math.min(1.00, Number(state.accentStrength) || 0.26));
    document.documentElement.style.setProperty('--accent', accent);
    document.documentElement.style.setProperty('--accent-ink', /^#[0-9a-f]{6}$/i.test(state.accentForeground || '') ? state.accentForeground : '#ffffff');
    document.documentElement.style.setProperty('--panel-tint', (strength * 44).toFixed(1) + '%');
    document.documentElement.style.setProperty('--border-tint', (strength * 68).toFixed(1) + '%');
    document.documentElement.style.setProperty('--background-tint', (strength * 20).toFixed(1) + '%');
    const iconRadius = Math.max(8, Math.min(48, Number(state.iconCornerRadiusPercent) || 23.5));
    const iconSize = Math.max(28, Math.min(48, Number(state.quickAccessIconSizeDp) || 38));
    document.documentElement.style.setProperty('--profile-icon-radius', iconRadius.toFixed(1) + '%');
    document.documentElement.style.setProperty('--quick-access-icon-size', iconSize.toFixed(0) + 'px');
    document.body.classList.toggle('light', state.theme === 'light');
    document.documentElement.classList.toggle('amoled', !!state.amoled);
    document.body.classList.toggle('amoled', !!state.amoled);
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
    if (meta) meta.content = state.theme === 'light' ? '#eef2f6' : state.amoled ? '#000000' : '#171d23';
  }

  // One profile-aware Quick Access renderer is used by every normal profile.
  // The same 23.5% icon radius and icon-first layout as the profile Apps view.
  function renderQuickAccess(items) {
    const root = $('shortcuts');
    // Element.replaceChildren() is missing from some Android 9 System WebView builds.
    // textContent clears the same subtree and is supported by the browser's full API range.
    root.textContent = '';
    const valid = (items || []).filter(item => item && safeUrl(item.url));
    valid.forEach(item => {
      const card = document.createElement('article');
      card.className = 'quick-item';
      const open = document.createElement('button');
      open.className = 'quick-open';
      open.type = 'button';
      open.setAttribute('aria-label', 'Open ' + (item.title || host(item.url)));
      open.append(faviconNode(item.url));
      const label = document.createElement('span');
      label.className = 'quick-name';
      label.textContent = item.title || host(item.url);
      open.addEventListener('click', () => Mila.openUrl(item.url));

      const caption = document.createElement('div');
      caption.className = 'quick-caption';
      const balance = document.createElement('span');
      balance.className = 'quick-caption-balance';
      balance.setAttribute('aria-hidden', 'true');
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
      caption.append(balance, label, more);
      card.append(open, caption);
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
