/**
 * A combination lock with four ribbed wheels. Every number window is blank. The wheel under the
 * pointer turns, and the others follow less the farther they are, staggered outwards from it.
 */
const {
  Cam, fit, hull, open, poly, proj, rad, tdone, tset, tval, tween,
  disposer, mk, pointer, register,
} = HL;

// Each wheel's window at rest, in degrees from where it faces the viewer.
const REST = [-24, 9, -12, 18], R = 31, WIDE = 23, STEP = 45, FACE = 32;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-68, 0, 122], [68, R, 0], [68, 0, 122], [-68, R, 0]].map(world), 200, 162);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  /** A point on a drum of radius r, at angle a up from its front. */
  const on = (u, r, a) => at(u, r * Math.cos(rad(a)), R + r * Math.sin(rad(a)));
  const disc = (u, r) => Array.from({ length: 72 }, (_, i) => on(u, r, i * 5));
  const drum = (a, b, r) => {
    path("sil", poly(hull(disc(a, r).concat(disc(b, r)))));
    path("nf lo", poly(disc(b, r - 2)));
  };

  // The shackle: one round bar, outlined on both sides of its centre line.
  const line = [[-57, R], [-57, 78]];
  for (let i = 1; i < 36; i++) line.push([-57 * Math.cos(rad(i * 5)), 78 + 42 * Math.sin(rad(i * 5))]);
  line.push([57, 78], [57, R]);
  const mid = line.map(([u, z]) => at(u, 0, z));
  const side = (k) => mid.map(([x, y], i) => {
    const a = mid[Math.max(0, i - 1)], b = mid[Math.min(mid.length - 1, i + 1)];
    const dx = b[0] - a[0], dy = b[1] - a[1], l = Math.hypot(dx, dy);
    return [x - (dy / l) * k, y + (dx / l) * k];
  });
  path("sil", poly(side(8.5).concat(side(-8.5).reverse())));
  path("nf lo", open(side(-5)));

  drum(-68, -47, R);
  const wheels = REST.map((rest, i) => {
    const u = (i - 1.5) * WIDE;
    drum(u - WIDE / 2 + 0.8, u + WIDE / 2 - 0.8, R - 3);
    return { u, ribs: path("nf lo"), window: path("nf"), turn: tween(0), rest, drawn: NaN };
  });
  drum(47, 68, R);
  path("", poly(disc(68, 9)));
  path("lo", poly(disc(68, 5)));

  function draw(w, turn) {
    const a = FACE + w.rest + turn, r = R - 3;
    // Ribs stop short of the window and of the drum's own edge.
    w.ribs.setAttribute("d", Array.from({ length: 15 }, (_, i) => i * 24 + 12)
      .filter((o) => o > 24 && o < 336 && Math.cos(rad(a + o - FACE)) > 0.2)
      .map((o) => open([on(w.u - 7, r, a + o), on(w.u + 7, r, a + o)])).join(""));
    const box = HL.fillet([[-7, -17], [7, -17], [7, 17], [-7, 17]], [2.6, 2.6, 2.6, 2.6]);
    // Follows the curve between the corners.
    const ring = box.flatMap((p, i) => {
      const q = box[(i + 1) % box.length];
      return [0, 0.25, 0.5, 0.75].map((t) => [p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t]);
    });
    w.window.setAttribute("d", poly(ring.map(([x, o]) => on(w.u + x, r, a + o))));
  }

  const B = register(stage, (_dt, now) => {
    let moving = false;
    for (const w of wheels) {
      const t = tval(w.turn, now);
      if (t !== w.drawn) draw(w, (w.drawn = t));
      if (!tdone(w.turn, now)) moving = true;
    }
    return moving;
  });
  bag.add(B.unregister);

  // The hit test uses the curve down the middle of each drum, which never moves.
  const arcs = wheels.map((w) => Array.from({ length: 18 }, (_, i) => on(w.u, R - 3, i * 10 - 50)));
  let act = -1;
  function aim(next, force) {
    if (next === act && !force) return;
    const now = performance.now(), from = next < 0 ? Math.max(act, 0) : next;
    act = next;
    wheels.forEach((w, i) => {
      const far = Math.abs(i - from);
      tset(w.turn, act < 0 ? 0 : (w.rest > 0 ? -1 : 1) * value * Math.max(0.12, 1 - far * 0.44), now, far * STEP);
      w.window.classList.toggle("hi", i === (act < 0 ? 1 : act));
    });
    read.textContent = act < 0 ? "rest" : `wheel ${act + 1} · 0`;
    B.wake();
  }
  const gap = (i, [x, y]) => Math.min(...arcs[i].map((q) => Math.hypot(q[0] - x, q[1] - y)));
  const near = (p) => arcs.reduce((best, _, i) => (gap(i, p) < gap(best, p) ? i : best), 0);
  bag.add(pointer(stage, { move: (p) => aim(near(p)), leave: () => aim(-1) }));
  bag.add(() => svg.replaceChildren());
  aim(-1, true);
  return { set: (v) => { value = v; aim(act, true); }, destroy: bag.dispose };
}

hairline({
  name: "wheels",
  means: "A combination lock whose four windows are blank: the wheel under the pointer turns and the others follow.",
  rules: [1, 2, 4, 5, 6, 9, 10],
  range: [18, 34, 46],
  tour: [[160, 170], [215, 185], [250, 195], null],
  mount,
});
