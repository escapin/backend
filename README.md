![Escapin — API backend. Épingle tes voyages et partage-les avec tes potes.](assets/banner.png)

# Escapin — API backend

API REST de l'app mobile Escapin (épingler ses voyages sur une carte et les partager avec ses amis) : comptes, connexion e-mail / Google / GitHub, amis, médias et géocodage.

## Sommaire

- [Fonctionnalités](#fonctionnalités)
- [Stack](#stack)
- [Prérequis](#prérequis)
- [Installation et configuration](#installation-et-configuration)
- [Lancement](#lancement)
- [Tests](#tests)
- [Architecture](#architecture)
- [Endpoints](#endpoints)
- [Docker et déploiement](#docker-et-déploiement)
- [En cours de développement](#en-cours-de-développement)
- [Licence](#licence)

## Fonctionnalités

État de la branche `main`.

- **Comptes** : inscription par e-mail et mot de passe (8 à 128 caractères, hashé en Argon2, refusé s'il figure dans une fuite connue : vérification Have I Been Pwned, avec repli hors ligne sur `common-passwords.txt` si le service est injoignable), vérification de disponibilité d'un pseudo, profil de l'utilisateur connecté.
- **Sessions** : access token JWT HS256 (15 min par défaut) + refresh token (15 jours, stocké haché, renouvelé à chaque refresh). Une session par appareil, révocable ; la révocation est vérifiée dans Redis à chaque requête.
- **Connexion Google** : vérification de l'ID token Google (JWKS) ; un compte Google inconnu reçoit `404 registration_required` et doit renvoyer la requête avec `pseudo` et `cguAccepted`.
- **Connexion GitHub** : flow OAuth2 serveur, puis redirection vers l'app (`APP_REDIRECT_URI`) avec un code à usage unique valable 60 s, échangé contre des tokens.
- **Amis** : recherche d'utilisateurs, demandes d'ami (envoi, acceptation, refus), liste d'amis, suppression.
- **Médias** : upload d'images (`avatar`, `banner`, `pin_photo`, `voyage_cover`, 10 Mo max) vers un stockage S3-compatible, réencodage JPEG + miniature, lecture par URL présignée (1 h). Un job supprime toutes les heures les médias orphelins de plus de 24 h.
- **Géocodage** : recherche de lieux via Nominatim (OpenStreetMap), limitée à 1 requête/s pour tout le serveur, avec cache en base (90 jours si résultats, 1 jour si vide).
- **Exploitation** : `/health`, `/ready` (PostgreSQL + Redis), Swagger UI optionnel, rate limiting par route, `X-Request-Id` propagé dans les logs, erreurs au format *problem details* (`type`, `title`, `status`, `detail`, `code`).
- **Pins** : création d'un pin (titre, coordonnées, lieu, date, souvenir, amis présents, photos `pin_photo` déjà uploadées, visibilité `friends` / `private` / `public`), liste de ses pins et des pins de ses amis (sauf `private`).

La table `trip` existe dans le schéma SQL mais aucun endpoint ne l'expose encore.

## Stack

Versions lues dans `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle/` et `docker-compose.dev.yaml`.

| Composant | Version |
|---|---|
| Kotlin (plugin JVM + serialization) | 2.4.20 |
| Ktor (serveur Netty, client CIO/Apache, auth JWT/OAuth, rate limit, Swagger) | 3.6.1 (catalogue `io.ktor:ktor-version-catalog`) ; `ktor-server-call-id` 3.6.2 |
| JDK de compilation (toolchain) | 21 |
| JVM du daemon Gradle | 25 (`gradle/gradle-daemon-jvm.properties`) |
| Gradle (wrapper) | 9.8.2 |
| Exposed (accès SQL, driver R2DBC) | 1.5.0 |
| r2dbc-postgresql / r2dbc-spi | 1.1.3.RELEASE / 1.0.0.RELEASE |
| PostgreSQL + PostGIS (image Docker) | `postgis/postgis:15-3.3` |
| Redis (image Docker) / client Lettuce | `redis:7-alpine` / 7.9.0.RELEASE |
| AWS SDK Kotlin (S3) | 1.9.49 |
| argon2-jvm | 2.12 |
| Thumbnailator | 0.4.20 |
| kotlinx-coroutines-reactive | 1.11.0 |
| Logback | 1.6.8 |

## Prérequis

- **Git**
- **Docker** avec Docker Compose v2 (`docker compose`), pour PostgreSQL + PostGIS et Redis.
- **Un JDK** pour lancer le wrapper Gradle. Le daemon Gradle exige Java 25 et la compilation Java 21 : s'ils ne sont pas installés, Gradle les télécharge (URLs Foojay dans `gradle/gradle-daemon-jvm.properties`, plugin `foojay-resolver-convention`), d'où un accès Internet nécessaire au premier build. Installer directement un JDK 25 évite ce téléchargement.
- Ports libres : **5432** (PostgreSQL), **6379** (Redis), **8080** (API).

## Installation et configuration

### 1. Cloner

```bash
git clone https://github.com/Escapin/backend.git
cd backend
```

### 2. Créer le fichier `.env`

```bash
cp .env.example .env
```

Puis modifier dans `.env` au minimum :

- `NOMINATIM_CONTACT_EMAIL` : une **vraie** adresse de contact. Avec `contact@example.com`, Nominatim répond `403 Forbidden` et `GET /api/v1/geocode` renvoie `503 GEOCODER_UNAVAILABLE`.
- `JWT_SECRET` : une chaîne aléatoire d'au moins 32 octets (`openssl rand -base64 64`). En dessous, le serveur refuse de démarrer.

`.env` sert à deux choses : Docker Compose le lit automatiquement (identifiants PostgreSQL), et le shell l'exporte avant de lancer le serveur (étape [Lancement](#lancement)). **Le serveur Ktor ne lit pas `.env` lui-même.**

### Variables d'environnement

Toutes les variables sont référencées dans `src/main/resources/application.yaml`. Ktor résout ce fichier au démarrage : **une variable sans valeur par défaut qui manque bloque le démarrage** (`Required environment variable "…" not found and no default value is present`), même si le code ne s'en sert pas.

| Variable | Rôle | Obligatoire | Défaut (`application.yaml`) / exemple |
|---|---|---|---|
| `PORT` | Port HTTP | non | `8080` |
| `SWAGGER_ENABLED` | Expose Swagger UI sur `/openapi` | non | `false` (`.env.example` : `true`) |
| `DB_URL` | URL R2DBC PostgreSQL (sans identifiants) | non | `r2dbc:postgresql://localhost:5432/escapin` |
| `DB_USER` | Utilisateur PostgreSQL (aussi utilisé par Docker Compose) | non | `postgres` |
| `DB_PASSWORD` | Mot de passe PostgreSQL (aussi utilisé par Docker Compose) | non | `postgres` ⚠️ le défaut de `docker-compose.dev.yaml` est `mySecretPassword` : garder la valeur de `.env` pour que les deux concordent |
| `REDIS_URL` | Redis (révocation des sessions, `/ready`) | non | `redis://localhost:6379` |
| `ENDPOINT_URL_S3` | Endpoint du stockage S3-compatible | **oui** | `https://t3.storage.dev` |
| `ENDPOINT_URL_IAM` | Exigée par `application.yaml`, **lue nulle part dans le code** | **oui** | `https://iam.storage.dev` |
| `REGION` | Région S3 | **oui** | `auto` |
| `S3_BUCKET` | Bucket des médias | non | `escapin-media` |
| `ACCESS_KEY_ID` | Clé d'accès S3 | **oui** | `your_access_key_id` |
| `SECRET_ACCESS_KEY` | Secret S3 | **oui** | `your_secret_access_key` |
| `PRESIGN_TTL_SECONDS` | Déclarée mais **non lue** : la durée des URL présignées est fixée à 1 h dans `MediaService` | non | `900` |
| `NOMINATIM_BASE_URL` | Instance Nominatim | non | `https://nominatim.openstreetmap.org` |
| `NOMINATIM_CONTACT_EMAIL` | Contact envoyé dans le User-Agent (policy Nominatim), doit contenir `@` | **oui** | `toi@domaine.tld` |
| `NOMINATIM_TIMEOUT_MS` | Timeout d'un appel Nominatim | non | `8000` |
| `NOMINATIM_MAX_QUEUE` | Taille max de la file (au-delà : `503 GEOCODER_BUSY`) | non | `10` |
| `NOMINATIM_MAX_WAIT_MS` | Attente max dans la file | non | `10000` |
| `JWT_SECRET` | Secret HMAC des access tokens, ≥ 32 octets ; signe aussi le `state` OAuth GitHub | **oui** | `openssl rand -base64 64` |
| `JWT_ISSUER` | Claim `iss` | non | `https://escapin.app/` |
| `JWT_AUDIENCE` | Claim `aud` | non | `escapin-app` |
| `JWT_REALM` | Realm de l'en-tête `WWW-Authenticate` | non | `Escapin API` |
| `JWT_ACCESS_TOKEN_MINUTES` | Durée de vie de l'access token | non | `15` |
| `GITHUB_CLIENT_ID` | Client ID de l'OAuth App GitHub | **oui** | `your_github_client_id` |
| `GITHUB_CLIENT_SECRET` | Secret de l'OAuth App GitHub | **oui** | `your_github_client_secret` |
| `GITHUB_REDIRECT_URI` | Callback déclaré dans l'OAuth App GitHub | non | `http://localhost:8080/api/v1/auth/github/callback` |
| `APP_REDIRECT_URI` | Deep link de l'app vers lequel le callback redirige | non | `escapin://auth` |
| `GOOGLE_WEB_CLIENT_ID` | Audience attendue des ID tokens Google | non | un client web `…apps.googleusercontent.com` est codé en défaut |

Pour un démarrage local, les valeurs factices de `.env.example` suffisent pour S3 et GitHub (le client S3 est créé sans appel réseau) ; l'upload de médias et la connexion GitHub ne fonctionneront qu'avec de vrais identifiants.

### 3. Démarrer PostgreSQL et Redis

```bash
docker compose -f docker-compose.dev.yaml up -d --wait
```

Le premier démarrage exécute `database/init.sql` (extension PostGIS, types, tables). Il n'y a pas d'outil de migration : ce script ne tourne **que si le volume est vide**. Après une modification du schéma :

```bash
docker compose -f docker-compose.dev.yaml down -v   # supprime les données locales
docker compose -f docker-compose.dev.yaml up -d --wait
```

Les conteneurs portent des noms fixes (`database_dev`, `redis_dev`) : un conteneur existant du même nom (autre clone du repo) empêche leur création.

## Lancement

Exporter les variables de `.env` dans le shell, puis lancer le serveur **depuis ce même shell**.

**macOS / Linux / Git Bash**

```bash
set -a; . ./.env; set +a
./gradlew run
```

**Windows PowerShell**

```powershell
Get-Content .env | Where-Object { $_ -match '^[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object { $n, $v = $_ -split '=', 2; Set-Item "env:$n" $v.Trim('"') }
.\gradlew.bat run
```

Le serveur est prêt quand le log affiche :

```
INFO  Application - Application started in 1.599 seconds.
INFO  Application - Responding at http://127.0.0.1:8080
```

Vérification :

```bash
curl http://localhost:8080/health   # OK
curl -i http://localhost:8080/ready # 200 si PostgreSQL et Redis répondent, 503 sinon
```

Swagger UI (si `SWAGGER_ENABLED=true`) : <http://localhost:8080/openapi>. Il décrit toutes les routes (`src/main/resources/documentation.yaml`), avec leurs schémas et leurs codes d'erreur ; le tableau [Endpoints](#endpoints) en donne le résumé.

Premier appel authentifié :

```bash
curl -X POST http://localhost:8080/api/v1/users -H 'Content-Type: application/json' \
  -d '{"pseudo":"marco_polo","email":"marco@example.com","password":"Correct-Horse-Battery-42","cguAccepted":true}'
# 201 {"id":…,"pseudo":"marco_polo","name":null,"surname":null}

curl -X POST http://localhost:8080/api/v1/sessions -H 'Content-Type: application/json' \
  -d '{"email":"marco@example.com","password":"Correct-Horse-Battery-42","deviceName":"curl"}'
# 201 {"accessToken":"…","refreshToken":"…","expiresIn":…}

curl http://localhost:8080/api/v1/me -H "Authorization: Bearer <accessToken>"
```

Le dossier `postman/` contient deux collections (géocodage ; pins : comptes testeur + ami, création et lecture des pins, avec tests) et un environnement *Escapin – local* (`baseUrl` = `http://localhost:8080`) à importer dans Postman.

## Tests

```bash
./gradlew test
```

Les tests sont dans `src/test/kotlin/`, en miroir des packages de `src/main/kotlin/`. Ils ne demandent ni PostgreSQL, ni Redis, ni variables d'environnement : ils testent la logique pure et les composants sécurité.

| Zone | Ce qui est vérifié |
|---|---|
| `security/` | tokens aléatoires et hash, JWT d'accès (expiré, mauvaise audience ou émetteur, signature falsifiée, `alg: none`, claim `sid` absent), Argon2id, révocation de session |
| `features/auth/google/` | ID token Google : signature, algorithme, audience, expiration, e-mail non vérifié, clé inconnue, panne de Google |
| `features/auth/github/` | code de login à usage unique : une seule utilisation, expiration, entrées invalides |
| `features/users/validators/` | règles d'inscription : pseudo, e-mail, mot de passe, noms, CGU |
| `features/pins/` | règles de création d'un pin : texte, coordonnées, date, visibilité, participants, photos |
| `features/geocoding/` | validation et clé de cache, parsing Nominatim (doublons, labels, distance), file d'attente 1 req/s |
| `features/media/` | formats d'image acceptés, limites de taille, redimensionnement, fond blanc des PNG transparents |
| `database/`, `common/` | détection des erreurs SQL (doublon, connexion), types d'erreur de l'API |

Lancer une partie seulement :

```bash
./gradlew test --tests "security.*"
```

Pas encore couverts : les services qui dépendent d'un repository concret (`RefreshTokenService`, `FriendListService`, `PinService`, `ProfileService`, `GeocodeService`) et les routes HTTP.

## Architecture

Point d'entrée : `io.ktor.server.netty.EngineMain` charge `application.yaml`, qui démarre `Application.module()` (`src/main/kotlin/Application.kt`). Les dépendances sont câblées à la main dans `plugins/Routing.kt` (pas de framework d'injection).

```
src/main/kotlin/
├── Application.kt        # module() : installe les plugins dans l'ordre
├── plugins/              # Ktor : sécurité (JWT + OAuth GitHub), rate limits, status pages,
│                         # sérialisation, call id/logs, Swagger, Redis, stockage, routing
├── features/             # une feature = Routes → Service → Repository
│   ├── auth/             #   sessions (login/refresh/logout), google/, github/, token/
│   ├── users/            #   inscription, pseudo, /me
│   ├── friendList/       #   amis et demandes
│   ├── media/            #   upload, traitement d'image, stockage S3
│   ├── pins/             #   création et lecture des pins
│   └── geocoding/        #   client Nominatim, file d'attente 1 req/s, cache
├── database/             # connexion R2DBC + tables Exposed (miroir de database/init.sql)
├── security/             # JwtService, Argon2, hash des tokens, révocation Redis
├── jobs/                 # nettoyage médias orphelins (1 h) et refresh tokens expirés (6 h)
└── common/               # erreurs (problem details), parsing, version

src/test/kotlin/          # tests, en miroir des packages ci-dessus
```

- **Base** : PostgreSQL + PostGIS via Exposed sur R2DBC (non bloquant). Le schéma de référence est `database/init.sql` ; les objets de `database/tables/` le reflètent mais ne créent rien.
- **Tables** : `users`, `auth_provider`, `media`, `trip`, `pin` (colonne `geom` PostGIS calculée depuis lat/long), `pin_media`, `pin_participant`, `friendship`, `refresh_token`, `geocode_cache`.
- **Redis** : uniquement la liste des sessions révoquées.
- **Authentification** : `Authorization: Bearer <accessToken>`. Le JWT porte `sub` (id utilisateur) et `sid` (id de session) ; un token d'une session révoquée est refusé (`401 invalid_access_token`).
- **Flow GitHub** (côté app) : ouvrir `GET /api/v1/auth/github` dans le navigateur → GitHub → `GET /api/v1/auth/github/callback` → redirection vers `APP_REDIRECT_URI?code=…` (ou `?error=…`) → l'app appelle `POST /api/v1/auth/github/exchange` avec `code` (60 s, usage unique).
- **Rate limiting** (`plugins/RateLimiting.kt`) : limite globale de 100 req/min, plus les limites par route du tableau ci-dessous ; dépassement → `429 rate_limited`.

## Endpoints

Préfixe `/api/v1` sauf pour les quatre premières routes. « JWT » = en-tête `Authorization: Bearer <accessToken>` requis.

| Méthode | Chemin | Auth | Description | Limite |
|---|---|---|---|---|
| GET | `/` | — | Renvoie `Escapin API` | global |
| GET | `/health` | — | Liveness : `OK` | global |
| GET | `/ready` | — | 200 si PostgreSQL et Redis répondent, 503 sinon | global |
| GET | `/openapi` | — | Swagger UI (si `SWAGGER_ENABLED=true`) | global |
| POST | `/api/v1/users` | — | Inscription `{pseudo, email, password, name?, surname?, cguAccepted}` → 201 | 5/min |
| GET | `/api/v1/pseudo-availability?pseudo=` | — | `{pseudo, available}` | 30/min |
| POST | `/api/v1/sessions` | — | Login `{email, password, deviceName?}` → 201 tokens | 5/min |
| POST | `/api/v1/sessions/refresh` | — | `{refreshToken}` → nouveaux tokens | 20/min |
| POST | `/api/v1/sessions/logout` | — | `{refreshToken}` → 204, révoque la session | 20/min |
| DELETE | `/api/v1/sessions/current` | JWT | Révoque la session courante → 204 | global |
| POST | `/api/v1/auth/google` | — | `{idToken, pseudo?, cguAccepted?, deviceName?}` → tokens + utilisateur | 20/min |
| GET | `/api/v1/auth/github` | — | Redirige vers l'autorisation GitHub | 20/min |
| GET | `/api/v1/auth/github/callback` | OAuth GitHub | Redirige vers `APP_REDIRECT_URI?code=…` | 20/min |
| POST | `/api/v1/auth/github/exchange` | — | `{code, deviceName?}` → tokens | 20/min |
| GET | `/api/v1/me` | JWT | Profil de l'utilisateur connecté | global |
| GET | `/api/v1/users/search?query=` | JWT | Recherche d'utilisateurs | 30/min |
| POST | `/api/v1/friend-requests/{friendId}` | JWT | Envoie une demande (201) ; si l'autre en avait envoyé une, l'amitié est acceptée (200) | 20/h |
| GET | `/api/v1/me/friends` | JWT | Liste d'amis | 60/min |
| GET | `/api/v1/me/friend-requests` | JWT | Demandes reçues | 60/min |
| POST | `/api/v1/me/friend-requests/{friendId}/accept` | JWT | Accepte → 204 | 60/min |
| POST | `/api/v1/me/friend-requests/{friendId}` | JWT | Refuse → 204 | 60/min |
| POST | `/api/v1/me/friends/{friendId}` | JWT | Retire un ami → 204 | 60/min |
| POST | `/api/v1/media` | JWT | `multipart/form-data` : `kind` (`avatar`, `banner`, `pin_photo`, `voyage_cover`) + `file` (≤ 10 Mo) → 201 | 20/min |
| GET | `/api/v1/media/{id}` | JWT | Métadonnées + URL présignée (1 h) | global |
| DELETE | `/api/v1/media/{id}` | JWT | Supprime le média → 204 | global |
| GET | `/api/v1/geocode?q=` | JWT | Recherche de lieu (`q` : 2 à 200 caractères) ; 404 `ADDRESS_NOT_FOUND`, 503 `GEOCODER_UNAVAILABLE` / `GEOCODER_BUSY` | 30/min |
| POST | `/api/v1/pins` | JWT | Crée un pin : `title`, `latitude`, `longitude` requis ; `place`, `countryCode`, `pinDate` (`YYYY-MM-DD`, défaut aujourd'hui), `description`, `participantIds` (amis), `mediaIds` (`pin_photo` non utilisées), `visibility` (défaut `friends`) → 201 | 20/min |
| GET | `/api/v1/me/pins` | JWT | Pins de l'utilisateur connecté (plus récents d'abord) | 60/min |
| GET | `/api/v1/me/friends/pins` | JWT | Pins `friends` et `public` des amis | 60/min |

## Docker et déploiement

**Image** : le `Dockerfile` compile un fat JAR (`./gradlew buildFatJar`, JDK Temurin 25) et l'exécute sur `eclipse-temurin:25-jre-alpine`, port 8080.

```bash
docker build -t escapin-backend .
```

Sous Windows, cloner avec des fins de ligne LF, sinon le build échoue sur `./gradlew: not found` (`gradlew` extrait en CRLF par `core.autocrlf=true`) :

```bash
git clone -c core.autocrlf=input https://github.com/Escapin/backend.git
```

Le conteneur attend les mêmes variables d'environnement (`docker run --env-file .env …`) ; dans un conteneur, `localhost` dans `DB_URL` / `REDIS_URL` désigne le conteneur lui-même.

**CI** (`.github/workflows/deploy-image.yml`) : à chaque push sur `main`, l'image est publiée sur `ghcr.io/<owner>/backend:dev` et `ghcr.io/<owner>/backend:<sha>`, puis un déploiement est déclenché en SSH (secrets `DEPLOY_SSH_KEY`, `DEPLOY_HOST`, `DEPLOY_KNOWN_HOSTS`).

**Production** : `docker-compose.prod.yml` décrit l'API (image `ghcr.io/escapin/backend:latest`), PostgreSQL/PostGIS, Redis et un reverse proxy Caddy ; il monte un `./Caddyfile` qui n'est pas versionné dans ce repo. URL publique : `<À COMPLÉTER : URL de l'API déployée>`.

## En cours de développement

Fonctionnalités présentes uniquement sur des branches non mergées. **Non disponibles sur `main`.**

### `feature/profil`

2 commits en avance, branchée depuis `3a1f091` (4 commits de retard sur `main`). Ajoute `features/profil/` :

| Méthode | Chemin | Auth | Description |
|---|---|---|---|
| GET | `/api/v1/users/me` | JWT | Profil complet de l'utilisateur connecté (10/min) |
| GET | `/api/v1/users/{pseudo}` | JWT | Profil public partiel d'un autre utilisateur (5 / 5 min) |
| PATCH | `/api/v1/users/me/change-data` | JWT | Modifie nom, prénom, e-mail, ville, pseudo, avatar, bannière (5/min) |

## Licence

[MIT](LICENSE) — © 2026 Escapin.
