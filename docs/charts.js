(() => {
  const $ = (selector) => document.querySelector(selector);
  const center = Number(document.body.dataset.center);
  const root = center ? "../../" : "";
  const { through, asOf } = window.radarStats;
  const periods = center ? window.radarStats.local[center] : window.radarStats.periods;
  const weekdays = ["Pon", "Wt", "Śr", "Czw", "Pt", "Sob", "Niedz"];
  const pending = "Zbieramy statystyki. Potrwa to kilka dni.";
  const fmt = (n) => n.toLocaleString("pl-PL");
  const time = (h) => String(h).padStart(2, "0") + ":00";
  function plot(values, label, style = "") {
    const max = Math.max(...values);
    const bars = values
      .map(
        (value, i) =>
          `<i tabindex="0" role="img" aria-label="${label(i)} · ${fmt(value)}"
      class="${value === max && max ? "peak" : ""}"
      style="height:${max ? (100 * value) / max : 0}%"></i>`,
      )
      .join("");
    return `<div class="plot ${style}">${bars}</div><div class="axis">
    <span>${label(0)}</span><span>${label(Math.floor(values.length / 2))}</span><span>${label(values.length - 1)}</span></div>`;
  }
  function card(icon, title, number, detail, body) {
    return `<article><h3><img src="${root}assets/${icon}.svg" alt="">${title}</h3>
    <strong>${number}</strong><p>${detail}</p>${body}</article>`;
  }
  function render(n) {
    document
      .querySelectorAll("[data-days]")
      .forEach((b) => b.setAttribute("aria-pressed", Number(b.dataset.days) === n));
    const stats = periods?.[n];
    const total = stats?.days.reduce((a, b) => a + b, 0);
    const charts = $("#charts");
    if (!total) {
      $("#source").textContent = "";
      charts.innerHTML =
        '<div class="collect"><img src="' +
        root +
        'assets/radar.svg" alt=""><div><h3>' +
        pending +
        "</h3><p>Tu zobaczysz, w które dni i o jakich godzinach radar wykrywa wcześniejsze terminy.</p></div></div>";
      return;
    }
    const { days, hours, centers, top, heat, gain, wait } = stats;
    const day = (i) => {
      const date = new Date(through + "T12:00:00Z");
      date.setUTCDate(date.getUTCDate() - n + i + 1);
      return date.toLocaleDateString("pl-PL", { day: "numeric", month: "short", timeZone: "UTC" });
    };
    $("#source").textContent =
      day(0) +
      " – " +
      day(n - 1) +
      " · aktualizacja " +
      new Date(asOf).toLocaleString("pl-PL", {
        timeZone: "Europe/Warsaw",
        dateStyle: "short",
        timeStyle: "short",
      });
    const peak = hours.indexOf(Math.max(...hours));
    const week = heat.map((row) => row.reduce((a, b) => a + b, 0));
    const high = Math.max(...heat.flat());
    const grid = heat
      .map(
        (row, d) =>
          "<span>" +
          weekdays[d] +
          "</span>" +
          row
            .map(
              (v, h) =>
                `<button style="background:rgba(36,91,237,${0.05 + (0.95 * v) / high})" aria-label="${weekdays[d]} · ${time(h)} · wykrycia: ${v}"></button>`,
            )
            .join(""),
      )
      .join("");
    const current = new Date().toLocaleDateString("sv-SE", { timeZone: "Europe/Warsaw" }) === through;
    charts.innerHTML =
      card(
        "chart-no-axes-column",
        "Wykryte terminy",
        fmt(total),
        (current ? "Dziś" : day(n - 1)) + " · " + days.at(-1),
        plot(days, day),
      ) +
      card(
        "clock-3",
        "Najwięcej wykryć",
        time(peak) + "–" + time(peak + 1),
        fmt(hours[peak]) + " w tej godzinie",
        plot(hours, time, "hours"),
      ) +
      card(
        "calendar-days",
        "Najlepszy dzień",
        ["Poniedziałek", "Wtorek", "Środa", "Czwartek", "Piątek", "Sobota", "Niedziela"][
          week.indexOf(Math.max(...week))
        ],
        Math.max(...week) + " wykryć",
        plot(week, (i) => weekdays[i]),
      ) +
      card(
        "arrow-right",
        "Średnie przyspieszenie",
        gain === null ? "—" : fmt(gain) + (gain === 1 ? " dzień" : " dni"),
        gain === null ? pending : "Względem podanej daty egzaminu, dla wykryć z datą porównania.",
        "",
      ) +
      card(
        "bell",
        "Pierwszy alert",
        wait === null ? "—" : wait < 60 ? (wait || "<1") + " min" : fmt(Math.round(wait / 6) / 10) + " godz.",
        wait === null
          ? pending
          : "Średnio od włączenia radaru do pierwszego alertu o zweryfikowanym terminie, tylko dla sesji z alertem.",
        "",
      ) +
      (center
        ? ""
        : card(
            "map-pin",
            "Ośrodki z wykryciami",
            centers,
            "Najwięcej wykryć",
            top
              .map(([id, count]) => {
                const p = points.find((p) => p.id === id);
                return p
                  ? `<a class="rank" href="word/${p.slug}/"><span>${p.name}</span><b>${fmt(count)}</b></a>`
                  : "";
              })
              .join(""),
          )) +
      '<article class="heat"><h3>Wykrycia według dnia i godziny</h3><p id="cell" aria-live="polite">Wybierz pole, aby sprawdzić liczbę wykryć.</p><div class="matrix">' +
      grid +
      "<span></span>" +
      hours.map((_, i) => "<small>" + (i % 3 ? "" : i) + "</small>").join("") +
      "</div></article>";
    for (const b of charts.querySelectorAll(".matrix button")) {
      b.onclick =
        b.onfocus =
        b.onmouseenter =
          () => {
            $("#cell").textContent = b.getAttribute("aria-label");
          };
    }
  }
  document.querySelectorAll("[data-days]").forEach((b) => (b.onclick = () => render(Number(b.dataset.days))));
  render(7);
})();
