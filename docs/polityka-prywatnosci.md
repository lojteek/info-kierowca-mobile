# Polityka prywatności aplikacji PrawkoRadar

**Data wejścia w życie:** [DATA]
**Ostatnia aktualizacja:** [DATA]

PrawkoRadar to aplikacja mobilna (Android oraz iOS), która monitoruje stronę
info-kierowca.pl i powiadamia Cię, gdy pojawi się termin egzaminu na prawo jazdy
wcześniejszy niż Twój obecny. Ten dokument opisuje, jakie dane aplikacja
przetwarza, w jakim celu i na jakiej podstawie prawnej.

> **Do uzupełnienia przed publikacją.** Pola w nawiasach kwadratowych — `[DATA]`,
> `[ADMINISTRATOR]`, `[ADRES]`, `[E-MAIL KONTAKTOWY]` — wypełnij własnymi danymi.
> Dopóki aplikacja nie ma skonfigurowanego konta (Firebase) ani płatności
> (RevenueCat), sekcje 3, 5 i 7 opisują funkcje, które są wyłączone, i wtedy Cię
> nie dotyczą.

## 1. Administrator danych

Administratorem danych osobowych jest **[ADMINISTRATOR]**, [ADRES].
Kontakt w sprawach danych osobowych: **[E-MAIL KONTAKTOWY]**.

## 2. Zasada ogólna: dane zostają na Twoim telefonie

Rdzeń aplikacji działa na Twoim urządzeniu. Dane potrzebne do monitorowania —
login i hasło do Profilu Zaufanego, numer PKK, lista obserwowanych ośrodków
(WORD), zakres dat i godzin, znalezione terminy, dziennik zdarzeń — są
przechowywane **lokalnie na telefonie** i nie są wysyłane na nasze serwery.

Dane logowania do Profilu Zaufanego są szyfrowane:

- **Android** — algorytmem AES w trybie GCM, kluczem, który nigdy nie opuszcza
  sprzętowego magazynu kluczy systemu (Android Keystore).
- **iOS** — w Pęku kluczy (Keychain) tego urządzenia, bez synchronizacji z
  iCloud (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).

Używamy ich wyłącznie po to, aby zalogować Cię na info-kierowca.pl w Twoim
imieniu. Nie przekazujemy ich nikomu.

## 3. Konto PrawkoRadar (funkcja opcjonalna)

Jeśli aplikacja ma włączone konta, możesz założyć konto przez e-mail i hasło,
przez Google albo przez Apple. Wtedy przetwarzamy:

- adres e-mail (lub identyfikator konta Google / Apple — przy logowaniu przez
  Apple może to być adres przekazywany dalej przez Apple);
- techniczny identyfikator użytkownika nadany przez usługę uwierzytelniania.

Konta obsługuje **Firebase Authentication** (Google). Cel: rozpoznanie Cię na
różnych urządzeniach i powiązanie z wykupionym dostępem. Podstawa prawna:
art. 6 ust. 1 lit. b RODO (wykonanie umowy — udostępnienie funkcji konta).

## 4. Logowanie do info-kierowca.pl i Profil Zaufany

Aby sprawdzać terminy, aplikacja loguje się na Twoje konto info-kierowca.pl
przez Profil Zaufany (login.gov.pl). Dane logowania obsługujemy tak, jak opisano
w sekcji 2 — przechowywane lokalnie, zaszyfrowane, wysyłane wyłącznie do
operatora logowania, nie do nas.

Na Androidzie w wersji spoza Google Play (plik APK) aplikacja może — za Twoją
zgodą — odczytać z przychodzącego SMS-a jednorazowy kod logowania Profilu
Zaufanego. Czytany jest tylko ten kod; treść SMS-a nie jest nigdzie zapisywana
ani wysyłana. Wersja z Google Play nie odczytuje SMS-ów — kod podajesz ręcznie.

**Numer PKK** przechowujemy wyłącznie na urządzeniu i wysyłamy tylko do
info-kierowca.pl w zapytaniu o terminy, dokładnie tak jak robi to formularz na
ich stronie. Nie trafia on do wspólnej puli (sekcja 5) ani na nasze serwery.

## 5. Wspólna pula obserwacji terminów (funkcja opcjonalna)

Aby szybciej wykrywać wolne terminy, aplikacja może dzielić się z innymi
użytkownikami **samymi faktami o terminach**. Do wspólnej puli trafiają tylko:

- ośrodek egzaminowania (WORD),
- kategoria prawa jazdy,
- rodzaj egzaminu (teoria / praktyka),
- data i godzina terminu,
- liczba wolnych miejsc,
- moment ostatniego odczytu.

**Do puli nie trafiają** żadne dane pozwalające Cię zidentyfikować: ani sesja,
ani ciasteczka, ani numer PKK, ani PESEL, ani to, kto dany termin zarezerwuje.
Udostępniana informacja dotyczy **terminu w ośrodku, a nie osoby.**

Dzięki temu, gdy wielu użytkowników obserwuje ten sam ośrodek, każdy dowiaduje
się o nowym terminie szybciej, mimo że jego własna aplikacja odpytuje
info-kierowca.pl tylko w dozwolonym tempie. Pula **nie zwiększa** obciążenia
info-kierowca.pl — każde urządzenie nadal łączy się tylko z własnego konta i w
granicach limitu tej strony.

Wspólną pulę obsługuje **Cloud Firestore** (Google Firebase). Podstawa prawna:
art. 6 ust. 1 lit. f RODO (uzasadniony interes — umożliwienie użytkownikom
szybszego znajdowania wolnych terminów). Ponieważ udostępniane dane nie są
danymi osobowymi, funkcja ta nie ujawnia innym Twojej tożsamości.

## 6. Płatności (funkcja opcjonalna)

Przez 7 dni od utworzenia konta monitoring jest bezpłatny. Potem można jednorazowo kupić 14 dni za 9,99 zł, bez automatycznego odnawiania. Płatność
realizują **Google Play** albo **App Store** — to one przetwarzają dane
płatnicze; my nie otrzymujemy numeru karty ani danych do faktury. Do
potwierdzania zakupów używamy usługi **RevenueCat**, która otrzymuje
anonimowy identyfikator zakupu i techniczny identyfikator urządzenia lub konta.
Podstawa prawna: art. 6 ust. 1 lit. b RODO (wykonanie umowy).

## 6a. Statystyki użytkowania (gdy konta są włączone)

Gdy działają konta, przetwarzamy niewielki zestaw danych o korzystaniu z aplikacji,
aby wiedzieć, jak jest używana i rozwijać ją:

- identyfikator i adres e-mail konta, platforma (Android/iOS), wersja aplikacji;
- które ośrodki WORD obserwujesz (ich identyfikatory) i ile ich jest, kategoria i
  rodzaj egzaminu, czy monitoring jest włączony;
- liczba złapanych terminów oraz zdarzenia typu: rejestracja, włączenie/wyłączenie
  monitoringu, złapany termin — wraz z czasem ich wystąpienia.

**Nie zapisujemy** tu numeru PKK, PESEL, loginu ani hasła. Dane trafiają do Cloud
Firestore (Google Firebase) i są dostępne wyłącznie dla administratora aplikacji
(reguły bezpieczeństwa dopuszczają odczyt tylko jego kontu). Podstawa prawna:
art. 6 ust. 1 lit. f RODO (uzasadniony interes — statystyka i rozwój usługi). Masz
prawo sprzeciwu wobec tego przetwarzania (sekcja 9).

Za zgodą użytkownika urządzenie jednorazowo ustala położenie, aby wybrać najbliższe ośrodki. PrawkoRadar nie zapisuje współrzędnych użytkownika ani nie wysyła ich do Firebase. Przybliżone położenia miejscowości pochodzą z GeoNames (CC BY 4.0). Widżet wyświetla ostatni stan radaru, w tym możliwe przyspieszenie egzaminu i czas sprawdzenia.

Do obsługi rozliczeń i zestawień administrator może otrzymywać z RevenueCat identyfikator konta, sklep, produkt, datę, kwotę, walutę oraz informację o zwrocie. Statystyki mogą obejmować ostatni stan sesji, rodzaj błędu, czas do pierwszego alertu i liczbę dni przyspieszenia egzaminu.

Na stronie PrawkoRadar możemy publikować zbiorcze liczby wykryć według dnia, godziny i ośrodka oraz średnie przyspieszenie i czas do pierwszego powiadomienia. Zestawienia nie zawierają adresów e-mail, identyfikatorów kont ani dat egzaminów.

## 7. Odbiorcy danych i przekazywanie poza EOG

Korzystamy z następujących podmiotów przetwarzających:

| Usługa | Rola | Dane |
| --- | --- | --- |
| Google Firebase (Authentication, Cloud Firestore) | konto, wspólna pula, statystyki | e-mail / identyfikator konta; fakty o terminach; statystyki użycia |
| RevenueCat | potwierdzanie zakupów | identyfikator zakupu i urządzenia |
| Google Play / Apple App Store | płatności, dystrybucja | dane płatnicze (u operatora sklepu) |

Część z tych podmiotów może przetwarzać dane poza Europejskim Obszarem
Gospodarczym (m.in. w USA) na podstawie standardowych klauzul umownych
zatwierdzonych przez Komisję Europejską. Dane logowania do info-kierowca.pl i
numer PKK nie są przekazywane żadnemu z tych podmiotów.

## 8. Okres przechowywania

- Przy wylogowaniu lub usunięciu konta usuwamy z telefonu ustawienia, PKK, historię, zapisane dane logowania i sesję WWW.
- Po usunięciu konta usuwamy jego profil i zdarzenia statystyczne z Firestore. Historia rozliczeń jest przechowywana oddzielnie.
- Wpisy we wspólnej puli — usuwane automatycznie, gdy termin staje się
  nieaktualny lub nie jest odświeżany.

## 9. Twoje prawa

Masz prawo do: dostępu do danych, ich sprostowania, usunięcia, ograniczenia
przetwarzania, przenoszenia oraz wniesienia sprzeciwu wobec przetwarzania
opartego na uzasadnionym interesie. Aby skorzystać z tych praw, napisz na
**[E-MAIL KONTAKTOWY]**. Przysługuje Ci też skarga do Prezesa Urzędu Ochrony
Danych Osobowych (ul. Stawki 2, 00-193 Warszawa).

## 10. Decyzje automatyczne i dzieci

Aplikacja nie podejmuje wobec Ciebie zautomatyzowanych decyzji wywołujących
skutki prawne i nie profiluje Cię. Aplikacja nie jest kierowana do dzieci i nie
zbiera świadomie danych osób poniżej 16. roku życia.

## 11. Zmiany polityki

O istotnych zmianach tej polityki poinformujemy w aplikacji lub pod tym samym
adresem. Dalsze korzystanie z aplikacji po zmianie oznacza zapoznanie się z
nową treścią.
