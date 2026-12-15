# Pack-it-flawlessly Backend

Spring Boot REST API for managing packages and their contents. The code is organized by responsibility under `dev.noby.packit`: controllers, DTOs, entities, mapper, repository, services, security, configuration, and exceptions.

## Run locally

Requires Java 21 and PostgreSQL. Create an empty database named `packit_packages` with the local `postgres` user, for example `createdb -h localhost -U postgres packit_packages`. The default connection uses `postgres` with no password; set `PACKIT_DB_PASSWORD` if your local installation requires one. A `.env.local` file is optional and ignored by Git; keep it private (`chmod 600 .env.local`) if it contains credentials. If you use it, run `set -a; . ./.env.local; set +a` before the commands below.

```bash
./mvnw spring-boot:run
```

The API listens on port `8080` by default. Flyway creates the `packages` and `package_items` tables on first startup, and Hibernate validates the schema. The new database starts empty; the previous H2 data is not migrated. To load optional sample data, run `psql -h localhost -U postgres -d packit_packages -f scripts/seed-demo-data.sql` after the first startup.

Use `./mvnw test` to run the PostgreSQL integration tests. Tests replace the JWT decoder only in the test context, so they do not need to contact Cognito; runtime authorization is unchanged. Set `PACKIT_DB_URL`, `PACKIT_DB_USERNAME`, and `PACKIT_DB_PASSWORD` as needed for other PostgreSQL locations.

Flyway also creates `outbox_events`. Package changes and their pending messages are saved in one transaction; transitions to `PREPARING` and `READY` add document jobs. See [message contracts](docs/message-contracts.md).

Start RabbitMQ locally before running the API. On the first RabbitMQ connection, Spring declares the durable classic work queues, their DLQs, and the exchanges and bindings. Every five seconds, the outbox publisher sends pending messages as persistent JSON. It marks a row published only after a broker confirmation and successful routing; connection failures or unroutable messages remain pending for retry. The API can still start while RabbitMQ is unavailable. Historial and Documentos consume the three work queues when those services are running.

The default broker connection is `localhost:5672` with RabbitMQ's local `guest` account. Override `PACKIT_RABBITMQ_HOST`, `PACKIT_RABBITMQ_PORT`, `PACKIT_RABBITMQ_USERNAME`, and `PACKIT_RABBITMQ_PASSWORD` for another broker. `PACKIT_OUTBOX_PUBLISH_DELAY_MS`, `PACKIT_OUTBOX_BATCH_SIZE`, and `PACKIT_OUTBOX_CONFIRM_TIMEOUT_MS` tune the publisher. Run `./mvnw -q -Dpackit.rabbit.integration=true -Dtest=OutboxRabbitIntegrationTest test` to verify confirms, routing, and retry against a running local RabbitMQ; the normal test suite does not require it.

The Cognito issuer and CORS origins can be changed with `COGNITO_ISSUER_URI` and `PACKIT_CORS_ALLOWED_ORIGINS`. The latter accepts a comma-separated list; local development defaults to `http://localhost:4200`.

## API routes

| Method | Route | Permission |
|---|---|---|
| `GET` | `/api/v1/packages` | Cognito group `ADMIN` or `SUPERVISOR` |
| `POST` | `/api/v1/packages` | Cognito group `ADMIN` |
| `GET` | `/api/v1/packages/{packageId}` | Cognito group `ADMIN` or `SUPERVISOR` |
| `PUT` | `/api/v1/packages/{packageId}` | Cognito group `ADMIN` |
| `PATCH` | `/api/v1/packages/{packageId}/status` | Cognito group `ADMIN` |
| `GET` | `/api/v1/packages/{packageId}/items` | Cognito group `ADMIN` or `SUPERVISOR` |
| `POST` | `/api/v1/packages/{packageId}/items` | Cognito group `ADMIN` |
| `PUT` | `/api/v1/packages/{packageId}/items/{itemId}` | Cognito group `ADMIN` |
| `GET` | `/api/v1/dashboard/summary` | Cognito group `ADMIN` or `SUPERVISOR` |

Packages use a soft-delete lifecycle: set status to `ARCHIVED`. Status progression is `RECEIVED → PREPARING → READY → IN_TRANSIT → DELIVERED`; any non-archived package can be archived. Archived packages cannot be edited or reactivated.

## Authentication

Spring Security runs as an OAuth2 resource server and validates Cognito access tokens. It maps `cognito:groups` to Spring roles: `ADMIN` can read and mutate; `SUPERVISOR` can read. The backend rejects ID tokens by checking the Cognito `token_use` claim. OAuth scopes are not used by the backend for RBAC in this milestone. API Gateway can require `packit-api/read` on methods to validate access tokens; the backend remains responsible for differentiating permissions by group.

## Full local stack with Docker Compose

The [Compose file](compose.yaml) builds this API plus the sibling Historial, Documentos, and Administrador repositories. Keep all four repositories next to each other under the same workspace directory. The Angular frontend is included when the `aws` profile is enabled. Three PostgreSQL 18 containers each own one database; two RabbitMQ 4.1 nodes form one cluster; and three ZooKeeper nodes coordinate three Kafka brokers. Kafka UI connects to all brokers. The Administrator has no database.

```bash
cp .env.compose.example .env.compose
# Replace every placeholder in .env.compose with local passwords and a shared Erlang cookie.
chmod 600 .env.compose
docker compose --env-file .env.compose --profile hybrid --profile aws up -d --build
docker compose --env-file .env.compose --profile hybrid --profile aws ps
docker compose --env-file .env.compose --profile hybrid --profile aws exec rabbit1 rabbitmqctl cluster_status
docker compose --env-file .env.compose --profile hybrid --profile aws exec kafka kafka-broker-api-versions --bootstrap-server kafka:29092,kafka2:29092,kafka3:29092
```

On this Arch installation, Docker may require `sudo docker compose` instead of `docker compose`. Do not print `docker compose config` without `-q`: the expanded output contains passwords. The private `.env.compose` is ignored by Git; the committed example contains placeholders only.

| Component | Host access | Container address used by the APIs |
| --- | --- | --- |
| RabbitMQ node 1 | AMQP `localhost:5673`, console `http://localhost:15673` | `rabbit1:5672` |
| RabbitMQ node 2 | AMQP `localhost:5674`, console `http://localhost:15674` | `rabbit2:5672` |
| Paquetes PostgreSQL | `localhost:5432`, database `packit_packages` | `db-packages:5432` |
| Historial PostgreSQL | `localhost:5433`, database `packit_history` | `db-history:5432` |
| Documentos PostgreSQL | `localhost:5434`, database `packit_documents` | `db-documents:5432` |
| APIs | `localhost:8080`, `:8082`, `:8083`, `:8084` | Same port on the Compose network |
| Kafka UI | `http://localhost:8085` | Connects to all three brokers |
| Kafka brokers | `localhost:9092` (host access) | `kafka:29092`, `kafka2:29092`, `kafka3:29092` |

All host ports bind to `127.0.0.1` by default, so the system PostgreSQL on 5432 and RabbitMQ on 5672 can remain running. Override host ports with `PACKIT_*_PORT` variables if necessary. On EC2, set `PACKIT_API_BIND_ADDRESS=0.0.0.0` in the private `.env.compose` to publish only Paquetes, Historial and Documentos on the public interface; the Administrator, databases and RabbitMQ stay bound to loopback. Permit API ports 8080, 8082 and 8083 in the EC2 security group before using public integrations. The four APIs connect to `rabbit1`; RabbitMQ routes to queues hosted by either cluster node. `rabbit2` joins `rabbit1` using [rabbit2.conf](infra/rabbitmq/rabbit2.conf) and the shared cookie. Check that `cluster_status` lists both `rabbit@rabbit1` and `rabbit@rabbit2`; two running containers alone do not prove clustering.

Named volumes preserve each PostgreSQL instance and RabbitMQ node across `docker compose down` and restarts. They are separate from the databases and broker installed on the host; this stack starts with fresh data. Compose waits for healthy databases and both RabbitMQ nodes before starting the APIs. Flyway then creates each database schema. The default Cognito issuer is the existing PackIt user pool; override `COGNITO_ISSUER_URI` in `.env.compose` when using another issuer. Access tokens still require `ADMIN` or `SUPERVISOR` groups.

```bash
docker compose --env-file .env.compose logs -f packages history documents administrator
docker compose --env-file .env.compose down
```

The work queues are `documents.intake`, `documents.dispatch` and `documents.delivery`; each has its own durable dead-letter queue. The topic exchange routes the three command types, while a direct dead-letter exchange routes rejected work to the matching DLQ. The queues remain `classic` and durable. A two-node RabbitMQ cluster shares topology but does not replicate classic queue contents; this setup demonstrates the cluster, not queue failover.

Kafka runs with three ZooKeeper nodes and three brokers. Business topics use three partitions and a configurable replication factor (`PACKIT_KAFKA_REPLICATION_FACTOR`, default `3` in Compose); use `3` to demonstrate RF3 and `min.insync.replicas=2`. Before the APIs start, a one-shot Compose service reassigns existing `packit.*` topic replicas across broker IDs 1, 2 and 3 without deleting their messages. Newly created topics and Admin API demo topics use the same configured replication factor.

For the AWS deployment, create a private `.env.aws` from [.env.aws.example](.env.aws.example), replace the User Pool and CloudFront/API Gateway placeholders, and start the stack with `docker compose --env-file .env.aws --profile hybrid --profile aws up -d --build`. The [API Gateway OpenAPI file](infra/aws/api-gateway-openapi.yaml) imports JWT-protected routes for all four backend APIs. See [the AWS setup notes](infra/aws/README.md) for the Cognito callback and API invoke URL sequence.


## Ejecutar Pack-It con Kafka en Windows

Esta configuración es solo para trabajo local. PostgreSQL usa la clave fácil **usuario `postgres`, contraseña `packit123`**. En local, Angular entra como `ADMIN`; no se necesita Cognito ni token JWT.

### 1. Levantar Kafka, PostgreSQL y las cuatro APIs

1. Inicia Docker Desktop y espera que indique que está funcionando.
2. En Visual Studio Code, abre **Terminal > New Terminal**.
3. Ejecuta:

```powershell
cd "C:\Users\jorda\OneDrive\Escritorio\Duoc\trabajos\6to semestre\cloud native\ev 3\pack-it-flawlessly-packages-main"
docker compose --profile hybrid up -d --build
docker compose --profile hybrid ps
```

Espera a que los contenedores estén en estado `Up` o `running`. Para seguir los logs de inicio:

```powershell
docker compose --profile hybrid logs -f packages history documents administrator kafka
```

Pulsa `Ctrl+C` para salir de los logs; los servicios seguirán ejecutándose. En otro día, abre Docker Desktop y ejecuta `docker compose start` desde la misma carpeta. Para detenerlos, usa `docker compose stop`. **No uses `docker compose down -v`** porque `-v` borra los volúmenes PostgreSQL. Si modificas Java, reconstruye las APIs con:

```powershell
docker compose --profile hybrid up -d --build packages history documents administrator
```

### 2. Iniciar Angular

Abre una segunda terminal en VS Code con el botón `+` del panel Terminal y ejecuta:

```powershell
cd "C:\Users\jorda\OneDrive\Escritorio\Duoc\trabajos\6to semestre\cloud native\ev 3\pack-it-flawlessly-front-main"
npm ci
npm start -- --host localhost
```

`npm ci` se requiere la primera vez o después de cambiar dependencias. Mantén abierta esa terminal mientras usas el panel. En el navegador abre **http://localhost:4200/?api=local**. El panel entra como Administrador local sin pedir inicio de sesión.

### 3. Puertos

| Servicio | Dirección |
|---|---|
| Panel Angular | `http://localhost:4200/?api=local` |
| API Paquetes | `http://localhost:8080` |
| API Historial | `http://localhost:8082` |
| API Documentos | `http://localhost:8083` |
| API Administrador Kafka | `http://localhost:8084` |
| Kafka UI | `http://localhost:8085` |
| Kafka | `localhost:9092` |
| ZooKeeper | `localhost:2181` |
| PostgreSQL packages / history / documents | `localhost:5432` / `localhost:5433` / `localhost:5434` |

En pgAdmin o DBeaver, configura usuario `postgres`, contraseña `packit123` y las bases `packit_packages`, `packit_history` y `packit_documents`, cada una en su puerto indicado. Se conservan las entidades y migraciones Flyway existentes.

### 4. Demostraciones con Postman

En Postman crea una request, selecciona **POST**, pega la dirección exacta y pulsa **Send**. Estas pruebas no requieren Authorization, JWT ni un body.

**Partición sin key:**

```text
http://localhost:8080/api/v1/demo/partition-test?message=prueba-sin-key
```

Pulsa `Send` varias veces y compara `partition`, `offset`, `key` y `partitionStrategy` en la respuesta. Sin key, la demo asigna las 3 particiones en orden round-robin.

**Partición con key estable:**

```text
http://localhost:8080/api/v1/demo/partition-test?message=prueba-con-key&key=package-42
```

Repite `Send`: la misma key debe seleccionar la misma partición. La respuesta muestra `KEY_AFFINITY`. Cambia `package-42` por `package-99` para comparar otra key.

**Carga para Consumer Lag:**

```text
http://localhost:8080/api/v1/demo/load-test?count=500
```

La respuesta informa los eventos publicados. Para ver crecer el lag con más claridad, activa antes el modo lento con `delayMs=200` (siguiente sección), ejecuta la carga y observa Kafka UI. El máximo aceptado es 10000.

**Mensaje inválido para el DLT:**

```text
http://localhost:8080/api/v1/demo/simulate-error
```

El consumidor debe reintentar y después enviar el mensaje inválido a `packit.package.events.DLT`.

**Kafka Streams y alertas:**

```text
http://localhost:8080/api/v1/demo/partition-test?message=critical-package-alert&key=package-alert-1
```

El texto `critical` hace que el pipeline publique una alerta. En Kafka UI abre `packit.alerts` > **Messages** para verla.

**Activar consumidor lento (200 milisegundos por evento):**

```text
http://localhost:8082/api/v1/demo/slow-mode?delayMs=200
```

**Volver a velocidad normal:**

```text
http://localhost:8082/api/v1/demo/slow-mode?delayMs=0
```

El delay se limita a 10 segundos. Restablécelo a cero cuando termines.

### 5. Ver mensajes y lag físicamente en Kafka UI

1. Abre **http://localhost:8085** y selecciona el clúster `packit-local`.
2. En **Topics**, abre `packit.package.events` y luego **Messages**.
3. Envía las dos pruebas de partición en Postman. Revisa las columnas **Partition**, **Offset**, **Key** y el valor JSON. La prueba sin key muestra una key vacía; la otra muestra `package-42`.
4. Abre **Consumer Groups** y selecciona `history-group`. Con modo lento activo, envía la carga desde Postman. Observa **Lag** subir y bajar cuando el consumidor procesa los mensajes.
5. Abre el tópico `packit.package.events.DLT` > **Messages**, envía la prueba inválida y actualiza la vista para ver el mensaje recuperado.
6. `packit.alerts` recibe eventos archivados o críticos procesados por Kafka Streams.

Swagger no está instalado; utiliza Postman con las URLs anteriores.

### 6. Administrar tópicos desde Postman (opcional)

- Listar: `GET http://localhost:8084/api/v1/admin/topics`
- Describir particiones: `GET http://localhost:8084/api/v1/admin/topics/packit.package.events`
- Crear: `POST http://localhost:8084/api/v1/admin/topics?name=demo.prueba&partitions=3`
- Eliminar: `DELETE http://localhost:8084/api/v1/admin/topics/demo.prueba`

Solo se pueden crear y eliminar tópicos con nombres `demo.*`.

