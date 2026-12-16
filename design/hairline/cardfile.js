/**
 * Cardfile: a card box with its dividers and no cards. The divider under the
 * pointer stands up; the ones in front fall forward and the ones behind lean
 * back, in turn, so the bare gap shows. The slider is the stagger, in ms.
 */
const {
  Cam, clamp, facing, fillet, fit, hull, open, poly, proj, rad, ringAt, rrect, run,
  disposer, mk, pointer, register, tdone, tset, tval, tween,
} = HL;

const W = 82, H = 46, WH = 28, TAB = 20, TH = 8, TK = 1.5, LIFT = 12;
const YS = [4, 13, 38, 48, 70], TABS = [56, 31, 6, 56, 31], REST = [-13, -10, -17, -12, 15];
const X0 = -5, X1 = W + 5, Y0 = -14, Y1 = 86;

function mount({ stage, svg, read }, value) {
  const bag = disposer();
  let stag = value, act = -1;
  const C = Cam(45, 0.5, 1.6);
  fit(C, [[X0, Y0, 0], [X1, Y1, 0], [X1, Y0, 0], [X0, Y1, 0], [X0, Y0, H + TH + 4]], 200, 166);
  const P = proj(C), front = facing(C), g = mk("g", {}, svg);
  const outer = rrect(X0, Y0, X1, Y1, 6, 6), inner = rrect(X0 + 2.6, Y0 + 2.6, X1 - 2.6, Y1 - 2.6, 3.4, 6);

  mk("path", { d: poly(hull(ringAt(P, outer, 0).concat(ringAt(P, outer, WH)))), class: "sil" }, g);
  mk("path", { d: poly(ringAt(P, inner, WH)), class: "nf" }, g);

  const cards = YS.map((y, i) => {
    const t = TABS[i];
    return {
      y, a: tween(REST[i]), z: tween(0),
      shape: fillet([[0, 0], [W, 0], [W, H], [t + TAB, H], [t + TAB, H + TH], [t, H + TH], [t, H], [0, H]], [1, 1, 3.2, 1.8, 2.6, 2.6, 1.8, 3.2]),
      back: mk("path", { class: "lo" }, g), face: mk("path", { class: "sil" }, g), slot: mk("path", { class: "nf lo" }, g),
      label: rrect(t + 4, H + 1.4, t + TAB - 4, H + TH - 2.4, 1.2, 4), drawn: "",
    };
  });

  // the near walls, opaque, and the empty label holder on the front
  const lip = ringAt(P, run(inner, front), WH), rim = ringAt(P, run(outer, front), WH), low = ringAt(P, run(outer, front), 0);
  mk("path", { d: poly([...lip, rim[rim.length - 1], ...low.slice().reverse(), rim[0]]), class: "fo" }, g);
  mk("path", { d: open(rim), class: "nf lo" }, g);
  mk("path", { d: open(lip), class: "nf" }, g);
  mk("path", { d: open([rim[0], ...low, rim[rim.length - 1]]), class: "nf sil" }, g);
  for (const [b, cls] of [[0, "nf"], [2, "nf lo"]])
    mk("path", { d: poly(rrect(W / 2 - 15 + b, 8 + b, W / 2 + 15 - b, 20 - b, 2.4 - b / 2, 5).map((q) => P(q.u, Y1, q.v))), class: cls }, g);

  function draw(c, th, lift) {
    const s = Math.sin(rad(th)), k = Math.cos(rad(th));
    const at = (u, v, d) => P(u, c.y + v * s - d * k, 2 + v * k + d * s + lift);
    c.back.setAttribute("d", poly(c.shape.map((p) => at(p[0], p[1], TK))));
    c.face.setAttribute("d", poly(c.shape.map((p) => at(p[0], p[1], 0))));
    c.slot.setAttribute("d", poly(c.label.map((q) => at(q.u, q.v, 0))));
  }
  const B = register(stage, (_dt, now) => {
    let moving = false;
    for (const c of cards) {
      const th = tval(c.a, now), z = tval(c.z, now), key = th + "," + z;
      if (!tdone(c.a, now) || !tdone(c.z, now)) moving = true;
      if (key !== c.drawn) { c.drawn = key; draw(c, th, z); }
    }
    return moving;
  });
  bag.add(B.unregister);

  function light() { cards.forEach((c, i) => c.face.classList.toggle("hi", i === (act < 0 ? 2 : act))); }
  function choose(a) {
    if (a === act) return;
    const now = performance.now(), from = a < 0 ? act : a;
    act = a;
    cards.forEach((c, i) => {
      const delay = Math.abs(i - from) * stag;
      tset(c.a, a < 0 ? REST[i] : i < a ? -20 : i > a ? 16 : 0, now, delay);
      tset(c.z, a === i ? LIFT : 0, now, delay);
    });
    light();
    read.textContent = a < 0 ? "rest" : `tab ${5 - a} · 0`;
    B.wake();
  }
  // the resting top edge nearest the pointer, measured down the screen at the pointer's own x
  const edge = cards.map((c, i) => P(W / 2, c.y + H * Math.sin(rad(REST[i])), H * Math.cos(rad(REST[i]))));
  bag.add(pointer(stage, {
    move: ([x, y]) => {
      const off = edge.map((e) => y - (e[1] + (x - e[0]) * 0.5));
      let best = 0;
      off.forEach((d, i) => { if (Math.abs(d - 8) < Math.abs(off[best] - 8)) best = i; });
      choose(off[0] < -40 || off[4] > 80 ? -1 : clamp(best, 0, 4));
    },
    leave: () => choose(-1),
  }));
  bag.add(() => svg.replaceChildren());
  light();
  return { set: (v) => { stag = v; }, destroy: bag.dispose };
}

hairline({
  name: "cardfile",
  means: "A card box with dividers and no cards: the divider under the pointer stands, and the rest lean away.",
  rules: [1, 2, 5, 10],
  range: [0, 45, 90],
  tour: [[140, 190], [190, 150], [235, 95], null],
  mount,
});
