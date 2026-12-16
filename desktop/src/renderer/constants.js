'use strict';

export const THEME_PRESETS = [
  { id: 'LIQUID_GLASS',     label: 'Жидкое стекло',     accent: '#7CC4FA' },
  { id: 'YANDEX_AMBER',     label: 'Яндекс Музыка',     accent: '#FED42B' },
  { id: 'DYNAMIC_AMBER',    label: 'Янтарный',          accent: '#F2B84B' },
  { id: 'AMOLED_PURE',      label: 'Чистый AMOLED',     accent: '#F4F6FA' },
  { id: 'DEEP_OCEAN',       label: 'Глубокий океан',    accent: '#38BDF8' },
  { id: 'MIDNIGHT_EMERALD', label: 'Изумрудная ночь',   accent: '#34D399' },
  { id: 'SAKURA_DUSK',      label: 'Сумеречная сакура', accent: '#F472B6' },
  { id: 'SUNSET_AMBER',     label: 'Закатный янтарь',   accent: '#FB923C' },
  { id: 'CRIMSON_VELVET',   label: 'Бархатный рубин',   accent: '#FB7185' },
  { id: 'ARCTIC_SLATE',     label: 'Арктический сланец', accent: '#94A3B8' },
  { id: 'GRAPHITE_AMBER',   label: 'Графит и янтарь',   accent: '#F2B84B' },
  { id: 'GRAPHITE_TEAL',    label: 'Графит и бирюза',   accent: '#4FD1C5' }
];

export const SURFACE_STYLES = [
  { id: 'LIQUID_GLASS',     label: 'Стекло',         desc: 'Полупрозрачные слои с размытием' },
  { id: 'DOLPHY_COLOR_UI',  label: 'ColorUI',        desc: 'Объёмный Material / ColorUI стиль из Dolphy' },
  { id: 'GRAPHITE',         label: 'Графит',         desc: 'Плотные матовые поверхности' },
  { id: 'AMOLED',           label: 'AMOLED',         desc: 'Чистый чёрный фон' }
];

export const FONT_CHOICES = [
  { id: 'PLUS_JAKARTA',  label: 'Plus Jakarta Sans' },
  { id: 'SPACE_GROTESK', label: 'Space Grotesk' },
  { id: 'MANROPE',       label: 'Manrope' },
  { id: 'MINECRAFT',     label: 'Minecraft' },
  { id: 'TERRARIA',      label: 'Terraria' }
];

export const UI_SCALE_OPTIONS = [
  { val: 0.85, label: '85%' },
  { val: 0.92, label: '92%' },
  { val: 1.0,  label: '100%' },
  { val: 1.1,  label: '110%' },
  { val: 1.2,  label: '120%' }
];

export const LIST_DENSITY_OPTIONS = [
  { id: 'compact',  label: 'Компактно' },
  { id: 'normal',   label: 'Стандарт' },
  { id: 'spacious', label: 'Просторно' }
];

export const CORNER_STYLE_OPTIONS = [
  { id: 'sharp',   label: 'Строгие' },
  { id: 'rounded', label: 'Округлые' },
  { id: 'soft',    label: 'Мягкие' }
];

export const ANIMATION_STYLE_OPTIONS = [
  { id: 'LIQUID_SPRING', label: 'Живые пружины' },
  { id: 'SNAPPY',        label: 'Быстрые' },
  { id: 'MINIMAL',       label: 'Минимум' }
];

export const PLAYLIST_COVER_PRESETS = [
  { id: 'ocean',    label: 'Океан',    bg: 'linear-gradient(135deg, #0F3460 0%, #16213E 55%, #0F2027 100%)', fg: '#7CC4FA' },
  { id: 'amber',    label: 'Янтарь',   bg: 'linear-gradient(135deg, #4A2C10 0%, #24170B 60%, #141115 100%)', fg: '#F2B84B' },
  { id: 'emerald',  label: 'Изумруд',  bg: 'linear-gradient(135deg, #0B3B2E 0%, #0E241E 60%, #0B1214 100%)', fg: '#34D399' },
  { id: 'crimson',  label: 'Рубин',    bg: 'linear-gradient(135deg, #4C1627 0%, #241019 60%, #120B10 100%)', fg: '#FB7185' },
  { id: 'graphite', label: 'Графит',   bg: 'linear-gradient(135deg, #272D3B 0%, #181C24 60%, #0E1015 100%)', fg: '#CBD5E1' },
  { id: 'sunset',   label: 'Закат',    bg: 'linear-gradient(135deg, #522414 0%, #2D1418 60%, #130D11 100%)', fg: '#FB923C' },
  { id: 'teal',     label: 'Бирюза',   bg: 'linear-gradient(135deg, #0E3A40 0%, #12232A 60%, #0B1115 100%)', fg: '#4FD1C5' },
  { id: 'indigo',   label: 'Индиго',   bg: 'linear-gradient(135deg, #1E244D 0%, #14182E 60%, #0D101B 100%)', fg: '#93C5FD' }
];

export const PLAYLIST_COVER_ICONS = [
  { id: 'music',      label: 'Нота' },
  { id: 'heart',      label: 'Сердце' },
  { id: 'waves',      label: 'Волна' },
  { id: 'disc',       label: 'Винил' },
  { id: 'headphones', label: 'Наушники' },
  { id: 'zap',        label: 'Молния' },
  { id: 'flame',      label: 'Огонь' },
  { id: 'moon',       label: 'Луна' }
];

export const HOME_MIXES = [
  { id: 'night',  title: 'Ночной драйв',    sub: 'Синтвейв и дарк-поп для дороги', query: 'night drive synthwave dark pop', color: '#3DA5A8' },
  { id: 'focus',  title: 'Фокус',           sub: 'Lo-Fi и спокойная электроника',  query: 'deep focus lo-fi ambient beats', color: '#6B8CE6' },
  { id: 'energy', title: 'Темп и бит',      sub: 'Плотное звучание под работу',    query: 'phonk electronic workout bass',  color: '#D97932' },
  { id: 'indie',  title: 'Пост-панк и инди', sub: 'Гитары, холодный бас и вокал',  query: 'молчат дома пост-панк инди',     color: '#A78BFA' }
];

export const WAVE_MOODS = [
  { id: 'default',   label: 'По вкусам',  query: 'top hits electronic indie' },
  { id: 'energetic', label: 'Бодрое',     query: 'energetic dance electronic phonk' },
  { id: 'calm',      label: 'Спокойное',  query: 'chill lo-fi acoustic ambient' },
  { id: 'sad',       label: 'Грустное',   query: 'melancholic indie slow post-punk' },
  { id: 'work',      label: 'Для работы', query: 'focus instrumental synthwave lo-fi' }
];

export const WAVE_NOVELTY_OPTIONS = [
  { id: 'familiar',  label: 'Знакомое' },
  { id: 'balanced',  label: 'Баланс' },
  { id: 'discovery', label: 'Открытия' }
];

export const WAVE_LANG_OPTIONS = [
  { id: 'all',  label: 'Любой язык' },
  { id: 'ru',   label: 'Русский' },
  { id: 'intl', label: 'Иностранный' }
];

export const QUICK_SEARCH_CHIPS = [
  'Скриптонит', 'Miyagi', 'Молчат Дома', 'Daft Punk', 'The Weeknd', 'Кино', 'Земфира', 'Lo-Fi Beats'
];

export const AUTO_DL_MODES = [
  { id: 'OFF',       label: 'Выключено', desc: 'Скачивать только вручную' },
  { id: 'WIFI_ONLY', label: 'При лайке', desc: 'Сохранять лайкнутый трек и текст в офлайн' },
  { id: 'ALWAYS',    label: 'Всегда и сразу', desc: 'Мгновенно сохранять любой лайкнутый трек на диск' }
];

export const CROSSFADE_OPTIONS = [0, 2, 4, 6, 8];

export const WINDOW_SIZE_PRESETS = [
  { id: 'compact', label: 'Компакт 760×580', width: 760, height: 580 },
  { id: 'medium',  label: 'Среднее 1040×700', width: 1040, height: 700 },
  { id: 'default', label: 'Стандарт 1280×820', width: 1280, height: 820 },
  { id: 'wide',    label: 'Широкое 1520×920', width: 1520, height: 920 }
];

export const PLAYER_CUSTOM_ITEMS = [
  { id: 'style-wave',      label: 'Волна',        category: 'Стили' },
  { id: 'style-vinyl',     label: 'Винил',        category: 'Стили' },
  { id: 'style-glass',     label: 'Стекло',       category: 'Стили' },
  { id: 'style-classic',   label: 'Классика',     category: 'Стили' },
  { id: 'source-badge',    label: 'Источник',     category: 'Верхняя панель' },
  { id: 'like',            label: 'Лайк',         category: 'Плеер' },
  { id: 'shuffle',         label: 'Перемешать',   category: 'Плеер' },
  { id: 'repeat',          label: 'Повтор',       category: 'Плеер' },
  { id: 'speed',           label: 'Скорость',     category: 'Панель инструментов' },
  { id: 'queue',           label: 'Очередь',      category: 'Панель инструментов' },
  { id: 'equalizer',       label: 'Эквалайзер',   category: 'Панель инструментов' },
  { id: 'volume',          label: 'Громкость',    category: 'Панель инструментов' },
  { id: 'lyrics-toggle',   label: 'Кнопка Текст', category: 'Панель инструментов' },
  { id: 'karaoke',         label: 'Караоке',      category: 'Текст песни' },
  { id: 'lyrics-refresh',  label: 'Перезагрузка', category: 'Текст песни' },
  { id: 'lyrics-panel',    label: 'Весь текст',   category: 'Текст песни' }
];

export function formatTime(ms) {
  const totalSec = Math.max(0, Math.floor((Number(ms) || 0) / 1000));
  const min = Math.floor(totalSec / 60);
  const sec = totalSec % 60;
  return `${min}:${sec < 10 ? '0' : ''}${sec}`;
}

export function formatBytes(bytes) {
  const b = Number(bytes) || 0;
  if (b < 1024) return `${b} Б`;
  if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} КБ`;
  if (b < 1024 * 1024 * 1024) return `${(b / (1024 * 1024)).toFixed(1)} МБ`;
  return `${(b / (1024 * 1024 * 1024)).toFixed(2)} ГБ`;
}

export function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function upgradeCoverUrl(rawUrl) {
  if (!rawUrl) return rawUrl;
  let s = String(rawUrl).trim();
  if (!/^https?:\/\//i.test(s)) return s;
  try {
    const u = new URL(s);
    if (u.hostname.includes('piped') && u.searchParams.get('host')) {
      u.hostname = u.searchParams.get('host');
      u.searchParams.delete('host');
      s = u.toString();
    }
  } catch (_) {}
  if (/googleusercontent\.com|ggpht\.com/i.test(s)) {
    s = s
      .replace(/=w\d+-h\d+[^?&#]*/gi, '=w1000-h1000-l95-rj')
      .replace(/=s\d+[^?&#]*/gi, '=s1000-rj');
  } else if (/yandex\.|yandex\.net/i.test(s)) {
    s = s.replace(/\/(?:50x50|100x100|150x150|200x200|300x300|400x400|600x600|%%)(?=$|[?/#])/g, '/1000x1000');
  } else if (/sndcdn\.com/i.test(s)) {
    s = s.replace(/-(?:small|badge|t67x67|t120x120|t200x200|t300x300|large)(?=\.)/gi, '-t500x500');
  }
  return s;
}

export function coverSrc(url, placeholder = '../../assets/placeholder.jpg') {
  if (!url) return placeholder;
  const s = upgradeCoverUrl(url);
  if (!s || s === placeholder) return placeholder;
  if (/^https?:\/\//i.test(s)) {
    return `qwsturs-media://cover?url=${encodeURIComponent(s)}`;
  }
  return s;
}

export function splitArtists(artistStr) {
  const raw = String(artistStr || '').trim();
  if (!raw || /неизвестный\s+исполнитель/i.test(raw)) return [];
  const parts = raw
    .split(/\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|×|;)\s*/i)
    .map(p => p.trim())
    .filter(p => p.length > 0);
  const seen = new Set();
  const out = [];
  for (const p of parts) {
    const key = p.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      out.push(p);
    }
  }
  return out.length ? out : [raw];
}
