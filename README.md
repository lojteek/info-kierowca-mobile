<p align="center"><img src="docs/brand/logo.png" alt="PrawkoRadar" height="72"></p>

# PrawkoRadar — wcześniejszy termin egzaminu na prawo jazdy (Android i iOS)

Aplikacja na telefon (Android w `app/`, iPhone w `ios/` — [opis wersji iOS](#ios)), która w tle sprawdza na [info-kierowca.pl](https://info-kierowca.pl)
wolne terminy egzaminu na prawo jazdy w wybranych ośrodkach WORD i powiadamia Cię, gdy pojawi się
termin **wcześniejszy** niż ten, na który już jesteś zapisany.

Wersja mobilna projektu [info-kierowca-notifier](https://github.com/FilipNowakowicz/info-kierowca-notifier)
(licencja MIT): ta sama logika wyszukiwania, limitów i logowania, przeniesiona z komputera na telefon.

![Jak działa PrawkoRadar](docs/jak-dziala.png)

![iPhone i Android](docs/galeria.png)

![Ekrany na iPhonie](docs/iphone-ekrany.png)

> PrawkoRadar nie jest aplikacją rządową ani WORD i nie jest z nimi powiązany. Korzysta z publicznie
> dostępnego serwisu info-kierowca.pl na Twoim koncie.

## Co potrafi

- **Obserwuje do 3 ośrodków WORD** naraz — z filtrem godzin, rodzaju egzaminu (teoria/praktyka)
  i najwcześniejszej akceptowalnej daty.
- **Sprawdza w tle** co 6 minut (do ustawienia; częściej serwis nie pozwala), z zachowaniem limitu serwisu (~10 wyszukiwań/h).
- **Powiadamia** z dźwiękiem i wibracją, gdy pojawi się wcześniejszy termin. Dotknięcie otwiera stronę
  rezerwacji już zalogowaną.
- **Historia radaru** — historia terminów wcześniejszych od Twojego, z godziną złapania i informacją,
  czy termin jest nadal wolny.
- **Logowanie raz** przez login.gov.pl (Profil Zaufany lub mObywatel); numer PKK i kategoria
  pobierają się z konta.
- **Ponowne logowanie** — sesja info-kierowca.pl wygasa po ok. godzinie. Z zapisanym loginem
  Profilu Zaufanego aplikacja sama przeklikuje logowanie i wpisuje login i hasło. Wersja ze Sklepu Play
  prosi Cię tylko o kod z SMS-a; wersja APK z GitHuba odczytuje go sama.
- **Konto PrawkoRadar** (e-mail, Google, Apple) i dostęp **7 dni za darmo od rejestracji, potem 9,99 zł za 14 dni** — jednorazowo, bez odnawiania.
- **Tryb demonstracyjny** z przykładowymi danymi — ekran logowania → „Zobacz przykład bez konta”.

Aplikacja tylko **czyta** dostępność terminów — niczego sama nie rezerwuje.

## Instalacja (Android)

- **Sklep Play** — docelowo (zobacz [Publikacja w Google Play](#publikacja-w-google-play)).
- **APK z GitHuba** — zakładka **Actions** → ostatni udany „Build Android” → artefakt `PrawkoRadar-apk`
  (albo plik z zakładki **Releases**). Otwórz go na telefonie i zezwól na instalację z tego źródła.

Wymagany Android 8.0 lub nowszy.

## Pierwsze uruchomienie

1. **Konto PrawkoRadar** — zaloguj się lub załóż konto (e-mail i hasło, Google albo Apple).
2. **Połącz info-kierowca.pl** — logowanie przez login.gov.pl (Profil Zaufany, mObywatel, bank).
   Numer PKK i kategoria pobiorą się same.
3. **Wstępna konfiguracja** — do 3 ośrodków WORD, rodzaj egzaminu (teoria / praktyka), kategoria,
   Twój obecny termin, godziny i data „szukaj od”.
4. **Włącz radar.** Monitorowanie wymaga dostępu **7 dni za darmo od rejestracji, potem 9,99 zł za 14 dni** (jednorazowo, bez odnawiania)
   — kupisz go w zakładce **Profil**.

Potem aplikacja ma trzy zakładki na dole:

| Zakładka | Co tam jest |
|---|---|
| **Radar** | najbliższy termin, odliczanie, włączanie i wstrzymywanie, sprawdzanie ręczne, ośrodki i filtry egzaminu |
| **Terminy** | szczegóły najlepszego terminu i przycisk rezerwacji, pozostałe wolne miejsca oraz rozwijana historia radaru |
| **Profil** | konto PrawkoRadar, dostęp 9,99 zł / 14 dni, połączenie z info-kierowca.pl, automatyczne logowanie Profilem Zaufanym, ustawienia (częstotliwość sprawdzania, „Sprawdź teraz”, zgody telefonu, pomoc, konfiguracja od nowa, dziennik) |

**Dlaczego nie co minutę?** info-kierowca.pl pozwala na ok. 10 wyszukiwań w ciągu godziny i po
przekroczeniu zwraca błąd 429 (blokada wyszukiwania). Dlatego radar sprawdza co 6 minut — jedno
sprawdzenie obejmuje wszystkie wybrane ośrodki — a ekran pokazuje odliczanie do następnego.

W wersji APK na Androidzie 13+ zgoda na SMS bywa zablokowana jako „ustawienie z ograniczeniami”:
**Ustawienia telefonu → Aplikacje → PrawkoRadar → ⋮ → Zezwól na ustawienia z ograniczeniami**,
potem nadaj zgodę jeszcze raz. Na Xiaomi/Huawei/Samsung włącz też „Autostart” i wyłącz usypianie
aplikacji w ustawieniach baterii producenta.

## Jak to działa

- Logowanie odbywa się w WebView — aplikacja i wbudowana przeglądarka **dzielą te same ciasteczka**,
  więc sesja z logowania jest używana do wyszukiwania, a „Rezerwacja” otwiera się od razu zalogowana.
- Co cykl aplikacja odświeża token (`/bknd/auth/api/v1/jwt/refresh`), a potem wywołuje to samo
  wyszukiwanie, którego używa strona rezerwacji (`MultipleCentersExams` lub `OneCenterExam`).
- Sesja ma twardy limit ok. 1 h. W wersji APK aplikacja loguje się ponownie w niewidocznym WebView
  i sama wpisuje 8-cyfrowy kod z SMS-a; po kolejnych porażkach czeka coraz dłużej (1, 2, 5, 15 min),
  a po 4 z rzędu przestaje i wysyła powiadomienie. W wersji ze Sklepu Play od razu przychodzi
  powiadomienie — dotknięcie otwiera logowanie z wpisanym loginem i hasłem, podajesz tylko kod.
- Sprawdzanie budzi telefon alarmem (działa też w trybie Doze); między sprawdzeniami telefon śpi.

### Prywatność

- Hasło Profilu Zaufanego jest szyfrowane kluczem z Android Keystore (na iPhonie: pęk kluczy)
  i nigdzie nie jest wysyłane poza formularz logowania gov.pl.
- Wersja APK wyciąga z SMS-ów tylko 8-cyfrowy kod Profilu Zaufanego i trzyma go wyłącznie w pamięci.
- Numer PKK i ciasteczka sesji trafiają wyłącznie do info-kierowca.pl.
- Konto PrawkoRadar (adres e-mail lub konto Google/Apple) obsługuje Firebase Authentication,
  a zakupy — RevenueCat (identyfikator konta i historia zakupów). Jeśli włączone są konta, statystyki użycia trafiają do Firestore (opis niżej).
- Konto można usunąć w aplikacji: **Profil → Usuń konto** (wymóg App Store i Google Play).

> Aplikacja korzysta z nieudokumentowanego API info-kierowca.pl, które może się w każdej chwili
> zmienić lub zostać zablokowane. Automatyczne logowanie zależy od wyglądu stron gov.pl.

## Budowanie

```bash
./gradlew :core:test                 # testy logiki (bez Android SDK: CORE_ONLY=1 ./gradlew :core:test)
./gradlew :app:bundlePlayRelease     # paczka .aab do Sklepu Play
./gradlew :app:assembleFullRelease   # .apk do instalacji z pliku (z odczytem SMS)
```

- `core/` — czysty Kotlin: zapytania, parsowanie terminów, limity, historia złapanych terminów,
  automat logowania przez Profil Zaufany (testowany bez telefonu).
- `app/` — aplikacja Android. Dwie wersje (*flavors*):
  - `play` — do Sklepu Play: bez uprawnień `RECEIVE_SMS` i `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`,
    których Google Play nie dopuszcza w takiej aplikacji;
  - `full` — APK z GitHuba: dodatkowo odczyt kodu z SMS-a i prośba o wyłączenie optymalizacji baterii
    (`app/src/full/AndroidManifest.xml`).
- `docs/brand/` — logo i grafiki (patrz niżej), `docs/screenshots/` — zrzuty ekranu robione
  automatycznie przez workflow „Screenshots” w trybie demonstracyjnym; `docs/compose_overview.py`
  składa z nich `docs/jak-dziala.png` i `docs/galeria.png`.

### Klucz do podpisywania (wymagany do Sklepu Play)

Wygeneruj raz *upload key* i trzymaj plik u siebie (nie w repozytorium):

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 upload.jks
```

W repozytorium (**Settings → Secrets and variables → Actions**) dodaj sekrety:
`SIGNING_KEYSTORE_BASE64` (wynik `base64`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (`upload`),
`SIGNING_KEY_PASSWORD`. Każdy „Build Android” daje wtedy podpisane `PrawkoRadar-play.aab` i `PrawkoRadar.apk`.

## Konta i płatności (Firebase + RevenueCat)

Bez tych kluczy aplikacja też się buduje: nie pyta o konto, a radar działa za darmo (wygodne do testów).

### Firebase Authentication (logowanie)

1. [console.firebase.google.com](https://console.firebase.google.com) → nowy projekt „PrawkoRadar”.
2. **Authentication → Sign-in method** — włącz: *E-mail/hasło*, *Google*, *Apple*.
3. **Aplikacja Android** (`io.github.lojteek.prawkoradar`) — dodaj odciski SHA-1 i SHA-256 klucza
   do podpisywania (upload key) **oraz** klucza z Play Console (*Podpisywanie aplikacji*), inaczej
   logowanie Google nie zadziała. Z pobranego `google-services.json` przepisz do sekretów GitHuba:
   - `FIREBASE_API_KEY` — `client[0].api_key[0].current_key`
   - `FIREBASE_ANDROID_APP_ID` — `client[0].client_info.mobilesdk_app_id`
   - `FIREBASE_PROJECT_ID` — `project_info.project_id`
   - `GOOGLE_WEB_CLIENT_ID` — `oauth_client` z `client_type: 3` (klient „Web”)
   Lokalnie te same nazwy możesz wpisać do `~/.gradle/gradle.properties`.
4. **Aplikacja iOS** (`io.github.lojteek.prawkoradar`) — pobierz `GoogleService-Info.plist` i połóż
   go w `ios/PrawkoRadar/` (jest w `.gitignore`). Utwórz `ios/Config/Secrets.xcconfig`:
   ```
   GOOGLE_REVERSED_CLIENT_ID = <REVERSED_CLIENT_ID z GoogleService-Info.plist>
   REVENUECAT_IOS_KEY = appl_...
   ```
5. **Apple** — w Xcode dodaj capability *Sign in with Apple* (projekt już ją deklaruje). Logowanie
   przez Apple na Androidzie wymaga jeszcze w Firebase: *Services ID*, klucza i Team ID z
   [developer.apple.com](https://developer.apple.com) (instrukcja w panelu Firebase przy dostawcy Apple).

### RevenueCat (płatność 9,99 zł / 14 dni)

1. **Produkt `prawkoradar_14_dni`, cena 9,99 zł:**
   - Play Console → *Produkty w aplikacji* → **produkt jednorazowy** (konsumpcyjny);
   - App Store Connect → *In-App Purchases* → **Non-Renewing Subscription**.
2. [app.revenuecat.com](https://app.revenuecat.com) → projekt z dwiema aplikacjami (Play Store i App
   Store), dodaj produkt w obu, utwórz **Offering** „default” (oznaczony jako *current*) z jednym
   pakietem zawierającym ten produkt. Entitlementy nie są potrzebne — aplikacja liczy 14 dni od zakupu lub końca aktywnego dostępu
   i dolicza kolejne zakupy.
3. Klucze publiczne SDK: `goog_...` → sekret `REVENUECAT_ANDROID_KEY`, `appl_...` → `REVENUECAT_IOS_KEY`
   w `ios/Config/Secrets.xcconfig`.

Zakupy są przypisane do konta PrawkoRadar (identyfikator użytkownika RevenueCat = uid z Firebase),
więc po zalogowaniu na innym telefonie dostęp jest od razu widoczny.

### Wspólna pula obserwacji (Cloud Firestore)

Aplikacja może dzielić się z innymi użytkownikami **samymi faktami o terminach** (ośrodek,
kategoria, egzamin, data-godzina, wolne miejsca, czas odczytu). Nigdy nie udostępnia sesji,
ciasteczek, numeru PKK ani PESEL — informacja dotyczy terminu w ośrodku, nie osoby. Każde urządzenie
nadal odpytuje info-kierowca.pl tylko z własnego konta i w granicach limitu tej strony, więc pula
**nie zwiększa** obciążenia info-kierowca.pl; szybsze wykrywanie terminów bierze się z tego, że wielu
użytkowników obserwuje ten sam ośrodek w rozłożonych momentach (tak samo działa mtermin). Gdy ktoś
zgłosi wcześniejszy termin, dostajesz powiadomienie oznaczone „z puli — niezweryfikowane”; potwierdzasz
je, otwierając rezerwację na info-kierowca.pl.

Funkcja jest wyłączona, dopóki nie skonfigurujesz Firebase (sekcja wyżej). Aby ją włączyć:

1. W [konsoli Firebase](https://console.firebase.google.com) → **Firestore Database** → *Utwórz bazę*
   (tryb produkcyjny, region europejski, np. `eur3`).
2. Zainstaluj [Firebase CLI](https://firebase.google.com/docs/cli) i zaloguj się: `firebase login`.
3. Z katalogu repozytorium wgraj reguły i indeks (pliki `firestore.rules`, `firestore.indexes.json`,
   `firebase.json` są już w repozytorium):

   ```bash
   firebase use <id-projektu>
   firebase deploy --only firestore:rules,firestore:indexes
   ```

Reguły pozwalają zapisywać wyłącznie dokumenty o dokładnie tym zestawie pól (żaden inny kształt
danych nie przejdzie), a `lastSeen` musi być zbliżony do czasu serwera, więc puli nie da się zapełnić
danymi z przeszłości ani „zaklepać” na przyszłość. Android dołącza `firebase-firestore` z tego samego
BoM; iOS — produkt `FirebaseFirestore` z pakietu Firebase (w `ios/project.yml`).

### Prywatność przy zmianie konta

Wylogowanie zatrzymuje radar i usuwa z telefonu ustawienia, PKK, historię, zapisane dane logowania,
sesję WWW, powiadomienia i stan widżetu. Po zalogowaniu trzeba ponownie skonfigurować radar.
Przy aktualizacji zalogowane konto zachowuje dotychczasowe ustawienia.

Przed wydaniem w projekcie Firebase wdroż funkcję reagującą na usunięcie użytkownika z Firebase
Authentication. Jest to wyzwalacz 1. generacji. Wymaga projektu z obsługą Cloud Functions.
Po wykonaniu usuwa profil w `stats_users` i zdarzenia w `stats_events` dla tego UID.
Nie modyfikuje zapisów rozliczeniowych `stats_sales` ani wspólnych obserwacji.
Sprawdź na kontach testowych, czy zdarzenia usuniętego konta znikają i czy dane drugiego konta pozostają.

```sh
npm ci --prefix functions
npm test --prefix functions
firebase deploy --only functions:deleteAccountAnalytics
```

### Panel właściciela (statystyki)

Aplikacja zapisuje do Firestore niewielki profil użytkownika (`stats_users`) i dziennik zdarzeń
(`stats_events`): ile osób się zarejestrowało, kto ile ośrodków obserwuje, ile terminów złapano i o
której godzinie. **Nie zapisuje** PKK, PESEL ani danych logowania. Odczyt tych kolekcji ma tylko Twoje
konto — w `firestore.rules` wpisz swój UID w miejsce `PASTE-OWNER-UID-HERE` (konsola Firebase →
*Authentication* → wiersz Twojego konta → *User UID*), potem `firebase deploy --only firestore:rules`.

Podgląd danych: `docs/admin/index.html` — otwórz w przeglądarce (lub opublikuj na GitHub Pages jako
stronę prywatną), wklej dane Firebase (apiKey, projectId, appId z *Ustawienia projektu → aplikacja Web*)
i zaloguj się kontem właściciela. Panel pokazuje liczbę użytkowników, podział na platformy, histogram
obserwowanych ośrodków, rozkład złapanych terminów wg godziny oraz tabele użytkowników i zdarzeń.
Funkcja jest wyłączona, dopóki nie skonfigurujesz Firebase.

## Publikacja w Google Play

1. [Play Console](https://play.google.com/console) → **Utwórz aplikację** „PrawkoRadar”, język polski,
   aplikacja, bezpłatna (z zakupami w aplikacji).
2. Włącz **Podpisywanie aplikacji przez Google Play** i wgraj `PrawkoRadar-play.aab` (artefakt
   `PrawkoRadar-google-play-aab`) najpierw na ścieżkę **testów wewnętrznych**. Nazwa pakietu
   `io.github.lojteek.prawkoradar` jest ustalona na zawsze po pierwszym wgraniu — zmień ją w
   `app/build.gradle.kts` wcześniej, jeśli chcesz inną.
3. **Karta sklepu** — grafiki z `docs/brand/`: ikona `play-icon-512.png`, grafika promocyjna
   `play-feature-graphic.png` (1024×500), zrzuty z `docs/screenshots/android-*.png`.
4. **Treść aplikacji**:
   - *Polityka prywatności* — wymagany adres URL (np. strona GitHub Pages z opisem z sekcji „Prywatność”).
   - *Bezpieczeństwo danych* — zbierany jest adres e-mail i identyfikator użytkownika (konto,
     Firebase) oraz historia zakupów (RevenueCat); dane logowania gov.pl są szyfrowane na urządzeniu
     i wysyłane tylko do gov.pl / info-kierowca.pl. Zaznacz, że konto można usunąć w aplikacji.
   - *Usługi na pierwszym planie* — zadeklaruj typ **specialUse** z opisem: cykliczne sprawdzanie
     wybranych przez użytkownika terminów egzaminu i powiadomienie o wcześniejszym terminie; Google prosi
     o krótkie nagranie ekranu.
   - *Alarmy* — `SCHEDULE_EXACT_ALARM` służy do punktualnych sprawdzeń, użytkownik włącza je sam.
   - *Dostęp do aplikacji* — recenzent nie zaloguje się Profilem Zaufanym: opisz tryb demonstracyjny
     (ekran logowania → „Zobacz przykład bez konta”) i podaj testowe konto PrawkoRadar i dołącz nagranie.
   - W opisie wyraźnie zaznacz, że aplikacja **nie jest powiązana** z administracją rządową ani WORD
     (zasady Google dotyczące aplikacji z informacjami rządowymi).
5. Po testach wewnętrznych: konto osobiste w Play Console wymaga **testów zamkniętych z min. 12
   testerami przez 14 dni** przed publikacją produkcyjną.

## Logo i grafiki

`docs/brand/` (generowane skryptem `docs/brand/logo.py`; zmiana kolorów lub kształtu → uruchom ponownie):

| Plik | Do czego |
| --- | --- |
| `logo.svg`, `logo.png`, `logo-white.svg/png` | logo z nazwą (jasne / ciemne tło) |
| `logo-mark.svg`, `logo-mark-512.png` | sam znak |
| `favicon.svg`, `favicon.ico`, `apple-touch-icon.png`, `icon-192.png`, `icon-512.png` | strona www, PWA |
| `og-image.png` (1200×630), `social-banner.png` | podgląd linku w social media, baner |
| `web-hero-background.svg/png` | tło nagłówka strony |
| `play-icon-512.png`, `play-feature-graphic.png` | Sklep Play |
| `app-store-icon-1024.png` | App Store |

Znak: litera **L** z tablicy nauki jazdy, której ramiona są osiami radaru — fale i zielony punkt to
złapany termin.

## iOS

Wersja na iPhone'a (`ios/`, SwiftUI, iOS 16+) ma tę samą logikę wyszukiwania, limitów i logowania
(`ios/IKCore`), ale iOS narzuca dwa ograniczenia:

- **Brak dostępu do SMS-ów.** Logowanie Profilem Zaufanym samo przeklikuje login.gov.pl i wpisuje
  login i hasło, a potem ustawia kursor w polu kodu — iOS podpowiada kod z SMS-a nad klawiaturą
  („Z Wiadomości”), wystarczy go dotknąć i zatwierdzić. Nie da się więc logować w pełni bez Ciebie.
- **Brak stałego działania w tle.** Gdy aplikacja jest otwarta, sprawdza co kilka minut. W tle
  korzysta z `BGAppRefreshTask` — iOS sam decyduje, kiedy ją wybudzić (zwykle co kilkanaście minut
  do kilku godzin, częściej, jeśli często z niej korzystasz). 5 minut przed końcem sesji (~1 h)
  przychodzi przypomnienie, żeby zalogować się ponownie.

### Budowanie i wysyłka do App Store

Potrzebny Mac z Xcode 16+ i [XcodeGen](https://github.com/yonaskolb/XcodeGen):

```bash
brew install xcodegen
cd ios
xcodegen generate        # tworzy PrawkoRadar.xcodeproj z project.yml
open PrawkoRadar.xcodeproj
```

1. W Xcode: target **PrawkoRadar → Signing & Capabilities** — wybierz swój zespół (Team). Jeśli
   identyfikator `io.github.lojteek.prawkoradar` jest zajęty, zmień `PRODUCT_BUNDLE_IDENTIFIER` w
   `project.yml` (i `bundleIdPrefix`) i wygeneruj projekt ponownie.
2. W App Store Connect utwórz aplikację z tym samym Bundle ID.
3. **Product → Archive → Distribute App → App Store Connect**. Numer wersji i kompilacji zmieniasz
   w `project.yml` (`MARKETING_VERSION`, `CURRENT_PROJECT_VERSION`).

Gotowe w projekcie: ikona 1024×1024, `PrivacyInfo.xcprivacy` (UserDefaults; e-mail, identyfikator
użytkownika i historia zakupów — tylko do działania aplikacji, bez śledzenia), `ITSAppUsesNonExemptEncryption = NO`, tryb tła „Background fetch”.

Uwagi do weryfikacji w App Review:

- Recenzent nie zaloguje się Profilem Zaufanym ani mObywatelem. W polu *App Review Information*
  opisz, że aplikacja wymaga polskiej tożsamości elektronicznej, i dołącz nagranie ekranu z
  działania (logowanie, ustawienia, powiadomienie o terminie). Bez tego zwykle kończy się
  odrzuceniem z wytycznej 2.1.
- Przygotuj stronę z polityką prywatności (wymagana w App Store Connect): dane logowania w pęku
  kluczy na urządzeniu, sesja i numer PKK wysyłane wyłącznie do info-kierowca.pl, konto w Firebase,
  zakupy w RevenueCat, statystyki użycia w Firestore, usuwanie konta w aplikacji.
- W sekcji *App Privacy* zaznacz: *Contact Info → Email Address*, *Identifiers → User ID*,
  *Purchases → Purchase History* — powiązane z użytkownikiem, cel „App Functionality”, bez śledzenia.
- W *App Review Information* podaj testowe konto PrawkoRadar (e-mail i hasło) z wykupionym dostępem
  albo opisz tryb demonstracyjny („Zobacz przykład bez konta”).
- Zakup `prawkoradar_14_dni` (Non-Renewing Subscription) wyślij do weryfikacji razem z pierwszą
  wersją aplikacji.

CI (`.github/workflows/ios.yml`) przy każdej zmianie w `ios/` uruchamia testy `IKCore` i kompiluje
aplikację na symulator (bez podpisu), a wygenerowany projekt Xcode udostępnia jako artefakt.

## Licencja

MIT — zobacz [LICENSE](LICENSE). Dane ośrodków WORD i kategorii oraz logika logowania pochodzą
z [info-kierowca-notifier](https://github.com/FilipNowakowicz/info-kierowca-notifier) (MIT).

## Strona i statystyki publiczne

Strona w `docs/` działa bez bundlera. Uruchom `python -m http.server 3000 --directory docs`.
`python -B scripts/word_pages.py` generuje katalog i strony poszczególnych WORD-ów oraz
`docs/map/centers.js` dla strony, panelu i aplikacji Android. Po zmianie katalogu skopiuj
`app/src/main/assets/word_centers.json` do `ios/PrawkoRadar/Resources/` i ponów generowanie.
Przed publikacją podmień adresy wyszukiwania sklepów w `docs/index.html` na zweryfikowane
linki do produktu i ponownie wygeneruj strony.

### Dane z Firestore

- Testy uruchom poleceniem `python -B -m unittest discover -s scripts`.
- W środowisku z Google Application Default Credentials i dostępem do odczytu Firestore
  zainstaluj `python -m pip install google-cloud-firestore==2.21.0` i wykonaj
  `python scripts/public_stats.py`. Bez danych użyj `--empty`. W repozytorium pozostaw
  pusty `docs/stats.js`. Na stronie nie ma syntetycznych wyników.
- Skrypt odczytuje zdarzenia z bieżącego dnia i 29 poprzednich dni w Polsce
  (płatne odczyty dokumentów). Pobiera tylko `type`, `wordId`, `ts`, `gain`, `waitSeconds`.
  Liczymy każde `caught` z rozpoznanym ośrodkiem. Wielu użytkowników może wykryć tę samą
  ofertę. Średnia liczba dni przyspieszenia uwzględnia wyłącznie wykrycia z datą porównania.
  Czas do pierwszego zleconego powiadomienia mierzymy od uruchomienia monitoringu na urządzeniu
  do pierwszego własnego alertu. Sesje bez takiego zdarzenia nie wchodzą do średniej.
  Dane zależą od aktywności, wersji aplikacji i zegara urządzenia. Nie wskazują liczby
  rezerwacji ani momentu zwolnienia miejsca. Strona pokazuje datę ostatniej aktualizacji.

### Przed wydaniem wersji mobilnej

- Bezpłatny tydzień liczymy od utworzenia konta w Firebase Auth. Po reinstalacji i zmianie
  platformy pozostaje ten sam początek. Starsze konta po upływie tygodnia nie dostają drugiej
  próby. Każdy zakup dawnego produktu `prawkoradar_30_dni` nadal daje 30 dni. Nowe pakiety
  można kupować jednorazowo po 14 dni. Bez kluczy RevenueCat aplikacja działa w trybie testowym.
- W Apple Developer skonfiguruj grupę `group.io.github.lojteek.prawkoradar` dla aplikacji i
  rozszerzenia `io.github.lojteek.prawkoradar.widget`. Odśwież profile podpisu i uruchom
  `xcodegen generate` w katalogu iOS. Widżet odczytuje tylko ostatni stan i czas sprawdzenia.
- Pozycje na mapie są orientacyjne, oparte o miejscowości z GeoNames (CC BY 4.0,
  https://download.geonames.org/export/dump/PL.zip), z korektami nazw oraz punktami dla okolic
  dwóch warszawskich oddziałów. Ośrodki w tym samym mieście mogą mieć ten sam punkt.
  Zarys Polski pochodzi z Natural Earth przez johan/world.geo.json. Leaflet jest dołączony
  lokalnie. Odległość mierzymy w linii prostej. Lokalizacja użytkownika nie trafia do Firebase.

### Sprzedaż i panel właściciela

- W `firestore.rules` skonfiguruj UID właściciela. W projekcie Firebase z obsługą Functions
  ustaw sekret `firebase functions:secrets:set REVENUECAT_WEBHOOK_AUTH` (pełna wartość nagłówka
  Authorization, np. Bearer i losowy sekret). Nie wpisuj sekretu do strony ani do Git.
- W `functions/` uruchom `npm ci` oraz `npm test`. Z katalogu głównego wdroż reguły i funkcję
  przez `firebase deploy --only firestore:rules,functions:revenueCatSales`. Skonfiguruj
  w RevenueCat adres HTTPS zwrócony przez Firebase i identyczny nagłówek Authorization.
- Panel `/admin/` sumuje produkcyjne zdarzenia NON_RENEWING_PURCHASE i CANCELLATION od
  podłączenia webhooka, osobno dla każdej waluty. Ponowienie tego samego zdarzenia nie
  zwiększa sumy. Konwersja to udział profili z zakupem wśród raportujących kont według UID.
  Panel pokazuje ostatni zgłoszony stan, a nie aktualną obecność w czasie rzeczywistym.

### Opcjonalna publikacja przez GitHub Pages

Workflow `website.yml` jest domyślnie wyłączony. Aby go użyć, ustaw źródło Pages na GitHub
Actions i skonfiguruj Google Workload Identity Federation dla tego repozytorium i gałęzi
`main` z kontem usługi mającym tylko odczyt Firestore. W zmiennych GitHub Actions ustaw
`RADAR_PROJECT_ID`, `RADAR_IDENTITY_PROVIDER` (pełna nazwa dostawcy) i `RADAR_READER`
(e-mail konta usługi). Po sprawdzeniu zawartości katalogu `docs/`, w tym istniejącego panelu
admina i polityki prywatności, ustaw `PUBLISH_RADAR_STATS=true`. Uruchom workflow ręcznie
z `main` lub poczekaj do 03:17 UTC. Publikuje cały katalog `docs/` z aktualnym zestawieniem
bez zapisywania danych produkcyjnych w historii Git. Jeśli odczyt się nie powiedzie,
poprzednia publikacja pozostaje dostępna.
