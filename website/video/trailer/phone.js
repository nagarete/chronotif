// The drawn videos' shared helpers and render loop. A page loads this first, then defines SCENES
// ([start, end, kicker, caption, draw(t)]), FULL ([start, end, html] title and end cards) and
// window.DURATION, and calls render once.

const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
const ease = (x) => (x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2);
const out = (x) => 1 - Math.pow(1 - x, 3);
const k = (t, t0, t1) => ease(clamp((t - t0) / (t1 - t0)));
const ko = (t, t0, t1) => out(clamp((t - t0) / (t1 - t0)));
const mix = (a, b, x) => a + (b - a) * x;
// A tap: finger shows 0.35 s before, presses at t0, lifts 0.25 s after.
const tapAt = (t, t0) => ({ o: k(t, t0 - 0.35, t0 - 0.15) * (1 - k(t, t0 + 0.25, t0 + 0.45)), press: k(t, t0 - 0.05, t0) * (1 - k(t, t0 + 0.12, t0 + 0.2)), rip: clamp(1 - Math.abs(t - t0 - 0.08) / 0.2) });
const finger = (x, y, o, press = 0) => (o > 0 ? `<div class="finger" style="left:${x}px;top:${y}px;opacity:${o};transform:scale(${1 - press * 0.15})"></div>` : "");
const ripple = (on) => (on > 0 ? `<div class="ripple" style="opacity:${on}"></div>` : "");

const XF = 0.35;
const $ = (id) => document.getElementById(id);
const capHTML = (kick, text) => `<div class="cap"><div><div class="kicker">${kick}</div>${text}</div></div>`;
const S = 1.6311;

// Puts a scene into a layer; a scene may return { html, tap: { id, o, press } } to put the finger on
// an element by id, measured after layout.
function paint(el, r) {
  const { html, tap } = typeof r === "string" ? { html: r, tap: null } : r;
  el.innerHTML = html;
  if (tap) {
    const target = el.querySelector(`#${tap.id}`);
    if (target) {
      const b = target.getBoundingClientRect(), s = $("screen").getBoundingClientRect();
      el.insertAdjacentHTML("beforeend", finger((b.left + b.width / 2 - s.left) / S, (b.top + b.height / 2 - s.top) / S, tap.o, tap.press));
    }
  }
}

function render(t) {
  let i = SCENES.findIndex(([t0, t1]) => t >= t0 && t < t1);
  if (i < 0) i = t < SCENES[0][0] ? 0 : SCENES.length - 1;
  const [t0, , kick, text, draw] = SCENES[i];
  const prev = SCENES[i - 1];
  const fade = prev ? k(t, t0, t0 + XF) : 1;
  paint($("layA"), prev && fade < 1 ? prev[4](prev[1]) : "");
  paint($("layB"), draw(t));
  $("layB").style.opacity = fade;
  $("capA").innerHTML = prev && fade < 1 ? capHTML(prev[2], prev[3]) : "";
  $("capA").style.opacity = 1 - fade;
  $("capB").innerHTML = capHTML(kick, text);
  $("capB").style.opacity = clamp((t - t0 - 0.15) / 0.3);
  $("full").innerHTML = FULL.filter(([f0, f1]) => t >= f0 && t < f1).map(([f0, f1, html]) =>
    `<div class="full" style="opacity:${f0 === 0 ? 1 - k(t, f1 - XF, f1) : k(t, f0, f0 + XF)}">${html}</div>`).join("");
  // render.mjs awaits this, so no frame is taken before its screens are decoded.
  return Promise.all([...document.images].map((im) => im.decode().catch(() => {})));
}
window.render = render;
