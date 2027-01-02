# TicketFlow

Plateforme de billetterie en microservices : un organisateur publie un événement, un client réserve et paie, puis reçoit ses billets et une notification en direct.

Projet universitaire d'Arij, Salma, Manar et Zainab.

| Je veux | Document |
| --- | --- |
| Lancer l'application | [Guide de lancement](docs/reprise-tp1-tp9/GUIDE_LANCEMENT.md) |
| Lancer les deux assistants | [Guide de Zainab](docs/ZAINAB_SOUTENANCE.md) · [Flux IA et validation](docs/ZAINAB_TP10.md) |
| Présenter les TP1 à TP9 | [Guide de démonstration](docs/reprise-tp1-tp9/05_GUIDE_DEMONSTRATION.md) |
| Voir ce qui est validé et testé | [Validation](docs/reprise-tp1-tp9/03_VALIDATION_TP1_TP9.md), [tests et preuves](docs/reprise-tp1-tp9/04_TESTS_ET_PREUVES.md) |
| Trouver un autre document | [Index de la documentation](docs/README.md) |

## Démarrage rapide (Windows, Docker Desktop, JDK 21, Node.js 24)

```powershell
git clone https://github.com/Riri-the-one/Projet_Spring_Cloud.git
```

```powershell
Set-Location Projet_Spring_Cloud
```

```powershell
powershell -ExecutionPolicy Bypass -File tools\Start-Reprise.ps1
```

L'application s'ouvre sur http://localhost:4200. Les comptes de démonstration et les autres adresses sont dans le guide de lancement.

**A hands-on reference project for learning Spring Cloud and microservices, built around a real-world ticket booking platform.**

TicketFlow is an open-source educational project that takes you from
"what is a microservice?" to building resilient, event-driven, observable
distributed systems with the Spring ecosystem.

Instead of yet another e-commerce demo, it tackles problems that naturally
require distributed-systems patterns: limited seat inventory, concurrent
bookings, unreliable payment providers, and asynchronous notifications.

Le cahier des charges détaillé (en français) est disponible dans
[`docs/CAHIER_DES_CHARGES.md`](docs/CAHIER_DES_CHARGES.md). Il distingue les
composants déjà présents des éléments planifiés et des choix restant à valider.

## What you will learn

- **Service discovery & routing**: Eureka and Spring Cloud Gateway
- **Centralized configuration**: Spring Cloud Config with dynamic refresh
- **Inter-service communication**: declarative REST clients with OpenFeign
- **Resilience**: circuit breaker, retry, timeout, bulkhead and fallbacks (Resilience4J)
- **Event-driven architecture**: asynchronous messaging with Apache Kafka
- **Distributed transactions**: Saga pattern, Outbox pattern, idempotency
- **Containerization**: Docker and Docker Compose
- **AI integration**: read-only discovery with Spring AI and a separate Telegram/MCP assistant

## Architecture

```mermaid
flowchart TB
    subgraph Core["Plateforme · accès et assistant"]
        Angular -->|OIDC et PKCE| Keycloak
        Angular -->|HTTP et JWT| GW[API Gateway]
        GW -.-> Eureka & Config[Config Server]
        GW --> AI[AI Assistant Service]
        AI --> Spring[Spring AI] --> Ollama
        AI -->|GET via EventTools| GW
        AI --> JDBC[(Mémoire JDBC)]
    end
    subgraph Demo["Telegram · processus séparés"]
        TG[Telegram] -->|Webhook HTTPS| CF[Cloudflare]
        CF --> Relay[Relais filtré]
        Poll[Long Polling] -. getUpdates .-> TG
        Poll -. secours .-> Relay
        Relay --> Proxy[Gateway de démo] --> Bot[Telegram Bot Service]
        Bot -->|intention| Groq
        Bot --> MCP[MCP Tool Server]
        Bot -->|sendMessage| TG
        MCP -. secours .-> Local[Event H2]
    end
    subgraph Business["Plateforme · services métier"]
        Payment -->|REST| Booking
        Booking -->|OpenFeign et REST stock| Event
        Booking -->|REST| Customer
        Booking <--> Kafka
        Payment <--> Kafka
        Kafka --> Ticket & Notification
    end
    GW -->|routes HTTP| Business
    AI -->|BookingTools| Booking
    MCP -->|GET public| Event
```

Les six services métier possèdent chacun leur base PostgreSQL. Ils s’enregistrent dans Eureka et lisent Config Server, comme la Gateway et l’assistant web. Booking et Payment publient via leurs outbox et consomment respectivement les résultats de paiement et les demandes de remboursement. Le flux SSE de Notification rejoint Angular via la Gateway. La mémoire de l’assistant utilise H2 sur volume, indépendamment du catalogue Event. Aucun modèle ne se connecte à une base.

Le schéma montre le lanceur Windows : **un seul** transport Telegram et **un seul** catalogue par session. La Gateway de démo n’est pas celle du groupe. Voir les [deux flux détaillés](docs/ZAINAB_TP10.md).

| Module | Role | Key technology | Status |
|---|---|---|---|
| `customer-service` | Customer profiles, JWT identity and ownership | Spring MVC, JPA, Spring Security | Implemented |
| `api-gateway` | Explicit load-balanced routes, JWT and role checks | Spring Cloud Gateway WebFlux, Spring Security | Implemented |
| `discovery-server` | Service registry | Eureka | Implemented |
| `event-service` | Events and seats catalog | Spring Web, JPA | Implemented |
| `config-server` | Centralized configuration (Git / native demo) | Spring Cloud Config | Implemented |
| `booking-service` | Booking and seat locking | OpenFeign, Resilience4J | Implemented |
| `payment-service` | Simulated payment provider | Outbox, Kafka producer | Implemented |
| `ticket-service` | Tickets issued after confirmation | Kafka consumer | Implemented |
| `notification-service` | Simulated notifications and live stream (SSE) | Kafka consumer | Implemented |
| `frontend` | Catalog, customer and organizer areas, Keycloak login | Angular | Implemented |
| `mcp-tool-server` | Read-only catalog tools for the assistant | MCP Streamable HTTP | Implemented, started separately |
| `ai-assistant-service` | Read-only chat assistant (TP10) | Spring AI, Ollama or Anthropic | Implemented |
| `telegram-bot-service` | Read-only assistant via Telegram | Groq (optional) + Telegram Bot API, offline mock mode | Implemented, started separately |

## Tech stack

Java 21 · Spring Boot 4 · Spring Cloud 2025.1 · Resilience4J · Apache Kafka ·
PostgreSQL · Keycloak · Angular 21 · Docker Compose

## Repository structure

    ├── services/          # un dossier par microservice
    ├── frontend/          # application Angular
    ├── infra/             # Docker Compose, Keycloak, Kafka, PostgreSQL, configuration native
    ├── tp/                # exercices Kafka des TP6 et TP7, isolés de l'application
    ├── tools/             # scripts de lancement, de démonstration et de test
    └── docs/              # guides, validation des TP, historique par lot

## Tests

```powershell
.\mvnw.cmd -B -ntp verify
```

```powershell
Push-Location frontend; npm ci; npm run build; npm test -- --watch=false; Pop-Location
```

Avec l'application démarrée, le parcours réel complet :

```powershell
node tools/test-reprise.mjs
```

## Configuration

| Fichier Compose | Usage |
| --- | --- |
| `infra/docker-compose.reprise.yml` | **application complète** pour la démonstration (PostgreSQL, Kafka, Keycloak, Angular), lancée par `tools/Start-Reprise.ps1` |
| `infra/docker-compose.yml` et ses fichiers complémentaires | pile de développement assemblée par lots, utilisée par la CI |
| `tp/tp6-tp7-kafka/docker-compose.yml` | broker séparé des TP6 et TP7 |

Les deux piles utilisent les mêmes ports : n'en démarrer qu'une à la fois. Les variables sont décrites dans [`.env.example`](.env.example). Les mots de passe des bases sont générés localement et ignorés par Git. Les comptes du cours (`salma`, `youssef`, `karim`, `amina`, console Keycloak `admin`) sont publics et réservés à une démonstration sur `localhost`.

## Who is this for?

Java developers who know Spring Boot basics and want to move into
microservices, and anyone preparing for backend or architecture interviews.

## License

To be defined (MIT recommended for an educational project).

## Author

**AHAIDOUS Khadija**   | [GitHub](https://github.com/kahaidous>) · [LinkedIn](https://www.linkedin.com/in/khadijaahaidous)
