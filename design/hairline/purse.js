/** A single coin stands beside an empty purse whose clasp pinches shut under the pointer. */
const {
  Cam, clamp, fit, hull, open, poly, proj, rad, rrect, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-60, 0, 87], [104, 10, 0]].map(world), 200, 166);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  const box = (...args) => rrect(...args, 10).map(({ u, v }) => [u, v]);
  const oval = (x, y, a, b = a) => Array.from({ length: 64 }, (_, i) =>
    [x + a * Math.cos(rad(i * 360 / 64)), y + b * Math.sin(rad(i * 360 / 64))]);

  const level = (a, b, z) => oval(0, 0, a, b).map(([x, d]) => at(x, d, z));
  const belly = [...level(38, 15, 0), ...level(53, 26, 9), ...level(57, 29, 25), ...level(51, 25, 43)];
  const body = path("sil"), seam = path("nf lo"), rim = path("sil"), mouth = path("");
  const knobs = [-1, 1].map(() => ({ stem: path("sil"), ball: path("sil") }));

  function draw(close) {
    const gap = 21 - 18 * clamp(close, 0, 1);
    const lip = level(43, gap, 69);
    body.setAttribute("d", poly(hull(belly.concat(lip))));
    seam.setAttribute("d", open(level(42, gap + 1, 63).slice(0, 28)));
    rim.setAttribute("d", poly(hull(lip.concat(level(43, gap, 65)))));
    mouth.setAttribute("d", poly(level(40, gap - 2, 69)));
    knobs.forEach(({ stem, ball }, i) => {
      const side = i * 2 - 1, d = side * (gap - 1), x = side * 6;
      const [u, v] = at(x, d, 79);
      stem.setAttribute("d", poly(box(x - 2, 68, x + 2, 79, 1).map(([a, z]) => at(a, d, z))));
      ball.setAttribute("d", poly(oval(u, v, 8)));
    });
  }

  const disc = (r, d) => oval(87, 18, r).map(([x, z]) => at(x, d, z));
  const coin = path("sil", poly(hull(disc(18, 13).concat(disc(18, 18)))));
  path("nf lo", poly(disc(15, 18)));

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
    motion.t = over ? value * clamp(1 - Math.hypot(x - 168, y - 113) / 150, 0, 1) : 0;
    coin.classList.toggle("hi", !over);
    rim.classList.toggle("hi", !!over);
    read.textContent = over ? "clasp · 0" : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { value = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "purse",
  means: "A single coin stands beside an empty purse whose clasp pinches shut under the pointer.",
  rules: [1, 3, 4, 5, 6, 8, 9],
  range: [0.65, 1, 1.3],
  tour: [[179, 181], [168, 113], null],
  mount,
});
