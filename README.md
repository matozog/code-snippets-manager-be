# Code Snippets Manager – backend

REST API for the [Snippets Manager](https://matozog.github.io/code-snippets-manager-fe/) application.
Spring Boot 4, Java 21, PostgreSQL with Flyway migrations.

Users sign in with Google: every request carries the user's Google ID token as a Bearer token, the API verifies it
(signature, issuer, expiry and the OAuth client id) and every user sees only their own snippets and tags.

## Running locally

Requirements: JDK 21, Docker and the Google OAuth client id (see below).

```bash
GOOGLE_CLIENT_ID=<client-id>.apps.googleusercontent.com ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile starts PostgreSQL from `compose.yaml` automatically (exposed on `localhost:55432`,
database/user/password: `snippets`), enables Swagger UI at http://localhost:8090/swagger-ui/index.html
and allows requests from the frontend dev server (`http://localhost:3000`).
In IntelliJ set *Active profiles* to `dev`, *Working directory* to this folder (`code-snippets-manager-be`, otherwise
`compose.yaml` is not found) and the `GOOGLE_CLIENT_ID` environment variable in the run configuration.
Without `GOOGLE_CLIENT_ID` the application does not start.

To remove the local database: `docker compose down -v`.

## Sample snippets

On the first sign-in every new user gets sample snippets tagged `Example`, locally and in production
(`src/main/resources/samples/sample-snippets.json`). They are created only once, so deleted samples do not come back.
Set `app.sample-snippets.enabled=false` in `application.properties` to turn this off.

## Tests

```bash
./mvnw verify
```

Tests run against PostgreSQL started with Testcontainers, so Docker has to be running.
Authentication is simulated in tests (`TestUsers`), no Google account is needed.

## Google sign-in setup

1. In [Google Cloud Console](https://console.cloud.google.com/apis/credentials) create an *OAuth client ID*
   of type *Web application*.
2. Add `http://localhost:3000` and `https://matozog.github.io` to *Authorized JavaScript origins*.
3. Pass the client id to the API in the `GOOGLE_CLIENT_ID` environment variable and set the same value as
   `VITE_GOOGLE_CLIENT_ID` in the frontend. There is no client secret in this setup.

## Database schema

The schema is managed by Flyway migrations in `src/main/resources/db/migration`; Hibernate only validates it
(`ddl-auto=validate`). Every schema change needs a new migration file (`V2__description.sql`, ...).

## Deployment (Render + Neon)

The service runs on Render from the `Dockerfile`; the database is a free PostgreSQL on [Neon](https://neon.com).
Environment variables to set on Render:

| Variable      | Example                                                                   |
| ------------- | ------------------------------------------------------------------------- |
| `DB_URL`      | `jdbc:postgresql://ep-example-123456.eu-central-1.aws.neon.tech/neondb?sslmode=require` |
| `DB_USER`     | `neondb_owner`                                                            |
| `DB_PASSWORD` | password from the Neon console                                            |
| `GOOGLE_CLIENT_ID` | `1234567890-abc.apps.googleusercontent.com`                          |

Neon shows a `postgresql://user:password@host/db?sslmode=require` connection string – for `DB_URL` use
`jdbc:postgresql://host/db?sslmode=require` and pass the user and password separately.
`PORT` is provided by Render automatically. Migrations are applied on application start.

### Releasing

1. Open a pull request from `develop` to `master` and wait for CI (`.github/workflows/ci.yml`): it runs the tests and
   checks that the Docker image builds. CI does not deploy anything.
2. Merge it. Render deploys the service from `master`.
3. [Verify the deployment](#verifying-a-deployment).

When Render deploys is set in its dashboard (*Settings* → *Auto-Deploy*), not in this repository. It should be
*After CI Checks Pass*; with *On Commit* Render does not wait for the tests.

### Release order

The API and the [frontend](https://github.com/matozog/code-snippets-manager-fe) are deployed independently, so for a
while the new version of one works with the old version of the other. When a change affects both:

1. Release the API first, in a form that still works with the current frontend.
2. Release the frontend.
3. Remove the old fields or endpoints in a later API release.

### Verifying a deployment

1. The deploy of the merged commit is *Live* in the Render dashboard and the logs show no migration errors.
2. A request without a token is rejected with `401`, which means that the application is up:

   ```bash
   curl -i https://code-snippets-manager-service.onrender.com/api/tag
   ```

3. Signing in to the [application](https://matozog.github.io/code-snippets-manager-fe/) works and the snippets load.

The free Render instance is suspended after 15 minutes without traffic. The next request wakes it up, which can take
over two minutes, so a timeout of the first request does not mean that the deployment failed.

### Rolling back

- Fastest: *Rollback* next to a previous deploy in the Render dashboard. It turns off automatic deploys, so turn them
  on again after the fix.
- Permanent: revert the change on `master` through a pull request.

Neither of them reverts the database. Do not delete or edit a migration that has already been applied; fix the schema
with a new one. To keep a rollback possible, write migrations that the previous version can work with, e.g. drop a
column only in a release after the one that stopped using it.
