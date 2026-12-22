import type { Category } from '../types';

type Kind = 'rose' | 'peony' | 'tulip' | 'daisy' | 'orchid';
interface Style {
  kind: Kind;
  bg: string;
  paper: string;
  ribbon: string;
  petals: [string, string, string];
}

const s = (kind: Kind, bg: string, paper: string, ribbon: string, petals: Style['petals']): Style => ({ kind, bg, paper, ribbon, petals });

const BY_SLUG: Record<string, Style> = {
  'red-roses': s('rose', '#f6e1dc', '#d9b48f', '#5b1a36', ['#a3132f', '#c92a43', '#e8697a']),
  'white-roses': s('rose', '#dfe6da', '#8fa98b', '#f7f2e8', ['#d9ccb0', '#fbf7ee', '#fffdf8']),
  'blush-roses': s('rose', '#f8e8e4', '#e9cfc4', '#a9566a', ['#d9808a', '#efa9ab', '#fbd3cf']),
  'pink-peonies': s('peony', '#f9e3ec', '#f3eadc', '#b02a67', ['#d6468a', '#ee7fb0', '#f9bdd5']),
  'coral-peonies': s('peony', '#fbe6da', '#cfa983', '#2f5d50', ['#e2573f', '#f4816a', '#fbb4a1']),
  'white-peonies': s('peony', '#e4e1ee', '#b9b0d0', '#5b4a86', ['#dfcfc4', '#f8efe8', '#fffaf5']),
  'spring-tulips': s('tulip', '#e6efd8', '#e2c79c', '#d95d39', ['#e8577b', '#f2a93b', '#e8452f']),
  'purple-tulips': s('tulip', '#ece3f3', '#e7ddd0', '#4b2371', ['#6d2f9c', '#8c4fbd', '#b183d6']),
  'yellow-tulips': s('tulip', '#fcefc9', '#9db7a5', '#b7791f', ['#eaa300', '#f7c325', '#ffda5c']),
  'meadow-mix': s('daisy', '#e3eedd', '#cdb08a', '#3b6e8f', ['#fffaf0', '#8aa6e0', '#f5b83d']),
  'garden-mix': s('daisy', '#f6e6d8', '#7f9c8a', '#8c2f39', ['#e8645a', '#f7a8b8', '#b583d0']),
  'orchid-dream': s('orchid', '#e2e9f2', '#3f3a5c', '#e0a7c6', ['#c0398b', '#f2d6ea', '#fdf3fa']),
};

const BY_CATEGORY: Record<Category, string> = {
  ROSES: 'blush-roses',
  PEONIES: 'pink-peonies',
  TULIPS: 'spring-tulips',
  MIXED: 'garden-mix',
  EXOTIC: 'orchid-dream',
};

const turn = (count: number) => Array.from({ length: count }, (_, i) => (360 / count) * i);

function Head({ kind, petals: [dark, mid, light], i }: { kind: Kind; petals: Style['petals']; i: number }) {
  switch (kind) {
    case 'rose':
      return (
        <>
          <circle r="28" fill={mid} stroke={dark} strokeWidth="2" />
          {turn(3).map((a) => (
            <path key={a} d="M-23 5C-23 23 7 30 20 14C7 21-12 18-23 5Z" fill={light} stroke={dark} strokeWidth="1.5" transform={`rotate(${a + i * 37})`} />
          ))}
          <path d="M-13-2C-11-17 12-17 14-1C15 11 0 16-7 7C-12 0-5-10 3-6C10-2 6 6 0 3" fill="none" stroke={dark} strokeWidth="3" strokeLinecap="round" />
        </>
      );
    case 'peony':
      return (
        <>
          {turn(8).map((a) => (
            <circle key={a} cy="-18" r="14" fill={light} stroke={mid} strokeWidth="1.5" transform={`rotate(${a + i * 11})`} />
          ))}
          {turn(6).map((a) => (
            <circle key={a} cy="-10" r="11" fill={mid} stroke={dark} strokeWidth="1" transform={`rotate(${a + i * 23})`} />
          ))}
          <circle r="8" fill={dark} />
          {turn(5).map((a) => (
            <circle key={a} cy="-4" r="1.8" fill="#f8cf5a" transform={`rotate(${a})`} />
          ))}
        </>
      );
    case 'tulip': {
      // Each tulip takes its own shade so neighbours stay distinct.
      const fill = [dark, mid, light][i % 3];
      return (
        <g transform={`rotate(${(i % 5) * 7 - 14}) scale(1.15)`}>
          <path d="M-18-18C-24 8-14 26 0 26S24 8 18-18L9-6L0-28L-9-6Z" fill={fill} stroke={dark} strokeWidth="1.5" strokeLinejoin="round" />
          <path d="M0-28C-12-10-12 14 0 26C12 14 12-10 0-28Z" fill="#fff" opacity=".22" />
        </g>
      );
    }
    case 'daisy': {
      const fill = [dark, mid, light][i % 3];
      return (
        <g transform="scale(1.12)">
          {turn(i % 2 ? 6 : 10).map((a) => (
            <ellipse key={a} cy="-15" rx={i % 2 ? 10 : 5.5} ry="13" fill={fill} stroke="#00000022" transform={`rotate(${a})`} />
          ))}
          <circle r="8" fill={i % 3 === 2 ? '#7a3b12' : '#f2b21d'} />
        </g>
      );
    }
    case 'orchid':
      return (
        <g transform={`rotate(${(i % 3) * 18 - 18}) scale(1.1)`}>
          {[0, 130, 230].map((a) => (
            <path key={a} d="M0 0C-12-8-10-28 0-31C10-28 12-8 0 0Z" fill={light} stroke={dark} strokeWidth="1" transform={`rotate(${a})`} />
          ))}
          {[68, 292].map((a) => (
            <path key={a} d="M0 0C-24-4-22-30-2-30C18-30 22-6 0 0Z" fill={mid} stroke={dark} strokeWidth="1" transform={`rotate(${a})`} />
          ))}
          <path d="M-9 4C-12 18-4 22 0 16C4 22 12 18 9 4C5-2-5-2-9 4Z" fill={dark} />
          <circle cy="1" r="4" fill="#ffd45e" />
        </g>
      );
  }
}

const HEADS: [number, number][] = [
  [103, 74], [159, 56], [215, 76], [80, 122], [134, 112], [190, 108], [236, 124],
];

export function BouquetArt({ slug, category, className }: { slug?: string; category?: Category; className?: string }) {
  const style = BY_SLUG[slug ?? ''] ?? BY_SLUG[BY_CATEGORY[category ?? 'MIXED']];
  return (
    <svg viewBox="0 0 320 260" className={className} aria-hidden="true" preserveAspectRatio="xMidYMid slice">
      <rect width="320" height="260" fill={style.bg} />
      <g transform="translate(3 0)">
        <g stroke="#3f7048" strokeWidth="4" fill="none" strokeLinecap="round">
          {HEADS.map(([x, y]) => (
            <path key={x} d={`M${x} ${y}Q${(x + 157) / 2} ${y + 60} 157 214`} />
          ))}
        </g>
        <g fill="#4f855a">
          {[[68, 92, -55], [250, 92, 55], [126, 56, -20], [195, 56, 24], [56, 144, -80], [260, 146, 80]].map(([x, y, a]) => (
            <path key={`${x}-${y}`} d="M0-24C14-10 14 10 0 24C-14 10-14-10 0-24Z" transform={`translate(${x} ${y}) rotate(${a})`} />
          ))}
        </g>
        {HEADS.map(([x, y], i) => (
          <g key={x} transform={`translate(${x} ${y})`}>
            <Head kind={style.kind} petals={style.petals} i={i} />
          </g>
        ))}
        <path d="M66 132L157 166L249 132L181 252H134Z" fill={style.paper} />
        <path d="M66 132L157 166L134 252Z" fill="#000" opacity=".08" />
        <path d="M249 132L157 166L175 252L181 252Z" fill="#fff" opacity=".18" />
        <g fill={style.ribbon} stroke="#00000030">
          <path d="M157 206C136 188 116 198 126 212C134 221 150 214 157 206Z" />
          <path d="M157 206C178 188 198 198 188 212C180 221 164 214 157 206Z" />
          <path d="M153 208L137 242L148 239L152 248L160 210Z" />
          <path d="M161 208L178 241L167 239L163 248L154 210Z" />
          <circle cx="157" cy="207" r="7" />
        </g>
      </g>
    </svg>
  );
}
