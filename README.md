# Terminy WORD — powiadomienia o wcześniejszych terminach egzaminu (Android)

Aplikacja na telefon z Androidem, która w tle sprawdza na [info-kierowca.pl](https://info-kierowca.pl)
wolne terminy egzaminu na prawo jazdy w wybranych ośrodkach WORD i powiadamia Cię, gdy pojawi się
termin **wcześniejszy** niż ten, na który już jesteś zapisany.

Wersja mobilna projektu [info-kierowca-notifier](https://github.com/FilipNowakowicz/info-kierowca-notifier)
(licencja MIT): ta sama logika wyszukiwania, limitów i logowania, przeniesiona z komputera na telefon.

## Co potrafi

- **Logowanie raz** — przez login.gov.pl (Profil Zaufany lub mObywatel) we wbudowanej przeglądarce.
- **Automatyczne ponowne logowanie** — sesja info-kierowca.pl wygasa po ok. godzinie. Z zapisanym
  loginem Profilu Zaufanego aplikacja loguje się sama w tle i **odczytuje kod z SMS-a, który przychodzi
  na ten sam telefon** (wersja na komputer potrzebowała do tego parowania Google Messages Web).
- **Sprawdzanie w tle** co 7 minut (do ustawienia), z zachowaniem limitu serwisu (~10 wyszukiwań/h) —
  aplikacja sama czeka zamiast przekraczać limit.
- **Powiadomienie** z dźwiękiem i wibracją, gdy pojawi się wcześniejszy termin. Dotknięcie otwiera stronę
  rezerwacji już zalogowaną.
- Wyszukiwanie w 1 ośrodku lub w kilku naraz (do 5), filtr godzin, rodzaj egzaminu (teoria/praktyka),
  najwcześniejsza akceptowalna data.
- Numer PKK i kategoria pobierane automatycznie z konta po pierwszym zalogowaniu.

Sprawdzanie tylko **czyta** dostępność terminów — aplikacja niczego sama nie rezerwuje.
Rezerwację robisz Ty, jednym dotknięciem z powiadomienia.

## Instalacja

1. Wejdź w zakładkę **Actions** → ostatni udany „Build APK” → pobierz artefakt
   `info-kierowca-mobile-apk` (albo plik `.apk` z zakładki **Releases**, jeśli jest).
2. Otwórz plik `.apk` na telefonie i zezwól na instalację z tego źródła.
3. Uruchom aplikację **Terminy WORD**.

Wymagany Android 8.0 lub nowszy.

## Pierwsze uruchomienie

1. **Zaloguj się** — przycisk „Zaloguj się” otwiera login.gov.pl. Po zalogowaniu okno zamyka się samo.
2. **Ustawienia** — sprawdź numer PKK i kategorię (zwykle uzupełnione z konta), wybierz ośrodki WORD,
   rodzaj egzaminu i datę egzaminu, na który już jesteś zapisany.
3. (Zalecane) **Automatyczne logowanie** — w ustawieniach wpisz login i hasło Profilu Zaufanego
   i zezwól na odbiór SMS.
4. Na ekranie głównym naciśnij **Start**. W sekcji „Do zrobienia” aplikacja pokaże, jakich zgód
   jeszcze brakuje — warto dać wszystkie:
   - powiadomienia,
   - **wyłączenie optymalizacji baterii** dla aplikacji (bez tego system może wstrzymywać sprawdzanie),
   - „Alarmy i przypomnienia” (punktualne sprawdzanie),
   - odbiór SMS (do automatycznego logowania).

### Android 13+ i zgoda na SMS

Aplikacje instalowane spoza Sklepu Play mają zablokowane „ustawienia z ograniczeniami” (m.in. SMS).
Jeśli przy zgodzie na SMS pojawi się komunikat o ograniczeniu: **Ustawienia telefonu → Aplikacje →
Terminy WORD → ⋮ (w prawym górnym rogu) → Zezwól na ustawienia z ograniczeniami**, a potem nadaj zgodę
na SMS jeszcze raz.

Na telefonach Xiaomi/Huawei/Samsung warto też włączyć „Autostart” i wyłączyć „usypianie”
aplikacji w ustawieniach baterii producenta.

## Jak to działa

- Logowanie odbywa się w WebView — aplikacja i wbudowana przeglądarka **dzielą te same ciasteczka**,
  więc sesja z logowania jest używana do wyszukiwania, a odświeżenia tokenu wykonywane przez aplikację
  utrzymują zalogowaną także przeglądarkę (dlatego „Rezerwacja” otwiera się od razu zalogowana).
- Co cykl aplikacja odświeża token (`/bknd/auth/api/v1/jwt/refresh`), a potem wywołuje to samo
  wyszukiwanie, którego używa strona rezerwacji (`MultipleCentersExams` lub `OneCenterExam`).
- Sesja ma twardy limit ok. 1 h niezależnie od odświeżania. Z Profilem Zaufanym aplikacja loguje się
  ponownie 5 minut przed końcem: w niewidocznym WebView przeklikuje login.gov.pl → Profil Zaufany,
  wpisuje dane, czeka na SMS z 8-cyfrowym kodem i go zatwierdza. Po nieudanych próbach czeka coraz
  dłużej (1, 2, 5, 15 min), a po 4 porażkach z rzędu albo błędnym haśle przestaje i wysyła
  powiadomienie — dotknięcie otwiera to samo logowanie na ekranie, zwykle kończy się samo.
- Z mObywatelem (bez Profilu Zaufanego) po wygaśnięciu sesji dostaniesz powiadomienie z prośbą o
  ponowne zalogowanie.
- Sprawdzanie budzi telefon alarmem (działa też w trybie Doze); między sprawdzeniami telefon śpi.

### Prywatność

- Hasło Profilu Zaufanego jest szyfrowane kluczem z Android Keystore i nigdzie nie jest wysyłane
  poza formularz logowania gov.pl.
- Z SMS-ów aplikacja wyciąga tylko 8-cyfrowy kod Profilu Zaufanego i trzyma go wyłącznie w pamięci;
  innych wiadomości nie zapisuje.
- Numer PKK i ciasteczka sesji trafiają wyłącznie do info-kierowca.pl. Z profilu PKK zapisywany jest
  tylko numer i kategoria (bez PESEL-u i danych osobowych).

> Aplikacja korzysta z nieudokumentowanego API info-kierowca.pl, które może się w każdej chwili
> zmienić lub zostać zablokowane. Używasz na własne ryzyko i zgodnie z regulaminem serwisu.
> Automatyczne logowanie zależy od wyglądu stron gov.pl — po zmianach na tych stronach może wymagać
> poprawek; zawsze możesz dokończyć logowanie ręcznie.

## Budowanie

```bash
./gradlew :core:test            # testy logiki (bez Android SDK: CORE_ONLY=1 ./gradlew :core:test)
./gradlew :app:assembleRelease  # wymaga Android SDK
```

- `core/` — czysty Kotlin: budowanie zapytań, parsowanie terminów, limity, automat logowania przez
  Profil Zaufany (testowany bez telefonu).
- `app/` — aplikacja Android: usługa w tle, alarmy, powiadomienia, WebView, odbiór SMS, ekrany.

### Stały klucz do podpisywania (żeby aktualizacje instalowały się na starą wersję)

Bez klucza każda kompilacja w GitHub Actions jest podpisana innym, jednorazowym kluczem i przed
instalacją nowej wersji trzeba odinstalować starą. Żeby tego uniknąć, wygeneruj klucz raz:

```bash
keytool -genkeypair -v -keystore release.jks -alias ikmobile -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks
```

i dodaj w repozytorium (**Settings → Secrets and variables → Actions**) sekrety:
`SIGNING_KEYSTORE_BASE64` (wynik `base64`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (`ikmobile`),
`SIGNING_KEY_PASSWORD`. Plik `release.jks` trzymaj u siebie — nie wrzucaj go do repozytorium.

Wydanie z plikiem `.apk` w zakładce Releases powstaje po wypchnięciu tagu, np. `git tag v0.1.0 && git push --tags`.

## Licencja

MIT — zobacz [LICENSE](LICENSE). Dane ośrodków WORD i kategorii oraz logika logowania pochodzą
z [info-kierowca-notifier](https://github.com/FilipNowakowicz/info-kierowca-notifier) (MIT).
