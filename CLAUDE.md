# Code Snippets Manager – backend

REST API: Java 21, Spring Boot 4, PostgreSQL, Flyway. Konfiguracja logowania Google i wdrożenie (Render + Neon): `README.md`.

Pliki `CLAUDE.md` są po polsku; kod, komentarze, komunikaty API, README i commity po angielsku.

## Komendy
Wymagania: JDK 21 i działający Docker (także do testów).

Uruchomienie z tego katalogu (inaczej `compose.yaml` nie zostanie znaleziony):

```powershell
$env:GOOGLE_CLIENT_ID = "<client-id>.apps.googleusercontent.com"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

```bash
GOOGLE_CLIENT_ID=<client-id>.apps.googleusercontent.com ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

- API: http://localhost:8090 (inny port: zmienna `PORT`), Swagger UI: `/swagger-ui/index.html` (tylko profil `dev`).
- Bez `GOOGLE_CLIENT_ID` aplikacja nie wystartuje.
- Baza z profilu `dev` działa dalej po zatrzymaniu aplikacji. `docker compose down -v` usuwa ją razem z danymi.
- Każdy nowy użytkownik, także na produkcji, dostaje przy pierwszym zalogowaniu przykładowe snippety z tagiem `Example` (`SampleDataSeeder`, `src/main/resources/samples/sample-snippets.json`). Wyłącza to `app.sample-snippets.enabled=false`; tak jest w testach.

Testy (w PowerShell `.\mvnw.cmd` zamiast `./mvnw`):

```bash
./mvnw verify                                                     # wszystkie testy i jar, jak w CI
./mvnw test "-Dtest=TagControllerTests"                           # jedna klasa
./mvnw test "-Dtest=TagControllerTests#createRejectsBlankName"    # jeden test
```

- Przed zakończeniem zadania uruchom `verify`; to samo sprawdza CI.
- Po usunięciu lub zmianie nazwy pliku w `src/*/resources` użyj `clean verify`: stara kopia zostaje w `target/` i nadal wpływa na testy. Najpierw zatrzymaj lokalne API, bo działa z `target/classes`.

## Architektura
Pakiet `com.snippets.manager.snippetsmanager`:
- `controllers` – cienkie: walidacja (`@Valid`), statusy HTTP, wywołanie serwisu. Wyjątek: `TagController` korzysta wprost z repozytorium; nie powielaj tego w nowych kontrolerach.
- `services` – logika i transakcje: `@Transactional` na klasie, `readOnly = true` na odczytach.
- `repositories` – interfejsy `CrudRepository`.
- `models` – encje JPA; nie zwracaj ich z API.
- `dto` – rekordy `*Request` i `*Response`; ograniczenia walidacji z własnym komunikatem.
- `mappers` – statyczne metody mapujące encje i DTO.
- `security` – uwierzytelnianie i CORS.
- `config` – konfiguracja MVC i przykładowe snippety dla nowych użytkowników.
- `exception` – wyjątki domenowe i obsługa błędów.

Zasady:
- Wstrzykiwanie przez konstruktor i pola `final`, bez `@Autowired` poza testami.
- Lombok tylko jako `@Getter` i `@Setter` w encjach. `equals` i `hashCode` encji opierają się na id, według wzorca z istniejących klas.
- Id i daty nadaje serwer; nie ma ich w `*Request`. Pola opcjonalne w `*Request` są typu obiektowego (`Boolean`, nie `boolean`), bo Jackson 3 odrzuca brakujące wartości typów prostych.
- Daty to `Instant`, przycięte do mikrosekund w `@PrePersist`.
- Relacje są `LAZY`, a `open-in-view` wyłączone: potrzebne relacje pobieraj w transakcji lub przez `@EntityGraph`.

## Bezpieczeństwo i własność danych
- Kontroler dostaje użytkownika przez parametr `@CurrentUser AppUser user`.
- Każde zapytanie o snippety i tagi ograniczaj do właściciela (`...OwnerId...`). Nie używaj samego `findById`.
- Cudzy zasób zwraca 404, a nie 403, żeby nie ujawniać, że istnieje.
- API jest bezstanowe; każdy endpoint poza Swaggerem i `/error` wymaga tokenu.

## Błędy
- Błędy z kontrolerów to `ProblemDetail` (RFC 9457) z `RestExceptionHandler`. Nie obejmuje on odpowiedzi Spring Security (401 z pustym body, 403 przy odrzuconym CORS) ani nieoczekiwanych wyjątków (500). Nowy wyjątek domenowy dodaj do `exception` i obsłuż w tej klasie.
- Komunikaty trafiają do użytkownika, więc nie umieszczaj w nich szczegółów technicznych.

## Baza danych
- Schematem zarządza Flyway (`src/main/resources/db/migration`), Hibernate go tylko sprawdza (`ddl-auto=validate`).
- Zmiana encji wymaga nowej migracji `V<kolejny numer>__opis.sql`. Istniejących migracji nie edytuj.
- SQL małymi literami, nazwy snake_case, prefiksy `uk_` (unikalność) i `ix_` (indeksy).

## Konfiguracja
- `application.properties` zawiera bezpieczne ustawienia produkcyjne; narzędzia deweloperskie włączaj tylko w `application-dev.properties`.
- Sekrety i dane połączenia pochodzą ze zmiennych środowiskowych; nie wpisuj ich do plików.

## Testy
- Endpointy testuj przez MockMvc na prawdziwym PostgreSQL z Testcontainers, nie na H2 ani mockach repozytoriów. Zestaw adnotacji skopiuj z `TagControllerTests`.
- Logowanie symuluj przez `TestUsers` (`.with(alice())`, `.with(bob())`).
- Dla nowych endpointów sprawdź też brak tokenu (401) i dostęp do danych innego użytkownika.
- Klasy testów mają sufiks `Tests`, a nazwy metod opisują zachowanie.
