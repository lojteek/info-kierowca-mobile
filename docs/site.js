const $ = (selector) => document.querySelector(selector);
const { names, periods, through } = window.radarStats;
const menu = $("#menu");
function toggleMenu(open) {
  $("#nav").classList.toggle("open", open);
  menu.setAttribute("aria-expanded", open);
}
menu.onclick = () => toggleMenu(!$("#nav").classList.contains("open"));
$("#nav").onclick = () => toggleMenu(false);
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") toggleMenu(false);
});
$("#pobierz").append($(".stores").cloneNode(true));

const all = Object.values(names).sort((a, b) => a.localeCompare(b, "pl"));
$("#coverage").textContent = all.length + " ośrodków WORD w całej Polsce";
const normalize = (s) => s.toLowerCase().normalize("NFD").replace(/\p{M}/gu, "").replaceAll("ł", "l");
function filterCenters(expanded) {
  const query = normalize($("#find").value.trim());
  const matches = all.filter((s) => normalize(s).includes(query));
  const rows = expanded ? matches : matches.slice(0, 9);
  $("#centers").replaceChildren(
    ...rows.map((s) => {
      const row = document.createElement("li");
      row.textContent = s;
      return row;
    }),
  );
  if (!matches.length) $("#centers").textContent = "Brak wyników. Spróbuj wpisać fragment nazwy.";
  $("#more").hidden = matches.length <= 9;
  $("#more").textContent = expanded ? "Zwiń listę" : "Pokaż wszystkie (" + matches.length + ")";
  $("#more").onclick = () => {
    filterCenters(!expanded);
    if (expanded) $("#osrodki").scrollIntoView();
  };
}
$("#find").oninput = () => filterCenters(false);
filterCenters(false);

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
  return `<article><h3><img src="assets/${icon}.svg" alt="">${title}</h3>
    <strong>${number}</strong><p>${detail}</p>${body}</article>`;
}
function render(n) {
  const { days, hours, centers, top } = periods[n];
  const total = days.reduce((sum, v) => sum + v, 0);
  const peak = hours.indexOf(Math.max(...hours));
  const day = (i) => {
    if (!through) return "Dzień " + (i + 1);
    const date = new Date(through + "T12:00:00Z");
    date.setUTCDate(date.getUTCDate() - n + i + 1);
    return date.toLocaleDateString("pl-PL", { day: "numeric", month: "short", timeZone: "UTC" });
  };
  $("#source").textContent = through
    ? "Wykrycia w aplikacji · " + day(0) + " – " + day(n - 1) + " " + through.slice(0, 4)
    : "Dane przykładowe · podgląd statystyk z " + n + " dni";
  $("#charts").innerHTML =
    card(
      "chart-no-axes-column",
      "Wykryte terminy",
      fmt(total),
      "Średnio " + fmt(Math.round(total / n)) + " dziennie",
      plot(days, day),
    ) +
    card(
      "clock-3",
      "Najwięcej wykryć",
      total ? time(peak) + "–" + time(peak + 1) : "—",
      total ? fmt(hours[peak]) + " w tej godzinie" : "Brak wykryć w tym okresie",
      plot(hours, time, "hours"),
    ) +
    card(
      "map-pin",
      "Ośrodki z wykryciami",
      centers,
      centers ? "Najwięcej wykryć w wybranym okresie" : "Brak danych do rankingu",
      top
        .map(([id, count]) => `<div class="rank"><span>${names[id]}</span><b>${fmt(count)}</b></div>`)
        .join(""),
    );
  document.querySelectorAll("[data-days]").forEach((button) => {
    button.setAttribute("aria-pressed", Number(button.dataset.days) === n);
  });
}
document.querySelectorAll("[data-days]").forEach((button) => {
  button.onclick = () => render(Number(button.dataset.days));
});
render(7);
