/** An envelope leans against a desk clock whose hands advance as the pointer moves right. */
const {
  Cam, clamp, fit, hull, open, poly, proj, rad, rrect, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

function mount({ stage, svg, read }, value) {
  const bag = disposer(), C = Cam(45, 0.5, 1.62);
  // Across the object and towards its front, in world units.
  const world = ([u, d, z]) => [0.94 * u + 0.342 * d, 0.94 * d - 0.342 * u, z];
  fit(C, [[-91, 30, 0], [82, -19, 0], [30, -19, 110], [66, 16, 0]].map(world), 200, 166);
  const P = proj(C), at = (u, d, z) => P(...world([u, d, z]));
  const g = mk("g", {}, svg);
  const path = (cls, d) => mk("path", d ? { class: cls, d } : { class: cls }, g);
  const box = (...args) => rrect(...args, 10).map(({ u, v }) => [u, v]);
  const oval = (x, y, a, b = a) => Array.from({ length: 64 }, (_, i) =>
    [x + a * Math.cos(rad(i * 360 / 64)), y + b * Math.sin(rad(i * 360 / 64))]);

  const foot = box(-26, -23, 84, 18, 6);
  const base = (z) => foot.map(([x, d]) => at(x, d, z));
  path("sil", poly(hull(base(0).concat(base(9)))));
  path("nf lo", poly(base(9)));

  const dial = (r, d) => oval(30, 59, r).map(([x, z]) => at(x, d, z));
  path("sil", poly(hull(dial(52, -19).concat(dial(52, 5)))));
  path("nf", poly(dial(49, 5)));
  path("lo", poly(dial(44, 5)));
  const hour = path("sil"), minute = path("sil");
  path("sil", poly(dial(4, 6)));

  function draw(angle) {
    function hand(el, a, length, width) {
      const s = Math.sin(rad(a)), c = Math.cos(rad(a));
      el.setAttribute("d", poly(box(-width, -4, width, length, width).map(([u, v]) =>
        at(30 + u * c + v * s, 5, 59 + v * c - u * s))));
    }
    hand(hour, -55 + angle / 12, 24, 2.3);
    hand(minute, 60 + angle, 36, 1.6);
  }

  // The top of the envelope rests on the case, its foot forward on the desk.
  const paper = (x, z, h = 0) => at(x, 31 - z * 0.42 + h, z);
  const sheet = (h) => box(-86, 0, 10, 60, 4).map(([x, z]) => paper(x, z, h));
  path("sil", poly(hull(sheet(0).concat(sheet(2)))));
  path("nf lo", open([paper(-84, 2, 2), paper(-38, 37, 2), paper(8, 2, 2)]));
  const flap = HL.fillet([[-86, 60], [10, 60], [-38, 21]], [4, 4, 6]);
  const fold = path("sil", poly(flap.map(([x, z]) => paper(x, z, 2))));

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
    motion.t = over ? value * clamp((x - 87) / 224, 0.05, 1) : 0;
    fold.classList.toggle("hi", !over);
    minute.classList.toggle("hi", !!over);
    read.textContent = over ? "clock · 0" : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { value = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "post",
  means: "An envelope leans against a desk clock whose hands advance as the pointer moves right.",
  rules: [1, 3, 4, 5, 6, 8, 9],
  range: [120, 270, 540],
  tour: [[150, 185], [255, 145], [297, 127], null],
  mount,
});
