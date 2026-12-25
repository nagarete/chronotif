// What vs.html and reddit.html share: the made-up apps and notifications on both shades, and the
// timing helpers. Glimmer is a photo app. Loaded in the head: a script tag in the body lets the page paint
// once before render(0), which changes how sharp the scaled logo is drawn.

const GLYPH = {
  chat: "M4,3h16a2,2 0,0 1,2 2v10a2,2 0,0 1,-2 2H9l-5,4v-4a2,2 0,0 1,-2 -2V5a2,2 0,0 1,2 -2z",
  parcel: "M12,2l9,4.5v11L12,22l-9,-4.5v-11L12,2zM12,4.2L6.2,7.1 12,10l5.8,-2.9L12,4.2zM5,8.7v7.6l6,3v-7.6l-6,-3zM19,8.7l-6,3v7.6l6,-3V8.7z",
  calendar: "M7,2h2v2h6V2h2v2h2a2,2 0,0 1,2 2v14a2,2 0,0 1,-2 2H5a2,2 0,0 1,-2 -2V6a2,2 0,0 1,2 -2h2V2zM5,9v11h14V9H5zM7,11h4v4H7v-4z",
  bank: "M12,2L21,7v2H3V7l9,-5zM5,10h2v7H5v-7zM9,10h2v7H9v-7zM13,10h2v7h-2v-7zM17,10h2v7h-2v-7zM3,18h18v3H3v-3z",
  heart: "M12,21l-1.4,-1.3C5.4,15 2,11.9 2,8.1 2,5 4.4,2.6 7.5,2.6c1.7,0 3.4,.8 4.5,2.1 1.1,-1.3 2.8,-2.1 4.5,-2.1C19.6,2.6 22,5 22,8.1c0,3.8 -3.4,6.9 -8.6,11.6L12,21z",
  cloud: "M19,18H6a4,4 0,0 1,-.6 -8A6,6 0,0 1,17 8a5,5 0,0 1,2 10z",
};
const COLOR = { chat: "#2EAD6B", parcel: "#E8813A", calendar: "#4C6FE0", bank: "#14806F", heart: "#C2449F", cloud: "#2EAD6B" };
const NAME = { chat: "Murmur", parcel: "Parcelly", calendar: "Daybook", bank: "Fernbank", heart: "Glimmer", cloud: "Murmur" };
const svg = (app) => `<svg viewBox="0 0 24 24"><path d="${GLYPH[app]}"/></svg>`;
const $ = (id) => document.getElementById(id);

// The same notifications on both screens. Last check: ten minutes ago.
const N = {
  maya:   { app: "chat", person: ["MC", "#F06292"], title: "Maya Chen", body: "Look at this view", time: "now", thumb: true,
            stockBody: "Ordered you a flat white · Look at this view" },
  day:    { app: "calendar", title: "Design review in 15 min", body: "11:00 · Room 4", time: "now" },
  fern:   { app: "bank", title: "You paid Corner Café", body: "€4.20 · Main account", time: "4m" },
  parcel: { app: "parcel", title: "Out for delivery", body: "Arriving today, 2–4 PM", time: "31m" },
  hike:   { app: "chat", person: ["H", "#64B5F6"], title: "Hiking crew", body: "Emma Wilson: I’ll drive, room for three", time: "1h" },
  glim:   { app: "heart", title: "Leo Park liked your photo", body: "and 11 others", time: "2h" },
  pNew:   { app: "parcel", title: "Delivered", body: "Left at your front door", time: "now" },
};

// The ongoing backup stock Android keeps on top.
const RUN_CARD =
  `<div class="abs sc" id="s_run"><div class="sic" style="background:${COLOR.cloud}">${svg("cloud")}</div>
   <div><div class="sapp">Murmur · <span class="st">now</span></div><div class="stitle">Backing up chats</div><div class="bar"><b></b></div></div><span></span></div>`;

const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
const inOut = (x) => (x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2);
const out = (x) => 1 - Math.pow(1 - x, 3);
const k = (t, t0, t1, e = inOut) => e(clamp((t - t0) / (t1 - t0)));
const mix = (a, b, p) => a + (b - a) * p;
