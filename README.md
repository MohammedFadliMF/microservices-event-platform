# Microservices Event Platform

Plateforme de gestion d'événements et de réservation de billets, construite en architecture **microservices** avec Spring Boot, Spring Cloud et Keycloak.

Un organisateur crée des événements. Un utilisateur réserve des billets, paie, puis reçoit un billet avec QR code. L'organisateur scanne le QR code à l'entrée.

---

## 1. Architecture globale

```
                         ┌──────────────┐
        Client ────────► │   Gateway    │ :8888   (validation JWT + contrôle des rôles)
                         └──────┬───────┘
                                │ routage via Eureka (lb://)
         ┌──────────────────────┼──────────────────────┐
         ▼                      ▼                      ▼
 ┌───────────────┐     ┌────────────────┐     ┌────────────────┐
 │ Event Service │◄────│ Ticket Service │────►│Payment Service │
 │     :8082     │Feign│     :8083      │Feign│     :8084      │
 └───────┬───────┘     └───────┬────────┘     └───────┬────────┘
         │                     │                      │
      event-db              ticket-db             payment-db
     (Postgres)            (Postgres)            (Postgres)

 ┌─────────────────┐  ┌─────────────────┐  ┌────────────────────┐
 │ Discovery (Eureka)│ │ Config Server   │  │ Keycloak (OAuth2)  │
 │      :8761       │  │     :9999       │  │  :8080 + keycloak-db│
 └─────────────────┘  └─────────────────┘  └────────────────────┘
```

Principes :
- **Une base de données par service** (database per service).
- **Authentification centralisée** avec Keycloak (OAuth2 / OpenID Connect, tokens JWT).
- **Découverte de services** avec Eureka : les services s'appellent par leur nom (`EVENT-SERVICE`, etc.).
- **Configuration centralisée** avec Spring Cloud Config, lue depuis un dépôt Git.
- **Résilience** avec Resilience4j (circuit breaker) sur les appels Feign.

---

## 2. Technologies

| Élément | Version / outil |
|---|---|
| Java | 17 |
| Spring Boot | 3.5.9 (event, ticket, payment, gateway) / 4.0.1 (config, discovery) |
| Spring Cloud | 2025.0.1 / 2025.1.0 |
| Sécurité | Keycloak 21.1.1, Spring Security OAuth2 Resource Server |
| Base de données | PostgreSQL 15 (Alpine) |
| Communication inter-services | OpenFeign + Resilience4j |
| Documentation API | springdoc-openapi (Swagger UI) 2.8.15 |
| QR codes | ZXing 3.5.4 |
| Conteneurisation | Docker, Docker Compose |
| Build | Maven |

---

## 3. Description des services

### 3.1 Infrastructure

#### `discovery-service` — Eureka Server (port 8761)
Annuaire des services. Chaque microservice s'y enregistre au démarrage, et le gateway l'utilise pour trouver les instances (`lb://EVENT-SERVICE`).
- Interface : http://localhost:8761

#### `config-service` — Spring Cloud Config Server (port 9999)
Fournit la configuration centralisée aux autres services. Il lit les fichiers depuis un dépôt Git : `https://github.com/MohammedFadliMF/event-platform-ms-config`. Il s'enregistre aussi dans Eureka.

#### `keycloak` — Serveur d'identité (port 8080)
Gère les utilisateurs, les rôles et l'émission des tokens JWT. Il utilise sa propre base PostgreSQL (`keycloak-db`).
- Realm : `event-platform-realm`
- Rôles : `USER`, `ORGANIZER`, `ADMIN`
- Clients : `gateway`, `event-service`, `ticket-service`, `payment-service`

#### `gateway-service` — Spring Cloud Gateway (port 8888)
Point d'entrée unique de la plateforme.
- Valide le token JWT (via Keycloak).
- Applique les règles d'accès par rôle et par route (`SecurityConfig`).
- Relaie le token vers les services (TokenRelay) et supprime l'en-tête `Cookie`.
- Active CORS pour toutes les origines.
- Route dynamiquement vers les services grâce à Eureka (`DiscoveryClientRouteDefinitionLocator`).

### 3.2 Services métier

#### `event-service` (port 8082, base `event-db`)
Gère les événements, les catégories et les **types de billets** (`TicketType` propres à chaque événement).

| Fonction | Détail |
|---|---|
| Événements | Créer, modifier, supprimer, lister, rechercher par titre / lieu / dates / statut / catégorie |
| Catégories | CRUD des catégories (relation N-N avec les événements via `EventCategory`) |
| Types de billets | Création par événement (`Standard`, `VIP`, `Early Bird`, etc.) avec prix `BigDecimal`, quota, fenêtre de vente (`saleStart`–`saleEnd`) et limites `minPerOrder`/`maxPerOrder`. Type `Standard` créé automatiquement par défaut |
| Stock atomique | Décrémentation/libération atomique SQL (`reserve` / `release`) via `/api/internal/ticket-types/**` (non exposé par le gateway) |
| Propriété | Seul l'organisateur propriétaire (`organizerKeycloakId` = `sub` du JWT) ou `ADMIN` peut modifier/supprimer un événement ou ses types de billets |

Statuts d'un événement : `ACTIVE`, `CANCELLED`, `COMPLETED`.

#### `ticket-service` (port 8083, base `ticket-db`)
Gère les réservations multi-types, les billets (avec snapshot `ticketTypeId`, `ticketTypeName`, `pricePaid`) et les QR codes.

| Fonction | Détail |
|---|---|
| Réservation | Commande multi-types (`items: [{ticketTypeId, quantity}]`), appel Feign atomique `reserve` sur `event-service` (avec compensation `release` en cas d'erreur), calcul du total côté serveur (`BigDecimal`). Si total = 0 (billet gratuit), confirmation immédiate sans paiement |
| Confirmation | Passe la réservation `PENDING` à `CONFIRMED`, les billets à `SOLD`, et génère un `ticketCode` unique + QR code PNG (ZXing) |
| Annulation | Annule la réservation (`PENDING` ou `CONFIRMED`, jamais deux fois) et libère le stock via `release` |
| Expiration | Un job planifié (`@Scheduled`, toutes les 60 s) expire les réservations `PENDING` dépassées et libère leur stock |
| Scan à l'entrée | `POST /api/qr/scan` vérifie que le billet appartient à l'événement de l'organisateur, statut `SOLD`, et renvoie `VALID` / `ALREADY_USED` / `INVALID` |

Statuts de réservation : `PENDING`, `CONFIRMED`, `CANCELLED`, `EXPIRED`.
Statuts de billet : `RESERVED`, `SOLD`, `USED`, `CANCELLED`, `EXPIRED`, `REFUNDED`.

#### `payment-service` (port 8084, base `payment-db`)
Gère les paiements et les remboursements.

| Fonction | Détail |
|---|---|
| Paiement | Crée un paiement lié à une `reservationId` (un seul paiement par réservation) |
| Simulation | Le traitement est simulé avec un provider `MOCK` (Stripe / PayPal prévus dans l'enum) |
| Transactions | Chaque paiement ou remboursement crée une `Transaction` avec une référence unique |
| Remboursement | Passe le paiement de `COMPLETED` à `REFUNDED` |

Statuts de paiement : `PENDING`, `COMPLETED`, `FAILED`, `REFUNDED`.
Moyens de paiement : `CREDIT_CARD`, `PAYPAL`, `BANK_TRANSFER`.

---

## 4. Ports et bases de données

| Composant | Port hôte | Port conteneur |
|---|---|---|
| Keycloak | 8080 | 8080 |
| Discovery (Eureka) | 8761 | 8761 |
| Config Server | 9999 | 9999 |
| Event Service | 8082 | 8082 |
| Ticket Service | 8083 | 8083 |
| Payment Service | 8084 | 8084 |
| Gateway | 8888 | 8888 |
| event-db (PostgreSQL) | 5433 | 5432 |
| ticket-db (PostgreSQL) | 5434 | 5432 |
| payment-db (PostgreSQL) | 5435 | 5432 |
| keycloak-db (PostgreSQL) | 5436 | 5432 |

---

## 5. Rôles et droits (appliqués au gateway)

Tous les chemins passent par le gateway sous la forme `/<nom-du-service>/api/...`.

### Event Service (`/event-service/api/...`)

| Méthode et route | Accès |
|---|---|
| `GET /events`, `GET /events/{id}`, `POST /events/search` | Public |
| `GET /categories`, `GET /categories/{id}` | Public |
| `GET /events/my-events` | ORGANIZER |
| `POST /events`, `PUT /events/{id}`, `DELETE /events/{id}` | ORGANIZER, ADMIN |
| `PATCH /events/{id}/tickets` | ORGANIZER, ADMIN |
| `GET /events/{eventId}/ticket-types` | Public |
| `POST /events/{eventId}/ticket-types`, `PUT /events/{eventId}/ticket-types/{typeId}`, `PATCH /events/{eventId}/ticket-types/{typeId}/deactivate` | ORGANIZER (propriétaire), ADMIN |
| `POST/PUT/DELETE /categories` | ADMIN |

### Ticket Service (`/ticket-service/api/...`)

| Méthode et route | Accès |
|---|---|
| `POST /reservations` | USER, ORGANIZER, ADMIN |
| `GET /reservations/my-reservations`, `GET /reservations/{id}` | USER, ORGANIZER, ADMIN |
| `PATCH /reservations/{id}/confirm` | ORGANIZER, ADMIN |
| `PATCH /reservations/{id}/cancel` | USER, ADMIN |
| `GET /reservations/event/{eventId}` | ORGANIZER, ADMIN |
| `GET /qr/validate` | USER, ORGANIZER, ADMIN |
| `POST /qr/scan` | ORGANIZER, ADMIN |

### Payment Service (`/payment-service/api/...`)

| Méthode et route | Accès |
|---|---|
| `POST /payments/process` | USER, ORGANIZER, ADMIN |
| `GET /payments/{id}`, `GET /payments/reservation/{id}` | USER, ORGANIZER, ADMIN |
| `POST /payments/{id}/refund` | ADMIN, ORGANIZER |
| `GET /payments` | ADMIN |

---

## 6. Structure du projet

```
microservices-event-platform/
├── docker-compose.yml
├── .env                      # secrets Keycloak (NE PAS commiter)
├── pom.xml
├── discovery-service/        # Eureka Server
├── config-service/           # Config Server (Git)
├── gateway-service/          # API Gateway + sécurité
├── event-service/            # Événements et catégories
├── ticket-service/           # Réservations, billets, QR codes
└── payment-service/          # Paiements et transactions
```

---

## 7. Lancement

### 7.1 Prérequis
- Docker et Docker Compose
- Java 17 et Maven 3.9+ (si les Dockerfiles utilisent un jar déjà compilé)
- Accès Internet (le config-service lit un dépôt GitHub)
- Un `Dockerfile` dans chaque dossier de service

### 7.2 Configurer le fichier `.env`
Crée un fichier `.env` à la racine, à côté de `docker-compose.yml` :

```env
GATEWAY_CLIENT_SECRET=<secret du client gateway>
EVENT_SERVICE_CLIENT_SECRET=<secret du client event-service>
TICKET_SERVICE_CLIENT_SECRET=<secret du client ticket-service>
PAYMENT_SERVICE_CLIENT_SECRET=<secret du client payment-service>
```

Les secrets se trouvent dans Keycloak : *Clients → (client) → Credentials*.
Ajoute `.env` à ton `.gitignore`.

### 7.3 Ajouter `keycloak` au fichier hosts
Les tokens doivent être émis avec l'issuer `http://keycloak:8080/...`, le même nom que celui utilisé par les services dans Docker.

- **Linux / Mac** :
  ```bash
  echo "127.0.0.1 keycloak" | sudo tee -a /etc/hosts
  ```
- **Windows** : ajoute la ligne `127.0.0.1 keycloak` dans `C:\Windows\System32\drivers\etc\hosts`.

### 7.4 Compiler les services
```bash
for s in discovery-service config-service event-service ticket-service payment-service gateway-service; do
  (cd $s && mvn clean package -DskipTests)
done
```

### 7.5 Démarrer Keycloak et configurer le realm
```bash
docker compose up -d keycloak-db keycloak
```
Attends environ 30 secondes, puis ouvre http://localhost:8080 (admin / admin) et vérifie :
- le realm `event-platform-realm` existe
- les rôles `USER`, `ORGANIZER`, `ADMIN` existent
- les 4 clients existent, avec les secrets du `.env`
- au moins un utilisateur existe, avec un rôle

### 7.6 Démarrer toute la plateforme
```bash
docker compose up -d --build
```
Ordre de démarrage géré par `depends_on` et les healthchecks :

```
keycloak-db → keycloak
discovery → config → event → ticket → payment
                  └→ gateway
```
Compte 2 à 4 minutes pour que tout soit `healthy`.

### 7.7 Vérifier l'état
```bash
docker compose ps
docker compose logs -f event-config-service
```

### 7.8 Lancer le front-end Angular
```bash
cd ../event-platform-front-end
npm install
npm start
```
L'interface est accessible sur `http://localhost:4200`.

### 7.9 Exécuter la suite de tests complète

#### 1. Tests d'intégration Back-End (Testcontainers PostgreSQL 15)
> Prérequis : Docker Desktop démarré (Testcontainers lance automatiquement un conteneur `postgres:15-alpine` et exécute les migrations Flyway).

```bash
# event-service (6 tests : concurrence 50 threads, fenêtre de vente, min/max, capacité, quota < sold, rollback tout-ou-rien)
cd event-service
./mvnw test -Dtest=TicketTypeIntegrationTest

# ticket-service (4 tests : annulation + expiration idempotente, billet gratuit, contrôle 403, scan QR + ALREADY_USED)
cd ../ticket-service
./mvnw test -Dtest=ReservationLifecycleIntegrationTest
```

#### 2. Vérification de compilation des autres modules
```bash
cd ../gateway-service && ./mvnw compile test-compile
cd ../payment-service && ./mvnw compile test-compile
cd ../../event-platform-front-end && npx tsc --noEmit
```

#### 3. Test complet de bout en bout (Front-End + API Gateway)

##### Jeu de comptes Keycloak à préparer (`event-platform-realm`)

| Utilisateur | Mot de passe | Rôle Realm | Usage dans les tests |
|---|---|---|---|
| `admin1` | `1234` | `ADMIN` | Catégories, supervision paiements |
| `organizer1` | `1234` | `ORGANIZER` | Création d'événements, types de billets, scan QR |
| `organizer2` | `1234` | `ORGANIZER` | Tests d'isolation propriétaire (`403 Forbidden`) |
| `user1` | `1234` | `USER` | Réservations multi-types, billets gratuits, paiements |
| `user2` | `1234` | `USER` | Tests d'isolation réservation (`403 Forbidden`) |

---

##### Scénario 1 — `ADMIN` (`admin1`) : Catégories & Paiements

1. **Créer 3 catégories** sur `/categories/new` (`POST /EVENT-SERVICE/api/categories`) :

   | # | Name | Description | Résultat attendu |
   |---|---|---|---|
   | 1 | `Technologie` | `Conférences Java, Spring Boot et Microservices` | `201 Created` |
   | 2 | `Cloud & DevOps` | `Kubernetes, Docker, CI/CD et architectures distribuées` | `201 Created` |
   | 3 | `Temp Category` | `Catégorie temporaire pour test de suppression` | `201 Created` |

2. **Modifier une catégorie** sur `/categories/:id/edit` (`PUT /EVENT-SERVICE/api/categories/{id}`) :
   - Sur `Cloud & DevOps`, changer `Description` en `Kubernetes, Docker, Terraform et Cloud Native` $\rightarrow$ `200 OK`.
3. **Supprimer une catégorie** sur `/categories` (`DELETE /EVENT-SERVICE/api/categories/{id}`) :
   - Supprimer `Temp Category` $\rightarrow$ `204 No Content`.
4. **Superviser les paiements** sur `/payments` (`GET /PAYMENT-SERVICE/api/payments`) :
   - La liste complète s'affiche (`200 OK`).

---

##### Scénario 2 — `ORGANIZER` (`organizer1`) : Événements & Types de billets

1. **Créer 2 événements** sur `/events/new` (`POST /EVENT-SERVICE/api/events`) :

   | Champ | Événement 1 (Payant multi-types) | Événement 2 (Communautaire) |
   |---|---|---|
   | **Title** | `Devoxx Morocco 2027` | `Meetup Spring Boot Casablanca` |
   | **Description** | `Conférence annuelle Java, Cloud et Sécurité Microservices` | `Rencontre développeurs Java et ateliers pratiques` |
   | **Category** | `Technologie` | `Cloud & DevOps` |
   | **Location** | `Casablanca` | `Rabat` |
   | **Start Date** | `2027-05-20T09:00` | `2027-06-15T18:00` |
   | **End Date** | `2027-05-20T18:00` | `2027-06-15T21:00` |
   | **Standard Price ($)** | `100` | `0` |
   | **Total Tickets (capacity)** | `100` | `50` |
   | **Status** | `ACTIVE` | `ACTIVE` |

   - **Attendu** : `201 Created`. Un type `Standard` est créé automatiquement (`quota: 100`, `price: 100.00` pour l'événement 1).

2. **Ajouter des types de billets** sur `/events/:id` (Événement 1, capacité `100`) :
   - D'abord, sur le type `Standard` créé automatiquement (quota `100`), ajuster son quota à `50` (`PUT /EVENT-SERVICE/api/events/{id}/ticket-types/{typeId}`) pour libérer de la capacité, puis cliquer **+ Add Ticket Type** (`POST /EVENT-SERVICE/api/events/{id}/ticket-types`) :

   | Name | Description | Price ($) | Quota | Sale Start | Sale End | Min/Order | Max/Order | Résultat |
   |---|---|---|---|---|---|---|---|---|
   | `VIP` | `Accès VIP + cocktail + 1er rang` | `250.00` | `20` | `2026-01-01T00:00` | `2027-05-20T09:00` | `1` | `4` | `201 Created` |
   | `Early Bird` | `Tarif préférentiel lancement` | `70.00` | `15` | `2026-01-01T00:00` | `2027-03-01T23:59` | `1` | `2` | `201 Created` |
   | `Gratuit` | `Billet invité / presse` | `0.00` | `10` | `2026-01-01T00:00` | `2027-05-20T09:00` | `1` | `2` | `201 Created` |
   | `Hors Fenêtre` | `Vente déjà expirée (test négatif)` | `80.00` | `5` | `2025-01-01T00:00` | `2025-12-31T23:59` | `1` | `5` | `201 Created` |

   *(Somme des quotas actifs = $50 + 20 + 15 + 10 + 5 = 100 \le 100$).*

3. **Tests métier & sécurité négatifs sur `TicketType`** :
   - Créer un type `Super VIP` avec `quota: 10` (total = `110 > 100`) $\rightarrow$ **`400 Bad Request`** (dépassement de capacité).
   - Se connecter avec `organizer2` et tenter de créer/modifier/désactiver un type sur l'événement de `organizer1` $\rightarrow$ **`403 Forbidden`**.
   - Vérifier `/events/my-events` avec `organizer1` : seuls ses 2 événements apparaissent (`GET /EVENT-SERVICE/api/events/my-events`).

---

##### Scénario 3 — Visiteur **Public** (non connecté)

1. Ouvrir une fenêtre privée sur `http://localhost:4200/events` :
   - La liste des événements s'affiche (`200 OK`).
2. Tester la recherche (`POST /EVENT-SERVICE/api/events/search`) :
   - `Title`: `Devoxx`, `Location`: `Casablanca`, `Status`: `ACTIVE` $\rightarrow$ retourne `Devoxx Morocco 2027`.
3. Ouvrir `/events/:id` :
   - Affiche le nom de l'organisateur (`organizer1`, jamais l'UUID) et tous les types de billets avec `available = quota - sold`.
4. Tenter d'accéder à `/dashboard`, `/reservations` ou `/events/new` $\rightarrow$ redirection vers Keycloak Login.

---

##### Scénario 4 — `USER` (`user1` & `user2`) : Réservations multi-types & Cycle de vie

1. **Réservation multi-types payante** (`user1` sur `/reservations/new`) :
   - **Événement** : `Devoxx Morocco 2027`
   - **Ligne 1** : `Standard` $\times$ `2` ($2 \times 100 = 200\$$)
   - **Ligne 2** : `VIP` $\times$ `1` ($1 \times 250 = 250\$$)
   - **Attendu** : `201 Created`, statut `PENDING`, `totalAmount = 450.00`, `quantity = 3`, `available` décrémenté (`Standard: 48`, `VIP: 19`).
2. **Réservation billet gratuit** (`user1` sur `/reservations/new`) :
   - **Événement** : `Devoxx Morocco 2027`
   - **Ligne 1** : `Gratuit` $\times$ `1` ($0\$$)
   - **Attendu** : `201 Created`, confirmation **immédiate** en `CONFIRMED` sans paiement, `totalAmount = 0.00`, billet en `SOLD`, `ticketCode` + QR code PNG visibles sur `/reservations/:id`.
3. **Annulation idempotente** (`user1` sur `/reservations/:id` de la réservation payante) :
   - Cliquer **Cancel Reservation** (`PATCH /TICKET-SERVICE/api/reservations/{id}/cancel`) $\rightarrow$ `204 No Content`, statut `CANCELLED`, stock restauré (`Standard: 50`, `VIP: 20`).
   - Re-tenter l'annulation $\rightarrow$ **`409 Conflict`** (le stock n'est jamais libéré deux fois).
4. **Tests négatifs métier & sécurité (`USER`)** :
   - Réserver `Early Bird` avec `quantity: 3` (`maxPerOrder = 2`) $\rightarrow$ **`400 Bad Request`**.
   - Réserver `Hors Fenêtre` (`saleEnd` dans le passé) $\rightarrow$ **`409 Conflict`**.
   - Commande multi-types `Standard` $\times$ `1` + `VIP` $\times$ `99` (2e ligne > stock) $\rightarrow$ **`409 Conflict`**, `Standard` reste intact (rollback atomique).
   - Avec `user2`, tenter de lire (`GET /reservations/{id}`) ou d'annuler (`PATCH /reservations/{id}/cancel`) une réservation de `user1` $\rightarrow$ **`403 Forbidden`**.
   - Avec `user1`, tenter d'accéder à `/categories` ou `/qr-scanner` $\rightarrow$ page `/unauthorized` (`403 — Access Denied`).

---

##### Scénario 5 — Paiement & Remboursement

1. Créer une nouvelle réservation `Standard` $\times$ `1` (`totalAmount = 100.00`, `PENDING`) avec `user1`.
2. Effectuer le paiement (`POST /PAYMENT-SERVICE/api/payments/process`) :
   ```json
   {
     "reservationId": 1,
     "amount": 100.00,
     "paymentMethod": "CREDIT_CARD"
   }
   ```
   *(Valeurs valides pour `paymentMethod` : `CREDIT_CARD`, `PAYPAL`, `BANK_TRANSFER`).*
   - **Attendu** : `201 Created`, statut `COMPLETED`.
3. Confirmer la réservation (`organizer1` via `PATCH /TICKET-SERVICE/api/reservations/{id}/confirm`) $\rightarrow$ statut `CONFIRMED`, billets `SOLD`, QR codes générés.
4. Rembourser le paiement (`organizer1` ou `admin1` via `POST /PAYMENT-SERVICE/api/payments/{paymentId}/refund`) $\rightarrow$ `200 OK`, statut `REFUNDED`.

---

##### Scénario 6 — Scan QR à l'entrée (`organizer1` vs `organizer2`)

1. Copier le `ticketCode` affiché sur `/reservations/:id` du billet confirmé/gratuit de `user1` (format `TKT-<eventId>-<ticketId>-<HEX>`).
2. Connecté en `organizer2` (non propriétaire) sur `/qr-scanner` :
   - Saisir le `ticketCode` et cliquer **Validate Ticket** (`POST /TICKET-SERVICE/api/qr/scan?qrCode=...`) $\rightarrow$ **`403 Forbidden`**.
3. Connecté en `organizer1` (propriétaire de l'événement) sur `/qr-scanner` :
   - **1er scan** $\rightarrow$ `200 OK` avec `status: "VALID"`, billet passé à `USED` avec `scannedAt`.
   - **2e scan** (même `ticketCode`) $\rightarrow$ `200 OK` avec `status: "ALREADY_USED"`.
   - **Code inconnu** (`TKT-INVALID-000`) $\rightarrow$ `200 OK` avec `status: "INVALID"`.

---

## 8. Accès et tests

| Interface | URL |
|---|---|
| Eureka (services enregistrés) | http://localhost:8761 |
| Keycloak (admin) | http://localhost:8080 |
| Swagger Event Service | http://localhost:8082/swagger-ui.html |
| Swagger Ticket Service | http://localhost:8083/swagger-ui.html |
| Swagger Payment Service | http://localhost:8084/swagger-ui.html |
| Gateway | http://localhost:8888 |

### Obtenir un token
```bash
TOKEN=$(curl -s -X POST http://keycloak:8080/realms/event-platform-realm/protocol/openid-connect/token \
  -d grant_type=password \
  -d client_id=gateway \
  -d client_secret=<GATEWAY_CLIENT_SECRET> \
  -d username=<utilisateur> \
  -d password=<mot_de_passe> | jq -r .access_token)
```

### Appeler l'API via le gateway
```bash
# Liste publique des événements
curl http://localhost:8888/event-service/api/events

# Créer un événement (ORGANIZER / ADMIN)
curl -X POST http://localhost:8888/event-service/api/events \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "title": "Spring Boot Workshop",
    "description": "Atelier microservices",
    "eventDate": "2027-03-15T18:00:00",
    "location": "Casablanca",
    "capacity": 100,
    "price": 50.0,
    "categoryIds": []
  }'

# Réserver des billets
curl -X POST http://localhost:8888/ticket-service/api/reservations \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"eventId": 1, "quantity": 2, "ticketType": "STANDARD"}'

# Confirmer la réservation (ORGANIZER / ADMIN)
curl -X PATCH http://localhost:8888/ticket-service/api/reservations/1/confirm \
  -H "Authorization: Bearer $TOKEN"

# Payer
curl -X POST http://localhost:8888/payment-service/api/payments/process \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"reservationId": 1, "amount": 100.0, "paymentMethod": "CREDIT_CARD"}'
```

---

## 9. Commandes Docker utiles

```bash
# Démarrer / arrêter
docker compose up -d --build          # tout construire et démarrer
docker compose down                   # tout arrêter
docker compose down -v                # tout arrêter et supprimer les volumes (bases de données)

# Un seul service
docker compose up -d --build event-event-service
docker compose restart event-gateway-service

# Logs
docker compose logs -f event-ticket-service
docker compose logs --tail=100 keycloak

# État
docker compose ps
docker stats

# Shell dans un conteneur / base de données
docker exec -it event-db psql -U user -d eventdb
docker exec -it ticket-db psql -U user -d ticketdb
docker exec -it payment-db psql -U user -d paymentdb
```

### Lancer un service en local (sans Docker)
Démarre d'abord Keycloak et les bases avec Docker, puis :
```bash
cd discovery-service && mvn spring-boot:run
cd config-service    && mvn spring-boot:run
cd event-service     && mvn spring-boot:run
```
Pense à adapter les URLs des bases de données dans la configuration (`localhost:5433`, `5434`, `5435`).

---

## 10. Dépannage

| Problème | Solution |
|---|---|
| Un service reste `unhealthy` | L'image de base n'a pas `curl`. Ajoute `RUN apk add --no-cache curl` dans le Dockerfile |
| Keycloak ne démarre pas | `keycloak-db` n'a pas de healthcheck. Lance `docker compose restart keycloak` |
| `401 Unauthorized` | Token expiré, ou issuer différent (vérifie le `hosts` et l'URL utilisée pour obtenir le token) |
| `403 Forbidden` | L'utilisateur n'a pas le bon rôle realm dans Keycloak |
| Gateway : route introuvable (404) | Vérifie `spring.cloud.gateway.discovery.locator.enabled=true` et `lower-case-service-id=true` dans le dépôt de config Git. Sinon utilise `/EVENT-SERVICE/...` |
| Config-service échoue | Pas d'accès Internet, ou dépôt Git privé sans credentials |
| Service absent d'Eureka | Vérifie `DISCOVERY_SERVICE_URL` et les logs du service |

---

## 11. Points à corriger dans le code

Bugs connus, à traiter avant la mise en production :

1. `payment-service/TicketRestClient` : `"TICKER-SERVICE"` doit être `"TICKET-SERVICE"`.
2. `ticket-service/EventServiceClient` : le `fallbackMethod` (`getDefaultEvent`) ne correspond pas au nom de la méthode (`getdefaultEvent`) et retourne `Event` au lieu de `EventDTO`.
3. Comparaisons enum / String toujours fausses : `ReservationService` (`"PENDING"`, `"CONFIRMED"`) et `PaymentService.refundPayment` (`"COMPLETED"`). Utiliser `ReservationStatus.PENDING` et `PaymentStatus.COMPLETED`.
4. Ajouter `@Enumerated(EnumType.STRING)` sur `Reservation.status` et `Transaction.provider`.
5. Les `@PreAuthorize` sont commentés : seuls les rôles du gateway protègent les routes, alors que les ports 8082 à 8084 sont exposés directement. Réactiver les `@PreAuthorize` ou ne plus exposer ces ports.
6. `@SecurityRequirement(name = "bearer-jwt")` ne correspond pas au schéma `bearerAuth` défini dans `SwaggerConfig`.
7. Les contrôleurs de réservation ne vérifient pas que l'utilisateur est propriétaire de la réservation (annulation, lecture).
8. Données de carte (`cardNumber`, `cvv`) acceptées en clair par `ProcessPaymentRequest` : à ne jamais stocker ni logger, et à déléguer à un provider (Stripe, etc.).

---

## 12. Sécurité

- Ne commite **jamais** le fichier `.env`. Si des secrets ont été partagés, régénère-les dans Keycloak.
- Remplace les mots de passe par défaut (`admin/admin`, `user/password`) pour tout environnement autre que le développement.
- `start-dev` de Keycloak est réservé au développement.
- Restreins CORS (`allowedOriginPatterns("*")`) en production.

---
