/**
 * Cradle: a desk telephone with no handset. Two forks stand on its back,
 * waiting. The fork nearest the pointer sinks as it would under a handset and
 * the other follows, less and later. The slider is how far a fork sinks.
 */
const {
  Cam, facing, fit, hull, open, poly, proj, prism, ringAt, rings, rrect, run,
  disposer, mk, place, pointer, put, register, solid, tdone, tset, tval, tween,
} = HL;

const H = 27, FRONT = 40, BROW = 12, FX = [-31, 31], TALL = 17;

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let drop = value, act = -1;
  const C = Cam(45, 0.5, 1.75);
  fit(C, [[-50, -34, 0], [50, -34, 0], [-50, FRONT, 0], [50, FRONT, 0], [-31, -30, H + TALL + 4]], 200, 166);
  const P = proj(C), front = facing(C), g = mk("g", {}, svg);

  // the body: a wide foot under a narrower back, so its front slopes
  const foot = rrect(-50, -34, 50, FRONT, 9), top = rrect(-44, -30, 44, BROW, 7), inner = rrect(-42, -28, 42, BROW - 2, 5);
  put(solid(g), {
    sil: poly(hull(ringAt(P, foot, 0).concat(ringAt(P, foot, 5), ringAt(P, top, H)))),
    crease: open(ringAt(P, run(inner, front), H)),
  });
  mk("path", { d: open(ringAt(P, run(foot, front), 5)), class: "nf lo" }, g);

  // the dial lies in the sloping front: u across, v up the slope from its middle
  const len = Math.hypot(FRONT - BROW, H - 5);
  const on = (u, v) => P(u, (FRONT + BROW) / 2 - (v * (FRONT - BROW)) / len + 0.5, (H + 5) / 2 + (v * (H - 5)) / len + 0.5);
  const disc = (r, n = 40) => Array.from({ length: n }, (_, i) => on(r * Math.cos((i / n) * 2 * Math.PI), r * Math.sin((i / n) * 2 * Math.PI)));
  mk("path", { d: poly(disc(16)) }, g);
  mk("path", { d: poly(disc(6)), class: "lo" }, g);
  for (let k = 0; k < 10; k++) {
    const a = 0.9 + k * 0.52;
    place(mk("circle", { r: 1.7, class: "dot off" }, g), on(11 * Math.cos(a), 11 * Math.sin(a)));
  }

  // a fork: a low bar across the back with a prong at each end; the far prong first
  const block = (x0, y0, x1, y1) => rings(x0, y0, x1, y1, 2.6, 0.9);
  const forks = FX.map((x) => ({
    x, z: tween(0), drawn: NaN,
    parts: [[x - 6, -27, x + 6, -19, TALL], [x - 6, -20, x + 6, 2, 6], [x - 6, 1, x + 6, 9, TALL]]
      .map(([x0, y0, x1, y1, h]) => ({ r: block(x0, y0, x1, y1), h, el: solid(g) })),
  }));
  const B = register(stage, (_dt, now) => {
    let moving = false;
    for (const f of forks) {
      const z = tval(f.z, now);
      if (!tdone(f.z, now)) moving = true;
      if (z === f.drawn) continue;
      f.drawn = z;
      for (const p of f.parts) put(p.el, prism(P, front, p.r[0], p.r[1], H, H + Math.max(1, p.h - z)));
    }
    return moving;
  });
  bag.add(B.unregister);

  function light() { forks.forEach((f, i) => f.parts.forEach((p) => p.el.sil.classList.toggle("hi", i === (act < 0 ? 1 : act)))); }
  function choose(a) {
    const from = a < 0 ? Math.max(0, act) : a, now = performance.now();
    act = a;
    forks.forEach((f, i) => tset(f.z, a < 0 ? 0 : i === a ? drop : drop * 0.3, now, i === from ? 0 : 60));
    light();
    read.textContent = a < 0 ? "rest" : `hook ${a + 1} · 0`;
    B.wake();
  }
  // the fork whose resting middle is nearest across the screen
  const mid = forks.map((f) => P(f.x, -9, H + 8)[0]);
  bag.add(pointer(stage, {
    move: ([x]) => choose(Math.abs(x - mid[0]) < Math.abs(x - mid[1]) ? 0 : 1),
    leave: () => choose(-1),
  }));
  bag.add(() => svg.replaceChildren());
  light();
  return { set: (v) => { drop = v; if (act >= 0) choose(act); }, destroy: bag.dispose };
}

hairline({
  name: "cradle",
  means: "A desk telephone with no handset: the fork under the pointer sinks, and nothing is resting on it.",
  rules: [1, 2, 5, 9],
  range: [4, 8, 12],
  tour: [[155, 95], [255, 145], [155, 95], null],
  mount,
});
