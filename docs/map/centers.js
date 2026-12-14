const points = [
  {
    "id": 3003,
    "name": "DORD Bolesławiec",
    "location": "Bolesławiec",
    "lat": 51.26418,
    "lon": 15.5697,
    "slug": "boleslawiec"
  },
  {
    "id": 2,
    "name": "DORD Jelenia Góra",
    "location": "Jelenia Góra",
    "lat": 50.89973,
    "lon": 15.72899,
    "slug": "jelenia-gora"
  },
  {
    "id": 68,
    "name": "DORD Jelenia Góra O/T Głogów",
    "location": "Głogów",
    "lat": 51.66361,
    "lon": 16.0845,
    "slug": "glogow"
  },
  {
    "id": 72,
    "name": "DORD Jelenia Góra O/T Milicz",
    "location": "Milicz",
    "lat": 51.5277,
    "lon": 17.27137,
    "slug": "milicz"
  },
  {
    "id": 1,
    "name": "DORD Legnica",
    "location": "Legnica",
    "lat": 51.21006,
    "lon": 16.1619,
    "slug": "legnica"
  },
  {
    "id": 1002,
    "name": "DORD Legnica /del Lubań",
    "location": "Lubań",
    "lat": 51.12014,
    "lon": 15.28768,
    "slug": "luban"
  },
  {
    "id": 4,
    "name": "DORD Wałbrzych",
    "location": "Wałbrzych",
    "lat": 50.77141,
    "lon": 16.28432,
    "slug": "walbrzych"
  },
  {
    "id": 5,
    "name": "DORD Wałbrzych /O Kłodzko",
    "location": "Kłodzko",
    "lat": 50.43488,
    "lon": 16.66145,
    "slug": "klodzko"
  },
  {
    "id": 63,
    "name": "DORD Wałbrzych /O Świdnica",
    "location": "Świdnica",
    "lat": 50.84378,
    "lon": 16.48859,
    "slug": "swidnica"
  },
  {
    "id": 3,
    "name": "DORD Wrocław",
    "location": "Wrocław",
    "lat": 51.10286,
    "lon": 17.03006,
    "slug": "wroclaw"
  },
  {
    "id": 21,
    "name": "MORD Kraków",
    "location": "Kraków",
    "lat": 50.06143,
    "lon": 19.93658,
    "slug": "krakow"
  },
  {
    "id": 64,
    "name": "MORD Kraków /O Oświęcim",
    "location": "Oświęcim",
    "lat": 50.03437,
    "lon": 19.21037,
    "slug": "oswiecim"
  },
  {
    "id": 22,
    "name": "MORD Kraków/O Kraków",
    "location": "Kraków",
    "lat": 50.06143,
    "lon": 19.93658,
    "slug": "krakow-22"
  },
  {
    "id": 24,
    "name": "MORD Nowy Sącz",
    "location": "Nowy Sącz",
    "lat": 49.62177,
    "lon": 20.69705,
    "slug": "nowy-sacz"
  },
  {
    "id": 69,
    "name": "MORD Nowy Sącz O/T Nowy Targ",
    "location": "Nowy Targ",
    "lat": 49.47783,
    "lon": 20.03228,
    "slug": "nowy-targ"
  },
  {
    "id": 23,
    "name": "MORD Tarnów",
    "location": "Tarnów",
    "lat": 50.01381,
    "lon": 20.98698,
    "slug": "tarnow"
  },
  {
    "id": 43,
    "name": "PORD Gdańsk",
    "location": "Gdańsk",
    "lat": 54.35227,
    "lon": 18.64912,
    "slug": "gdansk"
  },
  {
    "id": 73,
    "name": "PORD Gdańsk O/Chojnice",
    "location": "Chojnice",
    "lat": 53.69554,
    "lon": 17.55701,
    "slug": "chojnice"
  },
  {
    "id": 42,
    "name": "PORD Gdańsk O/Gdynia",
    "location": "Gdynia",
    "lat": 54.51889,
    "lon": 18.53188,
    "slug": "gdynia"
  },
  {
    "id": 10,
    "name": "WORD Biała Podlaska",
    "location": "Biała Podlaska",
    "lat": 52.03238,
    "lon": 23.11652,
    "slug": "biala-podlaska"
  },
  {
    "id": 65,
    "name": "WORD Biała Podlaska /O Łuków",
    "location": "Łuków",
    "lat": 51.929,
    "lon": 22.37956,
    "slug": "lukow"
  },
  {
    "id": 38,
    "name": "WORD Białystok",
    "location": "Białystok",
    "lat": 53.13333,
    "lon": 23.16433,
    "slug": "bialystok"
  },
  {
    "id": 38001,
    "name": "WORD Białystok del / Bielsk Podlaski ",
    "location": "Bielsk Podlaski",
    "lat": 52.76512,
    "lon": 23.18647,
    "slug": "bielsk-podlaski"
  },
  {
    "id": 8,
    "name": "WORD Bydgoszcz",
    "location": "Bydgoszcz",
    "lat": 53.1235,
    "lon": 18.00762,
    "slug": "bydgoszcz"
  },
  {
    "id": 8001,
    "name": "WORD Bydgoszcz O/T Inowrocław",
    "location": "Inowrocław",
    "lat": 52.79886,
    "lon": 18.26387,
    "slug": "inowroclaw"
  },
  {
    "id": 12,
    "name": "WORD Chełm",
    "location": "Chełm",
    "lat": 51.14312,
    "lon": 23.4716,
    "slug": "chelm"
  },
  {
    "id": 29,
    "name": "WORD Ciechanów",
    "location": "Ciechanów",
    "lat": 52.88141,
    "lon": 20.61996,
    "slug": "ciechanow"
  },
  {
    "id": 29001,
    "name": "WORD Ciechanów O/T Mława",
    "location": "Mława",
    "lat": 53.11278,
    "lon": 20.3841,
    "slug": "mlawa"
  },
  {
    "id": 44,
    "name": "WORD Częstochowa",
    "location": "Częstochowa",
    "lat": 50.79646,
    "lon": 19.12409,
    "slug": "czestochowa"
  },
  {
    "id": 74,
    "name": "WORD Częstochowa O/T Zawiercie",
    "location": "Zawiercie",
    "lat": 50.48766,
    "lon": 19.41679,
    "slug": "zawiercie"
  },
  {
    "id": 53,
    "name": "WORD Elbląg",
    "location": "Elbląg",
    "lat": 54.1522,
    "lon": 19.40884,
    "slug": "elblag"
  },
  {
    "id": 14,
    "name": "WORD Gorzów Wielkopolski",
    "location": "Gorzów Wielkopolski",
    "lat": 52.73371,
    "lon": 15.22505,
    "slug": "gorzow-wielkopolski"
  },
  {
    "id": 2002,
    "name": "WORD Jelenia Góra / del Kamienna Góra ",
    "location": "Kamienna Góra",
    "lat": 50.78314,
    "lon": 16.03037,
    "slug": "kamienna-gora"
  },
  {
    "id": 2001,
    "name": "WORD Jelenia Góra del Bolesławiec",
    "location": "Bolesławiec",
    "lat": 51.26418,
    "lon": 15.5697,
    "slug": "boleslawiec-2001"
  },
  {
    "id": 55,
    "name": "WORD Kalisz",
    "location": "Kalisz",
    "lat": 51.76109,
    "lon": 18.09102,
    "slug": "kalisz"
  },
  {
    "id": 45,
    "name": "WORD Katowice",
    "location": "Katowice",
    "lat": 50.2597,
    "lon": 19.02173,
    "slug": "katowice"
  },
  {
    "id": 50,
    "name": "WORD Katowice O/T Bytom",
    "location": "Bytom",
    "lat": 50.34802,
    "lon": 18.93282,
    "slug": "bytom"
  },
  {
    "id": 46,
    "name": "WORD Katowice O/T Dąbrowa Górnicza",
    "location": "Dąbrowa Górnicza",
    "lat": 50.33394,
    "lon": 19.20479,
    "slug": "dabrowa-gornicza"
  },
  {
    "id": 48,
    "name": "WORD Katowice O/T Jastrzębie Zdrój",
    "location": "Jastrzębie Zdrój",
    "lat": 49.95542,
    "lon": 18.57479,
    "slug": "jastrzebie-zdroj"
  },
  {
    "id": 49,
    "name": "WORD Katowice O/T Rybnik",
    "location": "Rybnik",
    "lat": 50.09713,
    "lon": 18.54179,
    "slug": "rybnik"
  },
  {
    "id": 47,
    "name": "WORD Katowice O/T Tychy",
    "location": "Tychy",
    "lat": 50.13717,
    "lon": 18.96641,
    "slug": "tychy"
  },
  {
    "id": 62,
    "name": "WORD Kielce /O Ostrowiec Św.",
    "location": "Ostrowiec Świętokszyski",
    "lat": 50.92936,
    "lon": 21.38525,
    "slug": "ostrowiec-swietokszyski"
  },
  {
    "id": 56,
    "name": "WORD Konin",
    "location": "Konin",
    "lat": 52.22338,
    "lon": 18.25121,
    "slug": "konin"
  },
  {
    "id": 36,
    "name": "WORD Krosno",
    "location": "Krosno",
    "lat": 49.68866,
    "lon": 21.77058,
    "slug": "krosno"
  },
  {
    "id": 57,
    "name": "WORD Leszno",
    "location": "Leszno",
    "lat": 51.84034,
    "lon": 16.57494,
    "slug": "leszno"
  },
  {
    "id": 1001,
    "name": "WORD Lubin",
    "location": "Lubin",
    "lat": 51.40089,
    "lon": 16.20149,
    "slug": "lubin"
  },
  {
    "id": 11,
    "name": "WORD Lublin",
    "location": "Lublin",
    "lat": 51.25058,
    "lon": 22.57009,
    "slug": "lublin"
  },
  {
    "id": 66,
    "name": "WORD Lublin /O Puławy",
    "location": "Puławy",
    "lat": 51.41655,
    "lon": 21.96939,
    "slug": "pulawy"
  },
  {
    "id": 11001,
    "name": "WORD Lublin O/T Kraśnik",
    "location": "Kraśnik",
    "lat": 50.9236,
    "lon": 22.22706,
    "slug": "krasnik"
  },
  {
    "id": 75,
    "name": "WORD Olsztyn O/ Ełk",
    "location": "Ełk",
    "lat": 53.82824,
    "lon": 22.36469,
    "slug": "elk"
  },
  {
    "id": 33,
    "name": "WORD Opole",
    "location": "Opole",
    "lat": 50.67119,
    "lon": 17.92604,
    "slug": "opole"
  },
  {
    "id": 67,
    "name": "WORD Opole /O Kędzierzyn Koźle",
    "location": "Kędzierzyn Koźle",
    "lat": 50.34984,
    "lon": 18.22606,
    "slug": "kedzierzyn-kozle"
  },
  {
    "id": 71,
    "name": "WORD Opole /O Nysa",
    "location": "Nysa",
    "lat": 50.47379,
    "lon": 17.33437,
    "slug": "nysa"
  },
  {
    "id": 28,
    "name": "WORD Ostrołęka",
    "location": "Ostrołęka",
    "lat": 53.08621,
    "lon": 21.57566,
    "slug": "ostroleka"
  },
  {
    "id": 20,
    "name": "WORD Piotrków Trybunalski",
    "location": "Piotrków Trybunalski",
    "lat": 51.40547,
    "lon": 19.70321,
    "slug": "piotrkow-trybunalski"
  },
  {
    "id": 59,
    "name": "WORD Piła",
    "location": "Piła",
    "lat": 53.15145,
    "lon": 16.73782,
    "slug": "pila"
  },
  {
    "id": 58,
    "name": "WORD Poznań",
    "location": "Poznań",
    "lat": 52.40692,
    "lon": 16.92993,
    "slug": "poznan"
  },
  {
    "id": 37,
    "name": "WORD Przemyśl",
    "location": "Przemyśl",
    "lat": 49.78498,
    "lon": 22.76728,
    "slug": "przemysl"
  },
  {
    "id": 30,
    "name": "WORD Płock",
    "location": "Płock",
    "lat": 52.54682,
    "lon": 19.70638,
    "slug": "plock"
  },
  {
    "id": 30001,
    "name": "WORD Płock M/E Sochaczew",
    "location": "Sochaczew",
    "lat": 52.22944,
    "lon": 20.23838,
    "slug": "sochaczew"
  },
  {
    "id": 32,
    "name": "WORD Radom",
    "location": "Radom",
    "lat": 51.40253,
    "lon": 21.14714,
    "slug": "radom"
  },
  {
    "id": 32001,
    "name": "WORD Radom / Radomskiego",
    "location": "Radom",
    "lat": 51.40253,
    "lon": 21.14714,
    "slug": "radom-32001"
  },
  {
    "id": 32004,
    "name": "WORD Radom M/E Grójec",
    "location": "Grójec",
    "lat": 51.86252,
    "lon": 20.86757,
    "slug": "grojec"
  },
  {
    "id": 32003,
    "name": "WORD Radom M/E Kozienice",
    "location": "Kozienice",
    "lat": 51.58294,
    "lon": 21.54779,
    "slug": "kozienice"
  },
  {
    "id": 35,
    "name": "WORD Rzeszów",
    "location": "Rzeszów",
    "lat": 50.04132,
    "lon": 21.99901,
    "slug": "rzeszow"
  },
  {
    "id": 31,
    "name": "WORD Siedlce",
    "location": "Siedlce",
    "lat": 52.16772,
    "lon": 22.29006,
    "slug": "siedlce"
  },
  {
    "id": 31001,
    "name": "WORD Siedlce M/E Garwolin",
    "location": "Garwolin",
    "lat": 51.89747,
    "lon": 21.61466,
    "slug": "garwolin"
  },
  {
    "id": 18,
    "name": "WORD Sieradz",
    "location": "Sieradz",
    "lat": 51.59584,
    "lon": 18.73023,
    "slug": "sieradz"
  },
  {
    "id": 19001,
    "name": "WORD Skierniewice /del Kutno",
    "location": "Kutno",
    "lat": 52.23064,
    "lon": 19.36409,
    "slug": "kutno"
  },
  {
    "id": 40,
    "name": "WORD Suwałki",
    "location": "Suwałki",
    "lat": 54.11175,
    "lon": 22.93087,
    "slug": "suwalki"
  },
  {
    "id": 60,
    "name": "WORD Szczecin",
    "location": "Szczecin",
    "lat": 53.42894,
    "lon": 14.55302,
    "slug": "szczecin"
  },
  {
    "id": 60001,
    "name": "WORD Szczecin/ del Barlinek ",
    "location": "Barlinek",
    "lat": 52.99464,
    "lon": 15.21864,
    "slug": "barlinek"
  },
  {
    "id": 41,
    "name": "WORD Słupsk",
    "location": "Słupsk",
    "lat": 54.46405,
    "lon": 17.02872,
    "slug": "slupsk"
  },
  {
    "id": 34,
    "name": "WORD Tarnobrzeg",
    "location": "Tarnobrzeg",
    "lat": 50.57304,
    "lon": 21.67937,
    "slug": "tarnobrzeg"
  },
  {
    "id": 7,
    "name": "WORD Toruń",
    "location": "Toruń",
    "lat": 53.01375,
    "lon": 18.59814,
    "slug": "torun"
  },
  {
    "id": 9,
    "name": "WORD Toruń /O Grudziądz",
    "location": "Grudziądz",
    "lat": 53.48411,
    "lon": 18.75366,
    "slug": "grudziadz"
  },
  {
    "id": 26,
    "name": "WORD Warszawa M/E Bemowo",
    "location": "Warszawa (Powstańców Śląskich)",
    "lat": 52.252,
    "lon": 20.907,
    "slug": "warszawa-bemowo"
  },
  {
    "id": 25,
    "name": "WORD Warszawa M/E Odlewnicza",
    "location": "Warszawa (Odlewnicza)",
    "lat": 52.303,
    "lon": 21.02,
    "slug": "warszawa-odlewnicza"
  },
  {
    "id": 3002,
    "name": "WORD Wrocław M/E Oleśnica",
    "location": "Oleśnica",
    "lat": 51.21338,
    "lon": 17.38986,
    "slug": "olesnica"
  },
  {
    "id": 3001,
    "name": "WORD Wrocław M/E Oława",
    "location": "Oława",
    "lat": 50.9466,
    "lon": 17.2926,
    "slug": "olawa"
  },
  {
    "id": 6,
    "name": "WORD Włocławek",
    "location": "Włocławek",
    "lat": 52.64817,
    "lon": 19.0678,
    "slug": "wloclawek"
  },
  {
    "id": 13,
    "name": "WORD Zamość",
    "location": "Zamość",
    "lat": 50.72314,
    "lon": 23.25196,
    "slug": "zamosc"
  },
  {
    "id": 70,
    "name": "WORD Zamość O/Biłgoraj",
    "location": "Biłgoraj",
    "lat": 50.54114,
    "lon": 22.72204,
    "slug": "bilgoraj"
  },
  {
    "id": 15,
    "name": "WORD Zielona Góra",
    "location": "Zielona Góra",
    "lat": 51.93548,
    "lon": 15.50643,
    "slug": "zielona-gora"
  },
  {
    "id": 51,
    "name": "WORD w Bielsku-Białej",
    "location": "Bielsko-Biała",
    "lat": 49.822,
    "lon": 19.045,
    "slug": "bielsko-biala"
  },
  {
    "id": 16,
    "name": "WORD Łódź",
    "location": "Łódź",
    "lat": 51.77058,
    "lon": 19.47395,
    "slug": "lodz"
  },
  {
    "id": 19,
    "name": "WORD Łódź, OT w Skierniewicach",
    "location": "Skierniewice",
    "lat": 51.95485,
    "lon": 20.15837,
    "slug": "skierniewice"
  },
  {
    "id": 54,
    "name": "WORD – RCBRD Olsztyn",
    "location": "Olsztyn",
    "lat": 53.78376,
    "lon": 20.49272,
    "slug": "olsztyn"
  },
  {
    "id": 52,
    "name": "Wojewódzki Ośrodek Ruchu Drogowego w Kielcach",
    "location": "Kielce",
    "lat": 50.87033,
    "lon": 20.62752,
    "slug": "kielce"
  },
  {
    "id": 61,
    "name": "ZORD Koszalin",
    "location": "Koszalin",
    "lat": 54.19438,
    "lon": 16.17222,
    "slug": "koszalin"
  },
  {
    "id": 61001,
    "name": "ZORD Koszalin O/T Szczecinek",
    "location": "Szczecinek",
    "lat": 53.70791,
    "lon": 16.69937,
    "slug": "szczecinek"
  }
];
