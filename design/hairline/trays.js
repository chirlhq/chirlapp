/**
 * Trays: a rack of three letter trays with no letters. The tray under the
 * pointer slides out to show its bare floor, and the others follow a little,
 * later the farther they are. The slider is how far a tray slides.
 */
const {
  Cam, facing, fit, hull, open, poly, proj, prism, ringAt, rings, rrect, run,
  disposer, mk, pointer, put, register, solid, tdone, tset, tval, tween,
} = HL;

const W = 88, D = 62, GAP = 25, WALL = 8, REST = [3, 15, 0], LOW = 6;

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let out = value, act = -1;
  const C = Cam(45, 0.5, 1.5);
  fit(C, [[-5, -3, 0], [W + 5, -3, 0], [-5, D + 24, 0], [W + 5, D + 24, 0], [-3, -3, 74]], 200, 166);
  const P = proj(C), front = facing(C), g = mk("g", {}, svg);
  const block = (x0, y0, x1, y1, r, b, z0, z1) => {
    const [ring, inner] = rings(x0, y0, x1, y1, r, b);
    put(solid(g), prism(P, front, ring, inner, z0, z1));
  };

  block(-7, -5, W + 7, D + 5, 6, 1.6, 0, 4);
  // the posts stand outside the trays: the front right one is nearer than all of them
  block(-5, -2, -1, 2, 1.6, 0.6, 4, 70);
  block(-5, D - 6, -1, D - 2, 1.6, 0.6, 4, 70);
  block(W + 1, -2, W + 5, 2, 1.6, 0.6, 4, 70);

  const trays = REST.map((r, i) => ({
    z: LOW + i * GAP, at: tween(r), drawn: NaN,
    body: mk("path", { class: "sil" }, g), floor: mk("path", { class: "nf lo" }, g),
    near: mk("path", { class: "fo" }, g), rim: mk("path", { class: "nf" }, g),
    edge: mk("path", { class: "nf sil" }, g), grip: mk("path", { class: "nf lo" }, g),
  }));
  block(W + 1, D - 6, W + 5, D - 2, 1.6, 0.6, 4, 70);

  function draw(t, y) {
    const o = rrect(0, y, W, y + D, 5, 6), n = rrect(2.4, y + 2.4, W - 2.4, y + D - 2.4, 3, 6), z1 = t.z + WALL;
    const lip = ringAt(P, run(n, front), z1), low = ringAt(P, run(o, front), t.z), rim = ringAt(P, run(o, front), z1);
    t.body.setAttribute("d", poly(hull(ringAt(P, o, t.z).concat(ringAt(P, o, z1)))));
    t.floor.setAttribute("d", open(ringAt(P, run(n, (q) => !front(q)), t.z + 1.5)));
    // the near walls, opaque from the rim's inner edge down
    t.near.setAttribute("d", poly([...lip, rim[rim.length - 1], ...low.slice().reverse(), rim[0]]));
    t.rim.setAttribute("d", poly(ringAt(P, n, z1)));
    t.edge.setAttribute("d", poly(hull(ringAt(P, o, t.z).concat(ringAt(P, o, z1)))));
    t.grip.setAttribute("d", poly(rrect(W / 2 - 11, t.z + 2.6, W / 2 + 11, t.z + 5.6, 1.5, 4).map((q) => P(q.u, y + D, q.v))));
  }
  const B = register(stage, (_dt, now) => {
    let moving = false;
    for (const t of trays) {
      const y = tval(t.at, now);
      if (!tdone(t.at, now)) moving = true;
      if (y !== t.drawn) draw(t, (t.drawn = y));
    }
    return moving;
  });
  bag.add(B.unregister);

  function light() { trays.forEach((t, i) => t.edge.classList.toggle("hi", i === (act < 0 ? 1 : act))); }
  function choose(a) {
    const from = a < 0 ? Math.max(0, act) : a, now = performance.now();
    act = a;
    trays.forEach((t, i) => tset(t.at, a < 0 ? REST[i] : i === a ? out : 2, now, Math.abs(i - from) * 45));
    light();
    read.textContent = a < 0 ? "rest" : `tray ${3 - a} · 0`;
    B.wake();
  }
  // bands by height along the resting front corner of the rack: they never move
  const slope = (x) => Math.abs(x - P(W, D, 0)[0]) * 0.5;
  const seat = trays.map((t) => P(W, D, t.z + WALL)[1]);
  bag.add(pointer(stage, {
    move: ([x, y]) => {
      const q = y + slope(x);
      choose(q > (seat[0] + seat[1]) / 2 ? 0 : q > (seat[1] + seat[2]) / 2 ? 1 : 2);
    },
    leave: () => choose(-1),
  }));
  bag.add(() => svg.replaceChildren());
  light();
  return { set: (v) => { out = v; if (act >= 0) choose(act); }, destroy: bag.dispose };
}

hairline({
  name: "trays",
  means: "Three letter trays with no letters: the one under the pointer slides out to show its bare floor.",
  rules: [1, 2, 5, 6],
  range: [12, 20, 28],
  tour: [[170, 120], [140, 190], [140, 225], null],
  mount,
});
