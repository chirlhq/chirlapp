/** A closed garden gate swings out as the pointer draws down from the latch. */
const {
  Cam, clamp, fit, hull, open, poly, proj, rad, rrect, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-88, 0, 96], [88, 0, 0]].map(world), 200, 166);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  const box = (...args) => rrect(...args, 10).map(({ u, v }) => [u, v]);
  const oval = (x, y, a, b = a) => Array.from({ length: 64 }, (_, i) =>
    [x + a * Math.cos(rad(i * 360 / 64)), y + b * Math.sin(rad(i * 360 / 64))]);

  function post(x) {
    for (const [w, low, high] of [[8, 0, 90], [10, 90, 96]]) {
      const ring = box(x - w, -w, x + w, w, 3);
      const end = (z) => ring.map(([u, d]) => at(u, d, z));
      path("sil", poly(hull(end(low).concat(end(high)))));
      path("nf lo", poly(end(high)));
    }
  }
  post(-78);
  const rails = [22, 56].map(() => path("sil"));
  const pickets = Array.from({ length: 7 }, () => path("sil"));
  const latch = path("sil");
  post(78);

  function draw(angle) {
    const c = Math.cos(rad(angle)), s = Math.sin(rad(angle));
    function board(el, shape, d, thickness) {
      const face = (h) => shape.map(([u, z]) => at(68 + (u - 68) * c + h * s, (68 - u) * s + h * c, z));
      el.setAttribute("d", poly(hull(face(d).concat(face(d + thickness)))));
    }
    rails.forEach((el, i) => board(el, box(-68, 17 + i * 34, 68, 27 + i * 34, 2), -5, 5));
    pickets.forEach((el, i) => {
      const x = (i - 3) * 19, top = 87 - 1.7 * (i - 3) ** 2;
      const slat = HL.fillet([[x - 7, 8], [x + 7, 8], [x + 7, top - 8], [x, top], [x - 7, top - 8]], [2, 2, 2, 3, 2]);
      board(el, slat, 0, 4);
    });
    board(latch, box(-66, 53, -47, 59, 2), 4, 4);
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
    motion.t = over ? value * clamp((y - 72) / 154, 0.09, 1) : 0;
    latch.classList.toggle("hi", !over);
    pickets[0].classList.toggle("hi", !!over);
    read.textContent = over ? "gate · 0" : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { value = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "gate",
  means: "A closed garden gate swings out as the pointer draws down from the latch.",
  rules: [1, 3, 4, 5, 6, 8, 9],
  range: [12, 22, 30],
  tour: [[115, 136], [116, 222], null],
  mount,
});
