/**
 * Pegs: Connect's own mark, seven dots on a three by three grid, built as a
 * peg board. Pegs rise near the pointer and fall off with distance. At rest
 * the middle one stands tallest. The slider is the radius, in pegs.
 */
const {
  Cam, clamp, fit, facing, hull, open, poly, proj, prism, rings, unproj, spring, stepS,
  disposer, mk, pointer, put, register, solid,
} = HL;

const CELL = 34, R = 11.5, N = 40, EXT = CELL * 3, TALL = 36;
// column, row and resting height, far corner first: the mark's two gaps are left as holes
const PEGS = [[1, 0, 9], [0, 1, 12], [2, 0, 7], [1, 1, 30], [0, 2, 10], [1, 2, 8], [2, 2, 6]];
const HOLES = [[0, 0], [2, 1]];

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let reach = value, over = null;
  const C = Cam(45, 0.5, 1.62);
  fit(C, [[-4, -4, -9], [EXT + 4, -4, -9], [-4, EXT + 4, -9], [EXT + 4, EXT + 4, -9], [0, 0, 22]], 200, 166);
  const P = proj(C), front = facing(C), g = mk("g", {}, svg);
  const [ring, inner] = rings(-4, -4, EXT + 4, EXT + 4, 16, 2);
  put(solid(g), prism(P, front, ring, inner, -9, 0));
  const mid = (i) => (i + 0.5) * CELL;
  const circle = (i, j, r, z) => Array.from({ length: N }, (_, k) => P(mid(i) + r * Math.cos((k / N) * 2 * Math.PI), mid(j) + r * Math.sin((k / N) * 2 * Math.PI), z));
  for (const [i, j] of HOLES) mk("path", { d: poly(circle(i, j, 4, 0)), class: "lo" }, g);

  const pegs = PEGS.map(([i, j, h]) => ({ i, j, h, sp: spring(h, { eps: 0.04 }), drawn: NaN, el: solid(g) }));
  function draw(p) {
    const h = Math.max(1, p.sp.x);
    if (h === p.drawn) return;
    p.drawn = h;
    const lid = circle(p.i, p.j, R - 1.8, h), k = Math.round(N * 0.875);
    put(p.el, {
      sil: poly(hull(circle(p.i, p.j, R, 0).concat(circle(p.i, p.j, R, h)))),
      crease: open(Array.from({ length: N / 2 + 1 }, (_, n) => lid[(k + n) % N])),
    });
  }
  const B = register(stage, (dt) => {
    let moving = false;
    for (const p of pegs) { if (stepS(p.sp, dt)) moving = true; draw(p); }
    return moving;
  });
  bag.add(B.unregister);

  function aim() {
    let pick = pegs[3], name = "rest";
    if (over) {
      const [x, y] = unproj(C, over[0], over[1], 8);
      const far = (p) => Math.hypot(x - mid(p.i), y - mid(p.j)) / CELL;
      pick = pegs.reduce((a, b) => (far(b) < far(a) ? b : a));
      for (const p of pegs) p.sp.t = 5 + (TALL - 5) * clamp(1 - far(p) / reach, 0, 1);
      name = `peg ${pick.i + 1}·${pick.j + 1}`;
    } else for (const p of pegs) p.sp.t = p.h;
    for (const p of pegs) p.el.sil.classList.toggle("hi", p === pick);
    read.textContent = name;
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { reach = v; if (over) aim(); }, destroy: bag.dispose };
}

hairline({
  name: "pegs",
  means: "The Connect mark as a peg board: pegs rise near the pointer and fall off with distance.",
  rules: [1, 3, 5, 9],
  range: [1.3, 2, 3],
  tour: [[145, 165], [200, 150], [200, 225], null],
  mount,
});
