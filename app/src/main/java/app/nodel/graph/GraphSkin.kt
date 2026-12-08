package app.nodel.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.nodel.core.ui.NodelTokens

/**
 * Nodel's look for relate-memory's graph viewer: the viewer page styled like the rest of the app, without changing the
 * library's page.
 *
 * The viewer draws everything, the graph's canvas included, from CSS variables, so a stylesheet added to its head is
 * enough: Nodel's light grey page, white cards and ink text; edges dark enough to see; chips that look like Nodel's own
 * (white pills, solid ink when on) and wrap onto a second line on a phone instead of running off the screen; Nodel's
 * Inter font, read from the app's resources. On a phone the filters and the legend wait behind a "Filters" button next
 * to the search, so the graph keeps the screen (a few lines of script add the button).
 *
 * Limits: the graph's layout (how far apart the nodes sit) is the library's; only its colours, fonts and the controls
 * around it change here.
 */
object GraphSkin {
    /** Where the page is loaded from, so it can read Nodel's font from the app's resources (and nothing else). */
    const val BASE_URL = "file:///android_res/"

    /**
     * Returns [html] with Nodel's stylesheet added at the end of its head, so it wins over the page's own styles, and the
     * "Filters" button's script at the end of its body.
     *
     * @param html The viewer page, from relate-memory's graphHtml.
     * @param t Nodel's design tokens.
     * @return The page with both; unchanged if it has no head or already has them.
     */
    fun apply(html: String, t: NodelTokens = NodelTokens()): String {
        val head = html.indexOf("</head>")
        if (head < 0 || MARK in html) return html
        val styled = html.substring(0, head) + "<style $MARK>\n" + css(t) + "</style>\n" + html.substring(head)
        val body = styled.lastIndexOf("</body>")
        return if (body < 0) styled else styled.substring(0, body) + "<script>\n" + SCRIPT + "</script>\n" + styled.substring(body)
    }

    // Adds the "Filters" button after the search box; it shows or hides the filters and the legend (phones only, by CSS).
    private val SCRIPT = """
        (function () {
          var search = document.querySelector(".search");
          if (!search) return;
          var b = document.createElement("button");
          b.className = "chip nodel-filters"; b.type = "button"; b.textContent = "Filters";
          b.setAttribute("aria-pressed", "false"); b.setAttribute("aria-label", "Show filters and the legend");
          b.onclick = function () {
            var open = document.documentElement.classList.toggle("nodel-filters-open");
            b.setAttribute("aria-pressed", String(open));
          };
          search.insertAdjacentElement("afterend", b);
        })();
    """.trimIndent() + "\n"

    private const val MARK = "id=\"nodel-skin\""

    private fun Color.hex() = "#%06X".format(0xFFFFFF and toArgb())

    /** The stylesheet, from Nodel's [t]okens. */
    fun css(t: NodelTokens = NodelTokens()): String = """
        @font-face { font-family: "Nodel Inter"; src: url("file:///android_res/font/inter.ttf"); font-weight: 100 900; font-display: swap; }
        :root:root {
          --bg: ${t.canvas.hex()}; --surface: ${t.card.hex()}; --ink: ${t.text.hex()}; --muted: ${t.muted.hex()}; --line: ${t.line.hex()};
          /* Edges: on a big graph the page draws them at a third of their colour, so the colour is dark. */
          --edge: #7F8792;
          --you: ${t.link.hex()};
          --kind-person: #DD6B26; --kind-place: #0C9070; --kind-org: ${t.violet.hex()}; --kind-event: #D23C78;
          --kind-thing: #7A8A16; --kind-other: #737A85; --pref: #B98306;
          /* The agents' records (AgentLayer), drawn as squares: Health red, Money sky, Personal brown, Plans gold, Actions green; notes slate. */
          --kind-health: #D64040; --kind-money: #0F8FC9; --kind-detail: #8A5A2B; --kind-plan: #C99500; --kind-action: #2E9E5B; --kind-note: #4B5563;
          --font-ui: "Nodel Inter", system-ui, sans-serif; --font-display: "Nodel Inter", system-ui, sans-serif;
          color-scheme: light;
        }
        body { -webkit-font-smoothing: antialiased; }

        /* The top bar sits on Nodel's page, like the screen's header. */
        .bar { background: var(--bg); border-bottom: 0; padding-block: 10px 8px; }
        .search input { background: var(--surface); border: 1px solid var(--line); border-radius: 16px; padding: 10px 12px 10px 36px; }
        .search::before { left: 14px; } .search::after { left: 23px; }

        /* Chips as Nodel draws them: white pills with ink text, solid ink when on. Never faded grey. */
        .chip { background: var(--surface); border: 1px solid var(--line); color: var(--ink); padding: 6px 14px; font-weight: 500; font-size: 0.86rem; }
        .chip[aria-pressed="true"] { background: var(--ink); border-color: var(--ink); color: var(--surface); }
        .chip[aria-pressed="false"] { color: var(--ink); }
        .seg { border: 1px solid var(--line); background: var(--surface); }
        .seg button { background: var(--surface); color: var(--ink); padding: 6px 14px; font-weight: 500; font-size: 0.86rem; }
        .seg button[aria-pressed="true"] { background: var(--ink); color: var(--surface); }
        .label-small { color: var(--muted); font-weight: 500; }

        /* The legend shows or hides a kind: white when shown, faded and struck through when hidden. */
        .legend .chip, .legend .chip[aria-pressed="true"] { background: color-mix(in srgb, var(--surface) 94%, transparent); border-color: var(--line); color: var(--ink); }
        .legend .chip[aria-pressed="false"] { color: var(--muted); text-decoration: line-through; opacity: 0.7; }

        /* See-through, so a label behind a zoom button stays readable. */
        .zoom button { background: color-mix(in srgb, var(--surface) 80%, transparent); backdrop-filter: blur(4px); border: 1px solid var(--line);
          border-radius: 12px; color: var(--ink); box-shadow: 0 2px 8px rgb(22 24 29 / 0.08); }
        .local-chip { box-shadow: 0 4px 14px rgb(22 24 29 / 0.12); }

        /* The details panel is one of Nodel's white cards. */
        .panel { border: 0; border-radius: 24px; box-shadow: 0 8px 28px rgb(22 24 29 / 0.14); }
        .stat, .fact, .topic, .note { border-radius: 14px; }
        .stat { padding: 8px 10px; }
        .stat b { font-size: 1.2rem; }
        .stat span { font-size: 0.74rem; line-height: 1.3; }
        /* "me's memory": the memory user's id, which in Nodel is always "me". The timeline shows the date instead. */
        .panel > .peek-bar + section > .kind { display: none; }
        .results { border-radius: 14px; }

        .timeline { background: var(--surface); border-top: 1px solid var(--line); }
        .play { background: var(--ink); color: var(--surface); border: 0; border-radius: 999px; padding: 7px 18px; }
        .ticks button { color: var(--muted); }
        .ticks button.past { color: var(--ink); }

        .nodel-filters { display: none; }

        /*
         * Phones (about 360 px wide): every control stays on screen, wrapping instead of scrolling sideways out of
         * sight, and compact, so the graph keeps most of the screen. The legend runs along the top edge at full width;
         * the zoom buttons stand on the right, above the summary card.
         */
        @media (max-width: 760px) {
          .bar { gap: 8px; padding-block: 8px 6px; }
          .search input { padding-block: 8px; }
          .controls { flex-wrap: wrap; overflow: visible; gap: 6px; }
          .chip, .seg button { font-size: 0.8rem; padding: 5px 12px; }
          .label-small { font-size: 0.75rem; }
          .legend { top: 8px; left: 10px; right: 10px; max-width: none; flex-wrap: wrap; overflow: visible; gap: 4px; }
          .legend .chip { font-size: 0.72rem; padding: 2px 9px; gap: 5px; }
          .legend .dot { width: 7px; height: 7px; }
          .zoom { top: auto; bottom: 78px; right: 10px; flex-direction: column; gap: 6px; }
          .zoom button { width: 34px; height: 34px; }
          .panel { border-radius: 22px; }
          .timeline { gap: 4px 10px; padding-block: 6px 8px; }
          .play { padding: 5px 14px; font-size: 0.85rem; }
          /* The filters and the legend wait behind the Filters button, next to the search. */
          .search { flex: 1 1 0; min-width: 0; }
          .nodel-filters { display: inline-flex; order: 2; flex: none; padding: 8px 14px; }
          html:not(.nodel-filters-open) .controls, html:not(.nodel-filters-open) .legend { display: none; }
          /* One line each at the bottom: the summary and the time. */
          .peek-bar { font-size: 0.8rem; }
          .time-label { font-size: 0.75rem; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
        }
    """.trimIndent() + "\n"
}
