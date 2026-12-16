/**
 * Unplugged: a plug lying short of its socket. The pointer's place along the
 * line between them is the plug's: move towards the socket and it goes home.
 * The slider is how far away it can be drawn.
 */
const {
  Cam, clamp, facing, fit, hull, open, poly, proj, prism, ringAt, rings, rrect, run, seg, spring, stepS,
  disposer, mk, pointer, put, register, solid,
} = HL;

const FACE = -24, MID = 14, REST = 46, PIN = 19;

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let reach = value, over = null;
  const C = Cam(45, 0.5, 1.7);
  fit(C, [[-62, -24, 0], [-62, 24, 0], [-62, -24, 29], [104, -18, 0], [104, 24, 0]], 200, 166);
  const P = proj(C), front = facing(C), g = mk("g", {}, svg);

  // the socket: a block with a round well and two slots in the face that looks at the plug
  const [ring, inner] = rings(-62, -24, FACE, 24, 6, 1.8);
  const socket = solid(g);
  put(socket, prism(P, front, ring, inner, 0, 29));
  const onFace = (q) => P(FACE, q.u, q.v);
  mk("path", { d: poly(rrect(-13, MID - 11, 13, MID + 11, 11, 10).map(onFace)) }, g);
  for (const y of [-6, 6]) mk("path", { d: poly(rrect(y - 1.4, MID - 4, y + 1.4, MID + 4, 1.3, 4).map(onFace)), class: "lo" }, g);

  const cord = mk("path", {}, g), pins = [-6, 6].map(() => mk("path", { class: "sil hi" }, g));
  const body = mk("path", { class: "sil" }, g), crease = mk("path", { class: "nf lo" }, g), ribs = mk("path", { class: "nf lo" }, g);
  const boot = mk("path", {}, g);
  const gap = spring(REST, { eps: 0.02 });
  let drawn = NaN;

  /** A rounded section across the plug, at x: half as wide as `w`, half as tall as `h`. */
  const cut = (x, w, h, r) => rrect(-w, MID - h, w, MID + h, r, 6).map((q) => P(x, q.u, q.v));
  function draw(d) {
    const x = FACE + d;
    pins.forEach((el, i) => {
      const y = i ? 6 : -6, tip = Math.max(FACE, x - PIN);
      const blade = (u) => rrect(y - 1.3, MID - 3.4, y + 1.3, MID + 3.4, 1.2, 4).map((q) => P(u, q.u, q.v));
      el.setAttribute("d", x - tip < 0.5 ? "" : poly(hull(blade(tip).concat(blade(x + 1)))));
    });
    body.setAttribute("d", poly(hull(cut(x, 15, 13, 6).concat(cut(x + 8, 15, 13, 6), cut(x + 30, 9, 8, 5)))));
    // the shoulder where the body starts to narrow: its top and near side only
    const ringB = rrect(-15, MID - 13, 15, MID + 13, 6, 6).filter((q) => q.nu + q.nv * 1.2 > 0.2);
    crease.setAttribute("d", open(ringB.map((q) => P(x + 8, q.u, q.v)).sort((a, b) => a[0] - b[0])));
    ribs.setAttribute("d", [15, 19, 23].map((u) => { const w = 15 - (u - 8) * 0.27; return seg(P(x + u, w, MID - 4), P(x + u, w, MID + 3)); }).join(""));
    boot.setAttribute("d", poly(hull(cut(x + 30, 4.5, 4.5, 3).concat(cut(x + 38, 3, 3, 2.4)))));
    // the cord: a flat ribbon that leaves the boot, drops to the ground and wanders off
    const mid = Array.from({ length: 33 }, (_, i) => {
      const t = i / 32, ease = t * t * (3 - 2 * t);
      return [x + 37 + (106 - (x + 37)) * t, -22 * Math.sin(t * Math.PI * 1.5) * (0.4 + 0.6 * t), MID * (1 - Math.min(1, ease * 2.2)) + 1];
    });
    const side = (k) => mid.map((p, i) => {
      const a = mid[Math.max(0, i - 1)], b = mid[Math.min(32, i + 1)], l = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1;
      return P(p[0] - ((b[1] - a[1]) / l) * k, p[1] + ((b[0] - a[0]) / l) * k, p[2]);
    });
    cord.setAttribute("d", poly([...side(2.1), ...side(-2.1).reverse()]));
  }
  const B = register(stage, (dt) => {
    const moving = stepS(gap, dt);
    if (gap.x !== drawn) draw((drawn = gap.x));
    return moving;
  });
  bag.add(B.unregister);

  // how far along the line from the socket the pointer is, on screen: the line never moves
  const a = P(FACE, 0, MID), b = P(FACE + 60, 0, MID), span = (b[0] - a[0]) ** 2 + (b[1] - a[1]) ** 2;
  function aim() {
    const along = over ? (((over[0] - a[0]) * (b[0] - a[0]) + (over[1] - a[1]) * (b[1] - a[1])) / span) * 60 - 15 : 0;
    gap.t = over ? clamp(along, 0, reach) : REST;
    const home = over && gap.t === 0;
    pins.forEach((el) => el.classList.toggle("hi", !over));
    body.classList.toggle("hi", !!over && !home);
    socket.sil.classList.toggle("hi", !!home);
    read.textContent = over ? `gap ${Math.round(gap.t / 5)}` : "rest";
    B.wake();
  }
  bag.add(pointer(stage, { move: (p) => { over = p; aim(); }, leave: () => { over = null; aim(); } }));
  bag.add(() => svg.replaceChildren());
  return { set: (v) => { reach = v; aim(); }, destroy: bag.dispose };
}

hairline({
  name: "unplugged",
  means: "A plug lying short of its socket: move towards the socket and it goes home.",
  rules: [1, 3, 5, 8],
  range: [46, 52, 58],
  tour: [[285, 215], [215, 180], [140, 140], null],
  mount,
});
