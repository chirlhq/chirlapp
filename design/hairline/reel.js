/** A blank cassette lies flat and both spools turn as the pointer winds across it. */
const {
  Cam, clamp, fit, hull, open, poly, proj, rad, rrect, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-83, -54, 15], [83, 54, 0], [-83, 54, 0], [83, -54, 0]].map(world), 200, 166);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  const box = (...args) => rrect(...args, 10).map(({ u, v }) => [u, v]);
  const oval = (x, y, a, b = a) => Array.from({ length: 64 }, (_, i) =>
    [x + a * Math.cos(rad(i * 360 / 64)), y + b * Math.sin(rad(i * 360 / 64))]);

  const top = (ring, z = 14) => ring.map(([x, d]) => at(x, d, z));
  const shell = box(-83, -54, 83, 54, 7);
  path("sil", poly(hull(top(shell, 0).concat(top(shell)))));
  path("nf lo", poly(top(box(-81, -52, 81, 52, 6))));
  path("nf", poly(top(box(-68, -43, 68, 23, 8))));
  const windowEdge = path("nf", poly(top(box(-15, -16, 15, -2, 3))));
  const hubs = [-36, 36].map((x) => {
    const ring = path("sil", poly(top(oval(x, -9, 17))));
    path("lo", poly(top(oval(x, -9, 12))));
    return { x, ring, teeth: path("nf sil") };
  });
  const lip = HL.fillet([[-51, 31], [51, 31], [61, 54], [-61, 54]], [4, 4, 3, 3]);
  path("sil", poly(hull(top(lip).concat(top(lip, 18)))));
  path("nf lo", open(top(lip, 18)));
  for (const x of [-44, -23, 23, 44]) path("", poly(top(oval(x, 44, Math.abs(x) > 30 ? 4 : 3), 18)));
  for (const x of [-74, 74]) for (const d of [-45, 45]) path("lo", poly(top(oval(x, d, 2.5))));

  function draw(angle) {
    hubs.forEach(({ x, teeth }, i) => {
      const tooth = box(6, -2, 12, 2, 1);
      teeth.setAttribute("d", Array.from({ length: 6 }, (_, j) => {
        const a = rad(angle + 12 + i * 23 + j * 60), c = Math.cos(a), s = Math.sin(a);
        const rotate = ([u, v]) => [x + u * c - v * s, -9 + u * s + v * c];
        return open(top([[12, 0], [16, 0]].map(rotate))) + poly(top(tooth.map(rotate)));
      }).join(""));
    });
  }

  const motion = spring(0);
  let drawn = NaN, over = null;
  const B = register(stage, (dt) => {
    const moving = stepS(motion, dt);
    if (drawn !== motion.x) draw((drawn = motion.x));
    return moving;
  });
  bag.add(B.unregister);

  function aim() {
    const [x, y] = over || [200, 166];
    motion.t = over ? value * clamp((x - 200) / 120, -1, 1) : 0;
    windowEdge.classList.toggle("hi", !over);
    hubs.forEach(({ ring }, i) => ring.classList.toggle("hi", !!over && i === (x < 206 ? 0 : 1)));
    read.textContent = over ? (x < 206 ? "left" : "right") + " · 0" : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { value = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "reel",
  means: "A blank cassette lies flat and both spools turn as the pointer winds across it.",
  rules: [1, 3, 4, 5, 6, 8, 9],
  range: [90, 190, 310],
  tour: [[151, 145], [260, 174], [303, 184], null],
  mount,
});
