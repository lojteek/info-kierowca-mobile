const $ = (selector) => document.querySelector(selector);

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

const all = points.slice().sort((a, b) => a.name.localeCompare(b.name, "pl"));
$("#coverage").textContent = all.length + " ośrodków WORD w całej Polsce";
const normalize = (s) => s.toLowerCase().normalize("NFD").replace(/\p{M}/gu, "").replaceAll("ł", "l");
function filterCenters(expanded) {
  const query = normalize($("#find").value.trim());
  const matches = all.filter((s) => normalize(s.name + " " + s.location).includes(query));
  const rows = expanded ? matches : matches.slice(0, 9);
  $("#centers").replaceChildren(
    ...rows.map((s) => {
      const row = document.createElement("li");
      const link = document.createElement("a");
      link.textContent = s.name + " →";
      link.href = "word/" + s.slug + "/";
      row.append(link);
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

const near = $("#near");
$("#locate").onclick = () => {
  const fail = () => {
    near.textContent = "Lokalizacja niedostępna. Wpisz miasto w wyszukiwarce.";
  };
  if (!navigator.geolocation) return fail();
  near.textContent = "Ustalam położenie…";
  navigator.geolocation.getCurrentPosition(
    ({ coords }) => {
      const rad = Math.PI / 180;
      const distance = (p) =>
        12742 *
        Math.asin(
          Math.sqrt(
            Math.sin(((coords.latitude - p.lat) * rad) / 2) ** 2 +
              Math.cos(coords.latitude * rad) *
                Math.cos(p.lat * rad) *
                Math.sin(((coords.longitude - p.lon) * rad) / 2) ** 2,
          ),
        );
      const links = all
        .slice()
        .sort((a, b) => distance(a) - distance(b))
        .slice(0, 3)
        .map((p) => {
          const a = document.createElement("a");
          a.href = "word/" + p.slug + "/";
          a.textContent = p.name + " · ok. " + Math.round(distance(p)) + " km";
          return a;
        });
      near.replaceChildren(...links);
    },
    fail,
    { timeout: 15000, maximumAge: 60000 },
  );
};
