# Documentation de TicketFlow

## À lire en premier

| Document | Contenu |
| --- | --- |
| [Guide de lancement](reprise-tp1-tp9/GUIDE_LANCEMENT.md) | démarrer, tester, arrêter |
| [05. Démonstration](reprise-tp1-tp9/05_GUIDE_DEMONSTRATION.md) | présenter chaque TP |
| [03. Validation](reprise-tp1-tp9/03_VALIDATION_TP1_TP9.md) | exigences des TP1 à TP9 et écarts |
| [04. Tests et preuves](reprise-tp1-tp9/04_TESTS_ET_PREUVES.md) | résultats mesurés |
| [01. État](reprise-tp1-tp9/01_ETAT_ACTUEL.md), [02. Équipe](reprise-tp1-tp9/02_AUDIT_GIT_ET_EQUIPE.md), [06. Fusion](reprise-tp1-tp9/06_PLAN_DE_FUSION_GITHUB.md) | état du projet, contributions, fusion vers `main` |
| [Cahier des charges](CAHIER_DES_CHARGES.md) | objectifs du projet |

## Guides par sujet

| Sujet | Documents |
| --- | --- |
| Gateway, Docker | [Gateway et Docker](ARIJ_GATEWAY_DOCKER.md) |
| Sécurité | [Keycloak et JWT](ARIJ_SECURITY_KEYCLOAK.md), [identité Customer](ARIJ_CUSTOMER_IDENTITY.md), [Booking vers Event](BOOKING_EVENT_KEYCLOAK.md), [coordination](ARIJ_SECURITY_COORDINATION.md) |
| PostgreSQL | [infrastructure](ARIJ_POSTGRESQL_INFRA.md), [Customer](ARIJ_CUSTOMER_POSTGRESQL.md), [Ticket](ARIJ_TICKET_PERSISTENCE_GATEWAY.md), [coordination](ARIJ_POSTGRESQL_COORDINATION.md) |
| Kafka | [broker](ARIJ_KAFKA_INFRA.md), [événements métier](ARIJ_BUSINESS_KAFKA_INTEGRATION.md), [intégration avec Booking et Payment](ARIJ_SALMA_KAFKA_INTEGRATION.md) |
| Notification | [service](ARIJ_NOTIFICATION_SERVICE.md), [contrats](ARIJ_NOTIFICATION_CONTRACTS.md) |
| Réservation et paiement | [démonstration de Salma](salma-demo.md) |
| Assistant Spring AI (TP10) | [API et sécurité](TP10_ASSISTANT_API.md), [Lot Manar : catalogue, outils et chat](MANAR_TP10.md) |
| Assistant MCP, IA et Telegram | [démonstration](ZAINAB_DEMO.md), [guide technique](ZAINAB_MCP_IA_TELEGRAM.md) |
| Configuration Git (TP3) | [audit](ARIJ_TP3_GIT_AUDIT.md) |
| Contrats proposés à l'origine | [Kafka](ARIJ_KAFKA_CONTRACTS.md), [Customer vers Booking](ARIJ_CUSTOMER_BOOKING_CONTRACT.md), [Ticket et Booking](ARIJ_TICKET_BOOKING_CONTRACT.md) |
| Bilans de novembre | [livraison d'Arij](ARIJ_FINAL_DELIVERY.md), [qualité](ARIJ_INTEGRATION_QUALITY.md) |

Ces guides ont été écrits au fil des lots. Une phrase comme « Booking reste à faire » décrit l'état à la date du document ; l'état actuel est dans le document 03.
