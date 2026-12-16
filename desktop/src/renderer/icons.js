'use strict';

/**
 * Unified 24px-grid stroke icon system using currentColor.
 * Outline is default; filled variants mark active/selected states.
 */
function svg(body, { size = 18, strokeWidth = 1.8, fill = 'none', className = '' } = {}) {
  const cls = className ? ` class="ui-icon ${className}"` : ' class="ui-icon"';
  return `<svg${cls} viewBox="0 0 24 24" width="${size}" height="${size}" fill="${fill}" stroke="currentColor" stroke-width="${strokeWidth}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${body}</svg>`;
}

function solidSvg(body, { size = 18, className = '' } = {}) {
  const cls = className ? ` class="ui-icon ${className}"` : ' class="ui-icon"';
  return `<svg${cls} viewBox="0 0 24 24" width="${size}" height="${size}" fill="currentColor" aria-hidden="true">${body}</svg>`;
}

export const icons = {
  home: (active = false, size = 18) => active
    ? solidSvg('<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5.5v-6.5h-5V21H4a1 1 0 0 1-1-1v-9.5Z"/>', { size })
    : svg('<path d="M3 10.5 12 3l9 7.5"/><path d="M5 9.5V20a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V9.5"/>', { size }),

  search: (size = 18) =>
    svg('<circle cx="11" cy="11" r="7"/><path d="m20 20-3.8-3.8"/>', { size }),

  library: (active = false, size = 18) => active
    ? solidSvg('<path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2Zm1.5 5v2h8V7H8Zm0 4v2h6v-2H8Z"/>', { size })
    : svg('<path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20"/><path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2Z"/>', { size }),

  download: (size = 18) =>
    svg('<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/>', { size }),

  exportMp3: (size = 18) =>
    svg('<path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/><path d="M12 11v6"/><polyline points="9.5 14.5 12 17 14.5 14.5"/>', { size }),

  equalizer: (size = 18) =>
    svg('<line x1="4" y1="21" x2="4" y2="14"/><line x1="4" y1="10" x2="4" y2="3"/><line x1="12" y1="21" x2="12" y2="12"/><line x1="12" y1="8" x2="12" y2="3"/><line x1="20" y1="21" x2="20" y2="16"/><line x1="20" y1="12" x2="20" y2="3"/><line x1="1" y1="14" x2="6" y2="14"/><line x1="10" y1="8" x2="14" y2="8"/><line x1="18" y1="16" x2="22" y2="16"/>', { size }),

  importLink: (size = 18) =>
    svg('<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>', { size }),

  settings: (size = 18) =>
    svg('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.01a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51h.01a1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.01a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1Z"/>', { size }),

  plus: (size = 16) =>
    svg('<line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/>', { size }),

  close: (size = 16) =>
    svg('<line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/>', { size }),

  minimize: (size = 14) =>
    svg('<line x1="5" y1="12" x2="19" y2="12"/>', { size }),

  maximize: (size = 14) =>
    svg('<rect x="5" y="5" width="14" height="14" rx="2"/>', { size }),

  refresh: (size = 16) =>
    svg('<path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/>', { size }),

  arrowLeft: (size = 16) =>
    svg('<line x1="19" y1="12" x2="5" y2="12"/><polyline points="12 19 5 12 12 5"/>', { size }),

  play: (size = 18) =>
    solidSvg('<path d="M8 5.14v13.72a1 1 0 0 0 1.53.85l10.68-6.86a1 1 0 0 0 0-1.7L9.53 4.29A1 1 0 0 0 8 5.14Z"/>', { size, className: 'icon-play-tri' }),

  pause: (size = 18) =>
    solidSvg('<rect x="6" y="5" width="4" height="14" rx="1"/><rect x="14" y="5" width="4" height="14" rx="1"/>', { size }),

  heart: (filled = false, size = 17) => filled
    ? solidSvg('<path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78Z"/>', { size })
    : svg('<path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78Z"/>', { size }),

  check: (size = 16) =>
    svg('<polyline points="20 6 9 17 4 12"/>', { size, strokeWidth: 2 }),

  checkSquare: (checked = false, size = 16) => checked
    ? svg('<rect x="3" y="3" width="18" height="18" rx="4" fill="currentColor" fill-opacity="0.18"/><polyline points="8 12 11 15 16 9"/>', { size })
    : svg('<rect x="3" y="3" width="18" height="18" rx="4"/>', { size }),

  copy: (size = 16) =>
    svg('<rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>', { size }),

  edit: (size = 16) =>
    svg('<path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z"/>', { size }),

  trash: (size = 16) =>
    svg('<polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6"/><path d="M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/>', { size }),

  musicNote: (size = 24) =>
    svg('<path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/>', { size, strokeWidth: 1.7 }),

  folderPlus: (size = 16) =>
    svg('<path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/><line x1="12" y1="11" x2="12" y2="17"/><line x1="9" y1="14" x2="15" y2="14"/>', { size }),

  lyrics: (size = 17) =>
    svg('<line x1="4" y1="6" x2="20" y2="6"/><line x1="4" y1="12" x2="14" y2="12"/><line x1="4" y1="18" x2="17" y2="18"/>', { size }),

  repeat: (isOne = false, size = 17) => isOne
    ? svg('<polyline points="17 1 21 5 17 9"/><path d="M3 11V9a4 4 0 0 1 4-4h14"/><polyline points="7 23 3 19 7 15"/><path d="M21 13v2a4 4 0 0 1-4 4H3"/><path d="M11.5 10.5 13 9.5v5"/>', { size })
    : svg('<polyline points="17 1 21 5 17 9"/><path d="M3 11V9a4 4 0 0 1 4-4h14"/><polyline points="7 23 3 19 7 15"/><path d="M21 13v2a4 4 0 0 1-4 4H3"/>', { size }),

  waves: (size = 16) =>
    svg('<path d="M2 12c2-4 4-4 6 0s4 4 6 0 4-4 6 0"/>', { size }),

  disc: (size = 22) =>
    svg('<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="2.5"/>', { size }),

  zap: (size = 22) =>
    svg('<polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/>', { size }),

  flame: (size = 22) =>
    svg('<path d="M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5Z"/>', { size }),

  moon: (size = 22) =>
    svg('<path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79Z"/>', { size }),

  headphones: (size = 22) =>
    svg('<path d="M3 18v-6a9 9 0 0 1 18 0v6"/><path d="M21 19a2 2 0 0 1-2 2h-1a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h3zM3 19a2 2 0 0 0 2 2h1a2 2 0 0 0 2-2v-3a2 2 0 0 0-2-2H3z"/>', { size }),

  sparkles: (size = 18) =>
    svg('<path d="m12 3-1.9 5.8a2 2 0 0 1-1.3 1.3L3 12l5.8 1.9a2 2 0 0 1 1.3 1.3L12 21l1.9-5.8a2 2 0 0 1 1.3-1.3L21 12l-5.8-1.9a2 2 0 0 1-1.3-1.3Z"/>', { size }),

  image: (size = 16) =>
    svg('<rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m21 15-5-5L5 21"/>', { size })
};

export function renderCoverIcon(iconKey, size = 28) {
  switch (iconKey) {
    case 'heart': return icons.heart(true, size);
    case 'waves': return icons.waves(size);
    case 'disc': return icons.disc(size);
    case 'zap': return icons.zap(size);
    case 'flame': return icons.flame(size);
    case 'moon': return icons.moon(size);
    case 'headphones': return icons.headphones(size);
    case 'sparkles': return icons.sparkles(size);
    default: return icons.musicNote(size);
  }
}
