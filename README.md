# pixora-gateway

The gateway: the single entry point for the browser. It logs users in with Keycloak (backend-for-frontend), keeps tokens server-side, relays them to the services, serves the web app and applies rate limits.

Part of **Pixora**, a photo-sharing app built as a set of microservices. The architecture, decisions, API and event contracts, and the rules for every repository live in the hub: https://github.com/JaouadiOussama/pixora.

## Build

Needs Java 25 and Docker (Maven comes from the wrapper).

| What               | Command                 |
| ------------------ | ----------------------- |
| Format             | `./mvnw spotless:apply` |
| Fast tests         | `./mvnw test`           |
| Everything CI runs | `./mvnw verify`         |

## License

[Apache License 2.0](LICENSE)
