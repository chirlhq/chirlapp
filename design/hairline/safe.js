/** A strongbox stands ajar and the pointer pulls its dial forward to open the door. */
const {
  Cam, clamp, fit, hull, open, poly, proj, rad, rrect, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-52, -62, 84], [52, 0, 0], [-52, 32, 0], [52, -62, 0]].map(world), 200, 166);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  const box = (...args) => rrect(...args, 10).map(({ u, v }) => [u, v]);
  const oval = (x, y, a, b = a) => Array.from({ length: 64 }, (_, i) =>
    [x + a * Math.cos(rad(i * 360 / 64)), y + b * Math.sin(rad(i * 360 / 64))]);

  const face = (ring, d) => ring.map(([x, z]) => at(x, d, z));
  const shell = box(-52, 0, 52, 84, 11);
  path("sil", poly(hull(face(shell, -62).concat(face(shell, 0)))));
  path("nf lo", poly(face(box(-50, 2, 50, 82, 9), 0)));
  path("sil", poly(face(box(-42, 10, 42, 74, 6), 0)));
  const door = path("sil"), seam = path("nf lo"), knob = path("sil");
  const dial = path("sil"), ticks = path("nf"), hub = path("lo");

  function draw(angle) {
    const c = Math.cos(rad(25 + angle)), s = Math.sin(rad(25 + angle));
    const point = (x, z, h) => at(46 + (x - 46) * c + h * s, 2 + (46 - x) * s + h * c, z);
    const plane = (ring, h) => ring.map(([x, z]) => point(x, z, h));
    const slab = (ring, a, b) => poly(hull(plane(ring, a).concat(plane(ring, b))));
    door.setAttribute("d", slab(box(-46, 6, 46, 78, 8), 0, 8));
    seam.setAttribute("d", poly(plane(box(-44, 8, 44, 76, 7), 8)));
    knob.setAttribute("d", slab(oval(-8, 42, 18), 8, 15));
    dial.setAttribute("d", poly(plane(oval(-8, 42, 16), 15)));
    hub.setAttribute("d", poly(plane(oval(-8, 42, 7), 15)));
    ticks.setAttribute("d", Array.from({ length: 12 }, (_, i) => {
      const mark = (r) => point(-8 + r * Math.sin(rad(i * 30)), 42 + r * Math.cos(rad(i * 30)), 15);
      return open([mark(i ? 12 : 9), mark(15)]);
    }).join(""));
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
    motion.t = over ? value * clamp((y - 108) / 138, 0.12, 1) : 0;
    dial.classList.toggle("hi", !over);
    door.classList.toggle("hi", !!over);
    read.textContent = over ? "door · 0" : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { value = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "safe",
  means: "A strongbox stands ajar and the pointer pulls its dial forward to open the door.",
  rules: [1, 3, 4, 5, 6, 8, 9],
  range: [22, 39, 53],
  tour: [[175, 170], [172, 244], null],
  mount,
});
