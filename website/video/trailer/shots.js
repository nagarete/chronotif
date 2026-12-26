// Screens from shots/, 412x883 dp renders of the real app, for settings.html and tutorial.html. Loaded
// after phone.js.

const TOP = 28;
const tap = (t, t0, x, y) => { const p = tapAt(t, t0); return finger(x, y, p.o, p.press); };

// The app's own dark background, sampled from the renders.
const DARK = "#0f1013";
const status = (light = false) => `<div class="status" style="color:${light ? "#1b1b1f" : "#fff"}"><span>9:41</span><span style="display:flex;gap:6px">▂▄▆ <span class="batt"></span></span></div>`;
// A real screen: shot name, scrolled by `scroll` dp; with `bar`, the search bar at its top stays put.
function screen(name, o = {}) {
  const bg = o.bg ?? DARK, s = o.scroll ?? 0;
  let h = `<div class="fill" style="background:${bg}"></div>
    <div style="position:absolute;left:0;right:0;top:${TOP}px;bottom:0;overflow:hidden"><img class="shot" src="shots/${name}.jpg" style="top:${-s}px"></div>`;
  if (o.bar && s > 0) h += `<div style="position:absolute;left:0;right:0;top:${TOP}px;height:58px;overflow:hidden;background:${bg}"><img class="shot" src="shots/${name}.jpg" style="top:0"></div>`;
  return h + (o.extra ?? "") + status(o.light);
}
// Screen y (dp) of a point at y in a shot scrolled by s.
const Y = (y, s = 0) => y + TOP - s;
const glow = (x, y, w, h, o, light = false) => (o > 0 ? `<div class="glow" style="left:${x}px;top:${y}px;width:${w}px;height:${h}px;opacity:${o};background:${light ? "rgba(70,90,180,.16)" : "rgba(183,196,255,.16)"};box-shadow:inset 0 0 0 2px ${light ? "#4a5ec0" : "var(--accent)"}"></div>` : "");
const pulse = (t, t0, t1) => Math.sin(clamp((t - t0) / (t1 - t0)) * Math.PI);
