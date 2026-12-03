// Generated from the Android app's ui/Avatars.kt by a script, so the web app draws the same pictures (animals and characters, each on a round coloured frame).
export interface AvatarDef { id: string; name: string; group: string; hue: number; art: (a: Art) => void }

export class Art {
  s = "";
  hsv(h: number, s: number, v: number) {
    const f = (n: number) => { const k = (n + h / 60) % 6; return Math.round((v - v * s * Math.max(0, Math.min(k, 4 - k, 1))) * 255); };
    return `rgb(${f(5)},${f(3)},${f(1)})`;
  }
  white = this.hsv(0, 0, 1);
  ink = this.hsv(240, 0.3, 0.16);
  oval = (cx: number, cy: number, rx: number, ry: number, c: string) => { this.s += `<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="${c}"/>`; };
  dot = (cx: number, cy: number, r: number, c: string) => this.oval(cx, cy, r, r, c);
  box = (l: number, t: number, r: number, b: number, round: number, c: string) => { this.s += `<rect x="${l}" y="${t}" width="${r - l}" height="${b - t}" rx="${round}" fill="${c}"/>`; };
  tri = (x1: number, y1: number, x2: number, y2: number, x3: number, y3: number, c: string) => { this.s += `<path d="M${x1} ${y1}L${x2} ${y2}L${x3} ${y3}Z" fill="${c}"/>`; };
  line = (x1: number, y1: number, x2: number, y2: number, w: number, c: string) => { this.s += `<path d="M${x1} ${y1}L${x2} ${y2}" stroke="${c}" stroke-width="${w}" stroke-linecap="round" fill="none"/>`; };
  /** A smile: the lower half of an ellipse, as a line (from 20 to 160 degrees, like the app). */
  smile = (cx: number, cy: number, rx: number, ry: number, w: number, c: string = this.ink) => {
    const p = (d: number) => [cx + rx * Math.cos((d * Math.PI) / 180), cy + ry * Math.sin((d * Math.PI) / 180)];
    const [x1, y1] = p(20), [x2, y2] = p(160);
    this.s += `<path d="M${x1} ${y1}A${rx} ${ry} 0 0 1 ${x2} ${y2}" stroke="${c}" stroke-width="${w}" stroke-linecap="round" fill="none"/>`;
  };
  beady = (y: number, gap: number, rad: number) => { for (const s of [-1, 1]) this.dot(50 + s * gap, y, rad, this.ink); };
  shoulders = (c: string) => this.oval(50, 104, 36, 22, c);
}

const a = (id: string, name: string, group: string, hue: number, art: (a: Art) => void): AvatarDef => ({ id, name, group, hue, art });

export const AVATARS: AvatarDef[] = [
  a("bear", "Bear", "Animals", 335, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(245, 0.5, 0.35))
            dot(27, 31, 11, hsv(25, 0.6, 0.5)); dot(73, 31, 11, hsv(25, 0.6, 0.5)); dot(27, 31, 5.5, hsv(20, 0.4, 0.8)); dot(73, 31, 5.5, hsv(20, 0.4, 0.8))
            dot(50, 55, 28, hsv(25, 0.6, 0.58)); oval(50, 66, 13, 10, hsv(30, 0.3, 0.88))
            oval(50, 61, 5, 3.5, ink); line(50, 63, 50, 68, 1.6, ink); smile(50, 66, 6, 4, 1.6); beady(48, 11, 3.2)
  }),
  a("cat", "Cat", "Animals", 85, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(280, 0.5, 0.5))
            tri(24, 18, 40, 34, 22, 46, hsv(215, 0.1, 0.5)); tri(76, 18, 60, 34, 78, 46, hsv(215, 0.1, 0.5))
            tri(27, 26, 36, 36, 26, 42, hsv(350, 0.35, 0.9)); tri(73, 26, 64, 36, 74, 42, hsv(350, 0.35, 0.9))
            dot(50, 56, 28, hsv(215, 0.1, 0.5)); oval(50, 66, 14, 10, hsv(0, 0, 0.92))
            for (const s of [-1, 1]) { oval(50 + s * 11, 50, 5.5, 4.2, hsv(55, 0.8, 0.95)); oval(50 + s * 11, 50, 1.6, 4, ink) }
            tri(46.5, 60, 53.5, 60, 50, 64, hsv(350, 0.45, 0.9)); smile(45, 66, 5, 3, 1.4); smile(55, 66, 5, 3, 1.4)
            for (const s of [-1, 1]) { line(50 + s * 18, 63, 50 + s * 34, 60, 1.2, white); line(50 + s * 18, 67, 50 + s * 34, 69, 1.2, white) }
  }),
  a("fox", "Fox", "Animals", 165, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(190, 0.7, 0.5))
            tri(22, 14, 42, 34, 20, 48, hsv(20, 0.85, 0.95)); tri(78, 14, 58, 34, 80, 48, hsv(20, 0.85, 0.95))
            tri(24, 20, 34, 32, 24, 38, ink); tri(76, 20, 66, 32, 76, 38, ink)
            dot(50, 54, 28, hsv(20, 0.85, 0.95))
            tri(22, 58, 50, 84, 40, 64, white); tri(78, 58, 50, 84, 60, 64, white); oval(50, 69, 9, 8, white)
            oval(50, 78, 4.5, 3.2, ink); beady(52, 12, 3.2)
  }),
  a("owl", "Owl", "Animals", 175, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(20, 0.4, 0.3))
            tri(24, 18, 42, 32, 24, 46, hsv(28, 0.55, 0.45)); tri(76, 18, 58, 32, 76, 46, hsv(28, 0.55, 0.45))
            dot(50, 54, 30, hsv(28, 0.55, 0.5)); oval(50, 72, 15, 11, hsv(30, 0.25, 0.85))
            dot(36, 50, 13, hsv(35, 0.2, 0.92)); dot(64, 50, 13, hsv(35, 0.2, 0.92))
            dot(37, 50, 8, hsv(40, 0.9, 0.95)); dot(63, 50, 8, hsv(40, 0.9, 0.95)); dot(37, 50, 4.5, ink); dot(63, 50, 4.5, ink)
            tri(45, 58, 55, 58, 50, 70, hsv(30, 0.9, 0.95))
  }),
  a("panda", "Panda", "Animals", 25, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(0, 0, 0.25))
            dot(27, 29, 11, ink); dot(73, 29, 11, ink)
            dot(50, 54, 29, hsv(0, 0, 0.97))
            oval(38, 50, 8, 10.5, ink); oval(62, 50, 8, 10.5, ink); dot(38, 49, 3, white); dot(62, 49, 3, white)
            oval(50, 62, 5, 3.5, ink); smile(50, 64, 6, 5, 1.6)
  }),
  a("bunny", "Bunny", "Animals", 15, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(210, 0.5, 0.6))
            oval(36, 24, 8, 22, hsv(30, 0.05, 0.95)); oval(64, 24, 8, 22, hsv(30, 0.05, 0.95)); oval(36, 26, 3.5, 15, hsv(350, 0.3, 0.95)); oval(64, 26, 3.5, 15, hsv(350, 0.3, 0.95))
            dot(50, 60, 26, hsv(30, 0.05, 0.95)); beady(56, 11, 3.2)
            oval(50, 65, 4, 3, hsv(350, 0.45, 0.9)); smile(50, 67, 5, 4, 1.5)
            for (const s of [-1, 1]) { line(50 + s * 14, 64, 50 + s * 28, 62, 1.1, hsv(0, 0, 0.7)); line(50 + s * 14, 68, 50 + s * 28, 70, 1.1, hsv(0, 0, 0.7)) }
  }),
  a("lion", "Lion", "Animals", 60, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(215, 0.75, 0.7))
            dot(50, 52, 38, hsv(22, 0.75, 0.6)); dot(50, 54, 26, hsv(42, 0.7, 0.97))
            dot(30, 34, 7, hsv(30, 0.6, 0.9)); dot(70, 34, 7, hsv(30, 0.6, 0.9))
            oval(50, 65, 12, 9, hsv(45, 0.25, 0.98)); oval(50, 60, 5, 3.5, ink); smile(50, 65, 7, 4, 1.6); beady(50, 10, 3)
  }),
  a("frog", "Frog", "Animals", 130, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(45, 0.8, 0.9))
            oval(50, 62, 32, 26, hsv(110, 0.65, 0.75)); oval(50, 74, 20, 10, hsv(90, 0.4, 0.92))
            dot(33, 37, 12, hsv(110, 0.65, 0.75)); dot(67, 37, 12, hsv(110, 0.65, 0.75)); dot(33, 37, 8, white); dot(67, 37, 8, white); dot(34, 38, 4.2, ink); dot(66, 38, 4.2, ink)
            smile(50, 62, 20, 11, 2); dot(44, 56, 1.2, ink); dot(56, 56, 1.2, ink)
  }),
  a("penguin", "Penguin", "Animals", 200, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            oval(50, 60, 32, 38, hsv(220, 0.3, 0.22)); oval(50, 68, 22, 28, white); oval(50, 40, 24, 18, hsv(220, 0.3, 0.22))
            oval(50, 46, 18, 12, white); beady(42, 9, 3); dot(41, 41, 1, white); dot(59, 41, 1, white)
            tri(43, 50, 57, 50, 50, 60, hsv(32, 0.9, 1)); oval(30, 92, 10, 4, hsv(32, 0.9, 1)); oval(70, 92, 10, 4, hsv(32, 0.9, 1))
  }),
  a("dog", "Dog", "Animals", 45, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(5, 0.6, 0.75))
            oval(24, 50, 10, 20, hsv(25, 0.6, 0.4)); oval(76, 50, 10, 20, hsv(25, 0.6, 0.4))
            dot(50, 54, 27, hsv(33, 0.5, 0.85)); oval(50, 66, 14, 11, hsv(35, 0.2, 0.97))
            oval(50, 60, 5.5, 4, ink); line(50, 62, 50, 68, 1.5, ink); smile(50, 66, 7, 5, 1.6); oval(50, 74, 4, 5, hsv(350, 0.55, 0.92)); beady(48, 11, 3.2)
  }),
  a("robot", "Robot", "Characters", 210, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(215, 0.2, 0.5))
            line(50, 14, 50, 26, 2.5, hsv(215, 0.15, 0.7)); dot(50, 13, 4, hsv(0, 0.8, 0.95))
            box(22, 26, 78, 78, 12, hsv(215, 0.12, 0.82)); box(28, 38, 72, 60, 8, hsv(220, 0.4, 0.2))
            dot(40, 49, 5, hsv(175, 0.8, 1)); dot(60, 49, 5, hsv(175, 0.8, 1))
            box(36, 66, 64, 72, 3, hsv(220, 0.3, 0.3)); for (const x of [42, 50, 58]) line(x, 66, x, 72, 1.2, hsv(215, 0.12, 0.82))
            box(16, 42, 22, 60, 3, hsv(215, 0.15, 0.65)); box(78, 42, 84, 60, 3, hsv(215, 0.15, 0.65))
  }),
  a("alien", "Alien", "Characters", 270, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(300, 0.4, 0.4))
            oval(50, 52, 29, 34, hsv(105, 0.55, 0.85))
            for (const s of [-1, 1]) { oval(50 + s * 14, 54, 9, 13, ink); dot(50 + s * 12, 49, 2.4, white) }
            smile(50, 72, 7, 3.5, 1.5, hsv(105, 0.7, 0.3)); dot(46, 66, 1, hsv(105, 0.7, 0.3)); dot(54, 66, 1, hsv(105, 0.7, 0.3))
  }),
  a("ghost", "Ghost", "Characters", 250, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            const body = hsv(210, 0.08, 0.98)
            oval(50, 46, 28, 28, body)
            box(22, 46, 78, 90, 0, body)
            for (let i = 0; i <= 3; i++) dot(29 + i * 14, 90, 7, body)
            oval(40, 46, 4.5, 6.5, ink); oval(60, 46, 4.5, 6.5, ink); oval(50, 62, 4, 5, ink)
            dot(30, 56, 4, hsv(350, 0.25, 1)); dot(70, 56, 4, hsv(350, 0.25, 1))
  }),
  a("astro", "Astronaut", "Characters", 225, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(0, 0, 0.93)); box(40, 88, 60, 96, 3, hsv(0, 0.7, 0.9))
            dot(50, 50, 32, hsv(0, 0, 0.95)); oval(50, 52, 24, 20, hsv(225, 0.6, 0.22))
            oval(42, 45, 8, 4, hsv(200, 0.4, 0.65)); dot(56, 56, 2, hsv(200, 0.4, 0.5))
            dot(78, 40, 3, hsv(0, 0.7, 0.9))
  }),
  a("monster", "Monster", "Characters", 35, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(265, 0.6, 0.45))
            tri(28, 12, 40, 30, 24, 34, hsv(48, 0.2, 0.95)); tri(72, 12, 60, 30, 76, 34, hsv(48, 0.2, 0.95))
            dot(50, 56, 32, hsv(280, 0.55, 0.8)); dot(50, 46, 14, white); dot(50, 46, 7, hsv(120, 0.7, 0.7)); dot(50, 46, 3.5, ink)
            box(33, 66, 67, 78, 6, ink); for (const x of [38, 47, 56]) tri(x, 66, x + 8, 66, x + 4, 73, white)
  }),
  a("ninja", "Ninja", "Characters", 355, (A) => {
            const { hsv, white, ink, oval, dot, box, tri, line, smile, beady, shoulders } = A;
            shoulders(hsv(240, 0.2, 0.2))
            dot(50, 52, 30, hsv(240, 0.2, 0.22)); box(24, 40, 76, 62, 9, hsv(28, 0.35, 0.95))
            beady(51, 11, 4); dot(39, 50, 1.3, white); dot(61, 50, 1.3, white)
            box(20, 30, 80, 37, 2, hsv(0, 0.85, 0.85)); tri(78, 31, 96, 22, 90, 40, hsv(0, 0.85, 0.85))
  }),
];

export const avatarById = (id?: string) => AVATARS.find((x) => x.id === id);
/** A stable face for a profile that has not chosen one. */
export const avatarFor = (seed: string) => AVATARS[[...seed].reduce((n, c) => n + c.charCodeAt(0), 0) % AVATARS.length];

/** The whole picture as an SVG on a 100 x 100 canvas, clipped to a circle on the frame colour. */
export function avatarSvg(av: AvatarDef): string {
  const art = new Art();
  av.art(art);
  const bg = art.hsv(av.hue, 0.55, 0.95);
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><defs><clipPath id="c${av.id}"><circle cx="50" cy="50" r="50"/></clipPath></defs><g clip-path="url(#c${av.id})"><rect width="100" height="100" fill="${bg}"/>${art.s}</g></svg>`;
}
