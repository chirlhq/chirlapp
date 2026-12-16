/**
 * Bell: a desk bell nobody has rung. The closer the pointer is to the plunger,
 * the further down it goes, and the dome tips towards the pointer on its
 * spindle. The slider is how far the plunger travels.
 */
const {
  Cam, clamp, fit, hull, open, poly, proj, unproj, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

const BASE = 56, DOME = 46, Z0 = 15, RISE = 38, N = 56, REST = [-0.1, 0.07];
const circle = (r) => Array.from({ length: N }, (_, i) => [r * Math.cos((i / N) * 2 * Math.PI), r * Math.sin((i / N) * 2 * Math.PI)]);
// the dome's outline, foot to crown: a flared lip, then a round shoulder
const LIP = [[DOME + 3, 0], [DOME + 3, 2], [DOME, 5]];
const SHELL = [...LIP, ...Array.from({ length: 14 }, (_, i) => (i + 1) / 14).map((t) => [DOME * Math.cos(t * 1.45), 5 + (RISE - 5) * Math.sin((t * Math.PI) / 2)])];

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let travel = value, over = null;
  const C = Cam(45, 0.5, 1.72);
  fit(C, [[-BASE * 0.71, BASE * 0.71, 0], [BASE * 0.71, -BASE * 0.71, 0], [BASE * 0.71, BASE * 0.71, 0], [0, 0, 72]], 200, 166);
  const P = proj(C), g = mk("g", {}, svg);
  // the near half of a circle: the samples that face the camera, in order round it
  const near = (pts) => { const k = Math.round(N * 0.875); return Array.from({ length: N / 2 + 1 }, (_, i) => pts[(k + i) % N]); };
  const flat = (r, z) => circle(r).map(([x, y]) => P(x, y, z));
  const tilt = [spring(REST[0], { eps: 0.0005 }), spring(REST[1], { eps: 0.0005 })], press = spring(0);

  const base = mk("path", { class: "sil", d: poly(hull(flat(BASE, 0).concat(flat(BASE, 6)))) }, g);
  mk("path", { class: "nf lo", d: open(near(flat(BASE - 2, 6))) }, g);
  mk("path", { class: "lo", d: poly(hull(flat(9, 6).concat(flat(9, 14)))) }, g);
  const stem = mk("path", {}, g);
  const dome = mk("path", { class: "sil" }, g), lip = mk("path", { class: "nf lo" }, g), shine = mk("path", { class: "nf lo" }, g);
  const boss = mk("path", {}, g), rod = mk("path", {}, g), cap = mk("path", { class: "sil hi" }, g), face = mk("path", { class: "nf lo" }, g);

  function draw() {
    const [a, b] = [tilt[0].x, tilt[1].x], dz = press.x;
    // a small lean about the spindle's foot
    const at = (x, y, z) => P(x + a * z, y + b * z, Z0 + z - a * x - b * y);
    const ring = (r, z) => circle(r).map(([x, y]) => at(x, y, z));
    const cyl = (r, z0, z1) => poly(hull(ring(r, z0).concat(ring(r, z1))));
    stem.setAttribute("d", cyl(4, -8, 4));
    dome.setAttribute("d", poly(hull(SHELL.flatMap(([r, z]) => ring(r, z)))));
    lip.setAttribute("d", open(near(ring(DOME, 5))));
    const arc = SHELL.slice(5, 14).map(([r, z]) => at(r * 0.1, r * 0.93, z));
    shine.setAttribute("d", open(arc));
    boss.setAttribute("d", cyl(10, RISE - 1, RISE + 2.5));
    rod.setAttribute("d", cyl(3.4, RISE + 2.5, RISE + 13 - dz));
    cap.setAttribute("d", cyl(8, RISE + 13 - dz, RISE + 17.5 - dz));
    face.setAttribute("d", open(near(ring(6.6, RISE + 17.5 - dz))));
  }
  const B = register(stage, (dt) => {
    const moving = [tilt[0], tilt[1], press].map((s) => stepS(s, dt)).some(Boolean);
    draw();
    return moving;
  });
  bag.add(B.unregister);

  // distance is measured on fixed planes: the plunger's resting height, and the base's
  function aim() {
    let part = "rest";
    if (!over) { tilt[0].t = REST[0]; tilt[1].t = REST[1]; press.t = 0; }
    else {
      const [x, y] = unproj(C, over[0], over[1], Z0 + RISE), far = Math.hypot(x, y);
      const [u, v] = unproj(C, over[0], over[1], 3);
      const low = Math.hypot(u, v) > DOME && u + v > 0;
      press.t = travel * clamp(1 - far / 70, 0, 1);
      tilt[0].t = clamp(x / 420, -0.12, 0.12); tilt[1].t = clamp(y / 420, -0.12, 0.12);
      part = low ? "base" : "bell";
    }
    cap.classList.toggle("hi", part === "rest" || part === "bell");
    base.classList.toggle("hi", part === "base");
    read.textContent = part === "rest" ? part : part + " · 0";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  return { set: (v) => { travel = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "bell",
  means: "A desk bell nobody has rung: the plunger sinks as the pointer nears it, and the dome tips that way.",
  rules: [1, 3, 5, 8],
  range: [4, 7, 10],
  tour: [[200, 90], [270, 150], [200, 250], null],
  mount,
});
