/**
 * Bin: a pedal bin, open and empty. The higher the pointer, the wider the lid
 * stands; low down it nearly closes. The part under the pointer is bright.
 * The slider is how wide the lid opens.
 */
const {
  Cam, clamp, fillet, fit, hull, lerp, open, poly, proj, rad, spring, stepS,
  disposer, mk, pointer, register,
} = HL;

const TOP = 60, R = 33, FOOT = 26, N = 56, S2 = Math.SQRT1_2, REST = 74;
const turn = (i) => (i / N) * 2 * Math.PI;

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let wide = value, over = null;
  const C = Cam(45, 0.5, 1.62);
  fit(C, [[-24, 24, 0], [24, -24, 0], [30, 30, 0], [-28, -28, TOP + 68]], 200, 166);
  const P = proj(C), g = mk("g", {}, svg);
  // d runs towards the viewer, b across
  const at = (d, b, z) => P((d - b) * S2, (d + b) * S2, z);
  const ring = (r, z) => Array.from({ length: N }, (_, i) => at(r * Math.cos(turn(i)), r * Math.sin(turn(i)), z));
  const half = (pts, from) => Array.from({ length: N / 2 + 1 }, (_, i) => pts[(from + i) % N]);
  const near = (pts) => half(pts, (N * 3) / 4), far = (pts) => half(pts, N / 4);

  const lid = mk("path", { class: "sil" }, g), under = mk("path", { class: "nf" }, g), seal = mk("path", { class: "nf lo" }, g);
  // the hinge, between the lid and the far rim
  const knuckle = (z) => [[-R - 5, -8], [-R + 2, -8], [-R + 2, 8], [-R - 5, 8]].map(([d, b]) => at(d, b, z));
  mk("path", { d: poly(fillet(hull(knuckle(TOP - 6).concat(knuckle(TOP + 5))), Array(8).fill(2))) }, g);
  const body = mk("path", { class: "sil", d: poly(hull(ring(FOOT + 2, 0).concat(ring(FOOT + 2, 4), ring(R, TOP - 5), ring(R, TOP)))) }, g);
  mk("path", { class: "nf lo", d: open(near(ring(FOOT + 2, 5))) }, g);
  mk("path", { class: "nf lo", d: open(near(ring(R, TOP - 6))) }, g);
  const rim = mk("path", { class: "sil", d: poly(ring(R, TOP)) }, g);
  mk("path", { d: poly(ring(R - 3, TOP)) }, g);
  // the bare inside: two bands down the far wall
  for (const z of [8, 17]) {
    const r = R - 3 - z * 0.12, pts = ring(r, TOP - z).filter((p) => inside(p));
    mk("path", { class: "nf lo", d: open(order(pts)) }, g);
  }
  function inside([x, y]) {
    const c = at(0, 0, TOP), e = at(0, R - 4, TOP), a = Math.abs(e[0] - c[0]);
    return ((x - c[0]) / a) ** 2 + ((y - c[1]) / (a / 2)) ** 2 < 1;
  }
  function order(pts) { return pts.slice().sort((p, q) => p[0] - q[0]); }

  const slab = (z) => [[FOOT - 1, -7], [FOOT + 14, -7], [FOOT + 16, -5], [FOOT + 16, 5], [FOOT + 14, 7], [FOOT - 1, 7]].map(([d, b]) => at(d, b, z));
  const pedal = mk("path", { class: "sil", d: poly(fillet(hull(slab(1).concat(slab(5))), Array(12).fill(2.4))) }, g);
  mk("path", { class: "nf lo", d: open([at(FOOT + 5, -7, 5), at(FOOT + 5, 7, 5)]) }, g);

  const angle = spring(REST, { eps: 0.02 });
  let drawn = NaN;
  // the lid is a disc hinged on the rim's far point: q out from the hinge, h off its face
  function draw(th) {
    const s = Math.sin(rad(th)), c = Math.cos(rad(th));
    const disc = (r, h) => Array.from({ length: N }, (_, i) => {
      const q = R + r * Math.cos(turn(i));
      return at(-R - 1 + q * c - h * s, r * Math.sin(turn(i)), TOP + 2 + q * s + h * c);
    });
    lid.setAttribute("d", poly(hull(disc(R + 1, 0).concat(disc(R + 1, 4), disc(R - 8, 8)))));
    under.setAttribute("d", poly(disc(R + 1, 0)));
    seal.setAttribute("d", poly(disc(R - 4, 0)));
  }
  const B = register(stage, (dt) => {
    const moving = stepS(angle, dt);
    if (angle.x !== drawn) draw((drawn = angle.x));
    return moving;
  });
  bag.add(B.unregister);

  const brow = at(-R, 0, TOP)[1], sill = at(R, 0, TOP)[1], floor = at(FOOT, 0, 6)[1];
  function aim() {
    const y = over && over[1], part = !over ? "rest" : y < brow ? "lid" : y < sill + 30 ? "bin" : "pedal";
    angle.t = over ? lerp(wide, wide - 34, clamp((y - 50) / (floor - 50), 0, 1)) : REST;
    lid.classList.toggle("hi", part === "lid"); under.classList.toggle("hi", part === "lid");
    rim.classList.toggle("hi", part === "bin" || part === "rest");
    pedal.classList.toggle("hi", part === "pedal");
    read.textContent = part === "rest" ? part : part + " · 0";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  aim();
  return { set: (v) => { wide = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "bin",
  means: "A pedal bin, open and empty: the lid stands wider the higher the pointer goes.",
  rules: [1, 3, 5, 8],
  range: [78, 90, 102],
  tour: [[200, 60], [200, 160], [200, 270], null],
  mount,
});
