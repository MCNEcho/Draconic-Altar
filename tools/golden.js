// Runs the website calculator's own math (copied verbatim out of the HTML at run time) and writes golden values.
const fs = require('fs');
const html = fs.readFileSync(process.argv[2], 'utf8');
const grab = re => { const m = html.match(re); if (!m) throw new Error('not found: ' + re); return m[0]; };
const code = [
  grab(/const ITEMS=\{.*?\};/s),
  grab(/const SETS=.*?;\n/s),
  grab(/const ESS=.*?;\n/s),
  grab(/const PIECES=.*?;\n/s),
  grab(/const FB=.*?;/),
  grab(/const cost=.*?;\n/),
  grab(/const val=.*?;\n/),
  grab(/function calc\(pc,c\)\{.*?\n return\{.*?\}\}/s),
].join('\n');
const ctx = {};
new Function('ctx', code + '\nctx.ITEMS=ITEMS;ctx.PIECES=PIECES;ctx.calc=calc;ctx.FB=FB;ctx.setP=p=>{P=p};let P;')(ctx);
const P = {}; for (const k in ctx.ITEMS) P[k] = { b: ctx.ITEMS[k][1], s: ctx.ITEMS[k][2] };
// cfg() copied in shape: same fields the website builds from its form.
function cfg(o) {
  const lvl = o.lvl ?? 100, mite = o.mite ?? true, mode = o.mode ?? 'add';
  const pa = .45 + lvl * .001, pm = .45 * (1 + lvl * .001);
  const p = !mite || mode === 'off' ? .45 : mode === 'mul' ? pm : pa;
  const cl = v => Math.min(10, Math.max(0, Math.round(v || 0)));
  return { p, mite, lvl, essB: cl(o.eod) * .01 * (1 + cl(o.eoe) * .02 * (1 + cl(o.eoeo) * .05)), tax: (o.tax ?? 1.25) / 100,
    buyO: o.buy !== 'insta', sellO: o.sell === 'order', reuse: o.reuse ?? true, sellEss: o.sellEss ?? true };
}
ctx.setP(P);
const configs = {
  website_default_55: {},
  expected_49_5: { mode: 'mul' },
  low_45: { mode: 'off' },
  no_mite: { mite: false },
  level_37_add: { lvl: 37 },
  insta_buy_sell_offers_no_reuse: { buy: 'insta', sell: 'order', reuse: false },
  keep_essence_cheap_tax: { sellEss: false, tax: 1.125 },
  attributes: { eod: 10, eoe: 7, eoeo: 3 },
};
const out = { source: 'Website calculator snapshot ' + html.match(/const SNAP='([^']+)'/)[1], prices: P, cases: {} };
for (const [name, o] of Object.entries(configs)) {
  const c = cfg(o);
  out.cases[name] = { options: o, chance: c.p, essenceBonus: c.essB, pieces: ctx.PIECES.map(pc => {
    const r = ctx.calc(pc, c);
    return { piece: pc.id, fragmentCost: r.fc, craft: r.craft, ret: r.ret, profit: r.profit, roi: r.roi, parts: r.parts, breakEven: r.be };
  }) };
}
fs.writeFileSync(process.argv[3], JSON.stringify(out, null, 1));
const d = out.cases.website_default_55.pieces.slice().sort((a, b) => b.profit - a.profit)[0];
console.log('best at 55%:', d.piece, Math.round(d.profit), (d.roi * 100).toFixed(1) + '%');
const lo = out.cases.low_45.pieces.find(x => x.piece === 'Old Boots');
console.log('Old Boots at 45%:', Math.round(lo.profit));
