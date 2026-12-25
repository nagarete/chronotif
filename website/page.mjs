// The masthead and footer every page shares, put in place of %CHRONOTIF_MASTHEAD% and
// %CHRONOTIF_FOOTER% by vite.config.js.

// On the homepage the links stay plain #anchors: a "/#…" link would reload it when its address has a query.
export const masthead = (home) => `    <header class="masthead">
      <div class="wrap masthead__inner">
        <a class="brand" href="/" aria-label="Chronotif home">
          <img src="/favicon.svg" alt="" width="28" height="28" />
          <span>Chronotif</span>
        </a>
        <nav class="nav" aria-label="Primary">
          <ul>
            <li><a href="${home ? "" : "/"}#how-it-works">How it works</a></li>
            <li><a href="${home ? "" : "/"}#privacy">Privacy</a></li>
            <li><a href="${home ? "" : "/"}#install">Install</a></li>
            <li><a href="${home ? "" : "/"}#faq">FAQ</a></li>
          </ul>
        </nav>
        <a class="masthead__gh" href="https://github.com/nagarete/chronotif">
          <svg aria-hidden="true" viewBox="0 0 16 16" width="18" height="18"><path fill="currentColor" d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z"/></svg>
          <span>GitHub</span>
        </a>
      </div>
    </header>`;

const TRADEMARKS = `          <p class="footer__note">
            iPhone and iOS are trademarks of Apple Inc. Chronotif is not affiliated with or endorsed
            by Apple.
          </p>
`;

export const footer = (home) => `    <footer class="footer">
      <div class="wrap footer__inner">
        <div class="footer__brand">
          <a class="brand" href="/">
            <img src="/favicon.svg" alt="" width="24" height="24" />
            <span>Chronotif</span>
          </a>
          <p>
            Free software under the
            <a href="https://github.com/nagarete/chronotif/blob/main/LICENSE">GPL-3.0-or-later</a>.
            Made by <a href="https://nagarete.dev">nagarete</a>.
          </p>
${home ? TRADEMARKS : ""}        </div>
        <nav aria-label="Project">
          <ul class="footer__links">
            <li><a href="https://github.com/nagarete/chronotif">Source code</a></li>
            <li><a href="/releases">Release notes</a></li>
            <li><a href="https://github.com/nagarete/chronotif/releases">Releases on GitHub</a></li>
            <li><a href="/feedback">Send feedback</a></li>
            <li><a href="https://github.com/nagarete/chronotif/issues">Issues</a></li>
            <li><a href="https://github.com/nagarete/chronotif/blob/main/CONTRIBUTING.md">Contributing</a></li>
            <li><a href="https://github.com/nagarete/chronotif/blob/main/SECURITY.md">Security</a></li>
            <li><a href="https://ko-fi.com/nagarete">Support on Ko-fi</a></li>
          </ul>
        </nav>
      </div>
    </footer>`;
