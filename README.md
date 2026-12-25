# demo-snj-pgfe-samples

A Spring Boot sample that uses two ways to run ScalarDB transactions from SQL, each where it fits:

- **A transaction in one database → ScalarDB Native JDBC (SNJ).** It runs as a local transaction of
  that database, with the database's own SQL. The tables are ScalarDB tables. The SNJ driver keeps
  its transactions consistent with ScalarDB's transactions on the same rows.
- **A transaction across databases → the PostgreSQL Frontend (PGFE) of ScalarDB Cluster.** It runs
  as one ScalarDB transaction (Consensus Commit) over all the databases, with PostgreSQL's SQL.

The data is split over three PostgreSQL databases, one per namespace:

| Database | Tables |
|---|---|
| `db_customer` | `customer.customers` |
| `db_inventory` | `inventory.items` |
| `db_ordering` | `ordering.orders`, `ordering.statements` (and ScalarDB's coordinator table) |

| Operation | Databases | Runs through | Transaction |
|---|---|---|---|
| CRUD of each table (`/customer-customers`, `/inventory-items`, `/ordering-orders`, `/ordering-statements`) | one | SNJ, that database's DataSource | `customerTxManager`, `inventoryTxManager`, `orderingTxManager` |
| Add stock, for a delivery (`POST /inventory-items/{id}/add-stock?qty=`) | `db_inventory` | SNJ | `inventoryTxManager` |
| Place an order (`POST /orders`): reduce stock, charge the customer, write the order and its lines | all three | PGFE | `pgfeTxManager` |
| Cancel an order (`POST /orders/{id}/cancel`), read orders (`GET /orders/{id}`, `GET /customers/{id}/orders`) | all three | PGFE | `pgfeTxManager` |

Both kinds of transaction write the same rows. For example, adding stock (SNJ) and placing an order
(PGFE) can update the same item at the same time, and neither update is lost
([Try it on one machine](#try-it-on-one-machine) checks this).

```mermaid
flowchart LR
  app["Spring Boot (this sample)"]
  cluster["ScalarDB Cluster<br/>PostgreSQL Frontend"]
  subgraph dbs["PostgreSQL"]
    c["db_customer"]
    i["db_inventory"]
    o["db_ordering"]
  end
  app -- "SNJ: customerTxManager" --> c
  app -- "SNJ: inventoryTxManager" --> i
  app -- "SNJ: orderingTxManager" --> o
  app -- "PGFE: pgfeTxManager" --> cluster
  cluster --> c
  cluster --> i
  cluster --> o
```

## How the code shows the choice

- `config/DataSourceConfig.java` makes four DataSources: three for SNJ
  (`jdbc:scalardb-native:postgresql://…`, one per database) and one for PGFE
  (`jdbc:postgresql://<cluster>:5439/…`). Each DataSource gets a `JdbcTransactionManager`:
  `customerTxManager`, `inventoryTxManager`, `orderingTxManager` and `pgfeTxManager`. Each DataSource
  also gets its own instances of the repositories (`customersSnj` … and `customersPgfe` …).
- A service picks its transaction manager with `@Transactional(transactionManager = "…")` and its
  repositories with `@Qualifier`:
  - `InventoryItemsService` uses `inventoryTxManager` and `itemsSnj`.
  - `OrderService` uses `pgfeTxManager` and the `*Pgfe` repositories.
- The repositories and their SQL are the same for both. Through SNJ, the SQL goes to PostgreSQL
  unchanged. Through PGFE, ScalarDB runs it.
- The services are also `@Retryable` (Spring Framework 7, `retry.*` in `application.properties`): a
  method that fails with one of Spring's transient failures, such as a conflict (SQLSTATE 40001), a
  deadlock or a statement timeout, runs again as a new transaction.
  - PGFE often reports ScalarDB's conflicts at `COMMIT`. `JdbcTransactionManager` turns a refused
    commit into the same kind of exception, so it is retried too.
  - **A commit whose outcome is unknown must not be retried**: the first attempt may have committed (an
    order would be placed twice). The API returns 9200 for it (see below). Note: up to ScalarDB Cluster
    3.20.2, PGFE reports it as SQLSTATE 40003, which Spring treats as transient like a conflict, so the
    method is retried. This has been reported for PGFE; the sample does not work around it.
- `controller/ApiExceptionHandler.java` (`@RestControllerAdvice`) turns the exceptions into the error
  codes below. A failure that may have committed (SQLSTATE 40003, or a lost connection) is 9200: check
  the outcome before sending the request again.
- Everything runs in READ COMMITTED: the sample's connections and ScalarDB's transactions in the
  Cluster. SNJ requires the same isolation level on both sides.

## What you need

- JDK 25 (the Gradle toolchain), `psql`, `curl`, `unzip` and `jq`
- Three PostgreSQL databases, `db_customer`, `db_inventory` and `db_ordering`:
  - each created with collation C (the PostgreSQL Frontend requires it);
  - owned by one user;
  - on one server or on three.
- **ScalarDB Cluster** 3.20 with the PostgreSQL Frontend on (`scalar.db.postgres.enabled=true`) and
  its license. Setting up the Cluster is not part of this sample. You add the three databases to it in
  step 3.
- Enough connections on the database server. Both the Cluster and the application (ScalarDB Native
  JDBC) connect to the databases directly. The Cluster settings of step 3 make the Cluster's connection
  pools small, so that with the application everything fits within PostgreSQL's default
  `max_connections` (100), even with the three databases on one server: at most 87 connections. With
  ScalarDB's default pools, the Cluster alone opens 30 connections per database at start and can use up
  to 250 per database. If you make the pools larger or run more Cluster nodes, raise `max_connections`
  to match.

To try everything on one machine with docker, see [Try it on one machine](#try-it-on-one-machine).

## 1. Create the databases

On each PostgreSQL server, as a superuser:

```sql
CREATE DATABASE db_customer  OWNER <user> LC_COLLATE 'C' LC_CTYPE 'C' TEMPLATE template0;
CREATE DATABASE db_inventory OWNER <user> LC_COLLATE 'C' LC_CTYPE 'C' TEMPLATE template0;
CREATE DATABASE db_ordering  OWNER <user> LC_COLLATE 'C' LC_CTYPE 'C' TEMPLATE template0;
```

## 2. Make the tables and set them up

Copy the settings file:

```sh
cp setup/db.env.example setup/db.env && chmod 600 setup/db.env
```

Open `setup/db.env` in an editor and replace every `<...>` with your values. Leave none of them in
the file: the shell reads `<host>` as a redirection, and `setup-db.sh` then stops with
`syntax error near unexpected token 'newline'`.

```sh
vi setup/db.env
```

For example, with the three databases on one server (the host, user and password are examples):

```sh
export CUSTOMER_DB_HOST=db.example.com
export CUSTOMER_DB_PORT=5432
export INVENTORY_DB_HOST=db.example.com
export INVENTORY_DB_PORT=5432
export ORDERING_DB_HOST=db.example.com
export ORDERING_DB_PORT=5432
export DB_USER=app_owner
export DB_PASSWORD='change-me'
```

Then make the tables and set them up:

```sh
setup/setup-db.sh
```

`setup-db.sh` makes the tables (`schema/<db>.sql`), puts in some sample data, imports the tables into
ScalarDB with the Schema Loader, and runs SNJ's setup in each database. It ends with `setup-db OK`.
**It connects only to the three databases. ScalarDB Cluster is not needed for this step.** You can run
it again at any time.

The sample data: customers 1 to 3 (`alice`, `bob`, `carol`) and items 1 to 5 (`pen`, `notebook`,
`eraser`, `ruler`, `stapler`), with no orders. It goes in only the first time, before the tables are
imported. `SEED=0 setup/setup-db.sh` leaves it out.

To start again from empty tables, run `setup/drop-db.sh`. It drops the tables and their rows, and the
databases are kept. Then run `setup-db.sh` again, and restart ScalarDB Cluster, which keeps the old
tables' metadata in its cache.

What each step does, the settings, the output and how to do it by hand: [setup/README.md](setup/README.md).

After this, write to these tables only through SNJ or ScalarDB. Plain `psql` would bypass both, so
use it only to read.

## 3. Add the databases to ScalarDB Cluster, and restart it

The Cluster has to know the three databases. This takes two additions to the Cluster node's
properties:

- **storages:** the three databases, as storages of ScalarDB's multi-storage.
- **namespaces:** each namespace mapped to its storage.

For this sample, each storage also needs cross-partition scans, and the example makes its connection
pools small (A below). The Cluster's isolation level has to match the sample's (C). All the lines are in
[`cluster/multi-storage.properties.example`](cluster/multi-storage.properties.example), in the order
of A to C below. Copy them into the Cluster's settings, and replace every `<...>` with your values: the
database hosts as the Cluster node reaches them, and the user.

### Where to put the lines

With Helm, in `scalardbCluster.scalardbClusterNodeProperties` in the custom values:

```yaml
scalardbCluster:
  scalardbClusterNodeProperties: |
    # ... the lines that are already there (the license, scalar.db.postgres.enabled=true, ...)
    # A. Storages
    scalar.db.storage=multi-storage
    scalar.db.multi_storage.storages=customer,inventory,ordering
    # ... for each storage: its connection, scans, connection pools
    # B. Namespaces
    scalar.db.multi_storage.namespace_mapping=...
    # C. Isolation level
    scalar.db.consensus_commit.isolation_level=...
  # the Secret with the databases' passwords
  secretName: scalardb-credentials-secret
```

Without Helm, put the same lines in the node's `scalardb-cluster-node.properties`.

If the Cluster already has lines such as `scalar.db.storage` or `scalar.db.transaction_manager`, replace
them instead of writing them twice. How to add the storages depends on the Cluster's current settings:

- **If the Cluster already uses multi-storage:**
  - add `customer,inventory,ordering` to its `scalar.db.multi_storage.storages`;
  - add the three mappings (not `coordinator`) to its `namespace_mapping`;
  - keep its own `default_storage` and its coordinator.
- **If the Cluster uses one storage (`scalar.db.storage=jdbc`):**
  - switch it to multi-storage;
  - keep the existing database as one more storage;
  - map its namespaces and the coordinator to it, and make it the `default_storage`.

The Cluster also needs the PostgreSQL Frontend on (`scalar.db.postgres.enabled=true`), as for any use
of it.

### A. Storages

List the three storages, then set each of them. These are the lines for `customer`:

```properties
scalar.db.storage=multi-storage
scalar.db.multi_storage.storages=customer,inventory,ordering

# the connection
scalar.db.multi_storage.storages.customer.storage=jdbc
scalar.db.multi_storage.storages.customer.contact_points=jdbc:postgresql://<customer-db-host>:5432/db_customer
scalar.db.multi_storage.storages.customer.username=<user>
scalar.db.multi_storage.storages.customer.password=${env:DB_PASSWORD_CUSTOMER}
# cross-partition scans
scalar.db.multi_storage.storages.customer.cross_partition_scan.enabled=true
scalar.db.multi_storage.storages.customer.cross_partition_scan.filtering.enabled=true
scalar.db.multi_storage.storages.customer.cross_partition_scan.ordering.enabled=true
# connection pools
scalar.db.multi_storage.storages.customer.jdbc.connection_pool.min_idle=4
scalar.db.multi_storage.storages.customer.jdbc.connection_pool.max_total=12
scalar.db.multi_storage.storages.customer.jdbc.table_metadata.connection_pool.min_idle=1
scalar.db.multi_storage.storages.customer.jdbc.table_metadata.connection_pool.max_total=3
scalar.db.multi_storage.storages.customer.jdbc.admin.connection_pool.min_idle=1
scalar.db.multi_storage.storages.customer.jdbc.admin.connection_pool.max_total=3
# the isolation level of ScalarDB's own connections
scalar.db.multi_storage.storages.customer.jdbc.isolation_level=REPEATABLE_READ

# ... the same lines for inventory and ordering
```

- **Connection:** `${env:DB_PASSWORD_CUSTOMER}` reads an environment variable of the Cluster node. With
  Helm, put the three passwords in a Kubernetes Secret, with the keys `DB_PASSWORD_CUSTOMER`,
  `DB_PASSWORD_INVENTORY` and `DB_PASSWORD_ORDERING`. Then name the Secret in
  `scalardbCluster.secretName`. The chart passes each key of the Secret to the node as an environment
  variable.
- **Cross-partition scans:** the sample reads orders by customer and order lines by order through the
  PostgreSQL Frontend. These reads do not give the whole primary key. Without these lines, they fail
  with `DB-CORE-10008: Cross-partition scan filtering is not enabled`.
- **Connection pools:** they keep the Cluster within PostgreSQL's default connection limit: at most 18
  connections for each storage, 54 for the three. See "What you need".
- **`jdbc.isolation_level`:** the isolation level of ScalarDB's own connections to the database. It does
  not have to match the levels of C. The sample's tables are inline (ScalarDB's metadata columns are in
  the tables themselves), so it is not required here: the value is the one in SNJ's documentation for
  READ COMMITTED on PostgreSQL. For Oracle, other isolation levels, and decoupled tables, see
  [Isolation levels](https://github.com/scalar-labs/scalardb-native-jdbc/blob/main/docs/transactions.md#isolation-levels)
  in SNJ's documentation.

### B. Namespaces

```properties
scalar.db.multi_storage.namespace_mapping=customer:customer,inventory:inventory,ordering:ordering,coordinator:ordering
scalar.db.multi_storage.default_storage=ordering
```

Each pair is `<namespace>:<storage>`, with the storage names of A. `coordinator:ordering` maps the
`coordinator` namespace to the storage `ordering`, so ScalarDB's coordinator table is in `db_ordering`.
Step 2 made it there with the same mapping.

### C. Isolation level

```properties
scalar.db.transaction_manager=consensus-commit
scalar.db.consensus_commit.isolation_level=READ_COMMITTED
```

This is the isolation level of ScalarDB's transactions. SNJ requires it to match the level of the
driver's connections (READ COMMITTED in this sample). It applies to the whole Cluster, so it applies to
other applications on the same Cluster too.

### Restart

A running Cluster does not pick up new storages, so the restart is needed.

- **With Helm:** run `helm upgrade` with the changed custom values. The chart replaces the pods when the
  node's properties change. The release, file and Deployment names and the chart version are examples
  (`helm list` shows yours):

  ```sh
  helm upgrade scalardb-cluster scalar-labs/scalardb-cluster \
    -f scalardb-cluster-custom-values.yaml --version 1.13.2
  kubectl rollout status deployment/scalardb-cluster-node
  ```

  When nothing changes in the custom values, the pods stay as they are. Restart them with
  `kubectl rollout restart deployment/scalardb-cluster-node`:

  - after you change only the Secret: the node reads it when it starts;
  - after you make the tables again (`setup/drop-db.sh`, then `setup/setup-db.sh`): the Cluster keeps the
    old tables' metadata in its cache.
- **Without Helm:** restart the node.

### Check

After the restart, connect to the PostgreSQL Frontend and read one table in each database:

```sh
psql -h <cluster-host> -p 5439 -U <user> -d ordering -c "SELECT count(*) FROM customer.customers"
psql -h <cluster-host> -p 5439 -U <user> -d ordering -c "SELECT count(*) FROM inventory.items"
psql -h <cluster-host> -p 5439 -U <user> -d ordering -c "SELECT count(*) FROM ordering.orders"
```

Each prints a count (0 at first). The user and password are those of the Cluster: any, if the
Cluster has no authentication.

## 4. Run the sample

Copy the settings file:

```sh
cp src/main/resources/application-local.properties.example src/main/resources/application-local.properties
chmod 600 src/main/resources/application-local.properties
```

Open it in an editor and replace every `<...>`: the three ScalarDB Native JDBC URLs, users and
passwords (those of step 2), and the PostgreSQL Frontend's URL, user and password (those of the
Cluster).

```sh
vi src/main/resources/application-local.properties
```

For example (the hosts, user and password are examples; the Cluster has no authentication):

```properties
app.datasource.customer.jdbc-url=jdbc:scalardb-native:postgresql://db.example.com:5432/db_customer
app.datasource.customer.username=app_owner
app.datasource.customer.password=change-me

app.datasource.inventory.jdbc-url=jdbc:scalardb-native:postgresql://db.example.com:5432/db_inventory
app.datasource.inventory.username=app_owner
app.datasource.inventory.password=change-me

app.datasource.ordering.jdbc-url=jdbc:scalardb-native:postgresql://db.example.com:5432/db_ordering
app.datasource.ordering.username=app_owner
app.datasource.ordering.password=change-me

app.datasource.pgfe.jdbc-url=jdbc:postgresql://cluster.example.com:5439/ordering
app.datasource.pgfe.username=app
app.datasource.pgfe.password=app
```

Then start the sample:

```sh
./gradlew bootRun
```

At start-up, the sample connects through each DataSource and logs what each one reached. The API
listens on port 8080; Swagger UI is at `http://localhost:8080/swagger-ui.html`.

If a DataSource cannot connect, the sample stops at start-up. For example, `Connection to
<cluster-host>:5439 refused` means that the PostgreSQL Frontend cannot be reached. Check that the
Cluster runs and that its port 5439 is exposed: on minikube, `minikube tunnel` must keep running. Then
run the psql lines of [Check](#check) again.

```sh
B=http://localhost:8080
# one database (SNJ)
curl -s $B/customer-customers/1          # alice, from the sample data
curl -s $B/inventory-items/1             # pen
curl -s -X POST "$B/inventory-items/1/add-stock?qty=5"
# across the databases (PGFE)
curl -s -X POST $B/orders -H 'Content-Type: application/json' \
  -d '{"customer_id":1,"items":[{"item_id":1,"qty":3}]}'
curl -s $B/customers/1/orders
curl -s -X POST $B/orders/<order_id>/cancel
```

`local/try.sh [base-url]` runs a set of these calls and checks the results. It then sends add-stock
and orders for the same item at the same time and checks that the stock and the credit add up. It
ends with `try OK`.

Errors use the same codes as the other samples:

| Code | Meaning | HTTP status |
|---|---|---|
| 9100 | condition not met | 400 |
| 9200 | the transaction may have been committed (commit outcome unknown, or a lost connection) | 500 |
| 9300 | database or transaction failure, after the retries | 500 |
| 9400 | bad request | 400 |
| 9700 | not found | 404 |
| 9800 | credit limit exceeded | 409 |
| 9801 | out of stock | 409 |
| 9802 | order not cancellable | 409 |

## Try it on one machine

`local/local.sh` runs steps 1 to 3 against docker containers on one machine:

- three PostgreSQL 16 containers;
- one ScalarDB Cluster node in standalone mode, with the PostgreSQL Frontend.

It also writes `application-local.properties` for them. You need docker and a ScalarDB Cluster
license:

```sh
export CLUSTER_LICENSE_KEY='<license key>'
export LICENSE_CHECK_CERT_PEM='<license check certificate>'
local/local.sh up                 # containers snjpgfe-*, PostgreSQL Frontend on localhost:15439
./gradlew bootRun                 # in another terminal
local/try.sh                      # ends with "try OK"
local/local.sh down               # removes the containers
```

`local/local.sh` makes the database password at random and keeps it in `local/.local.env`
(mode 600, not in git). It passes the license to the container as environment variables and does not
write it to any file.

## On Oracle

The same sample runs on one Oracle database (19c or later), where the three namespaces are three
schemas. The application's SQL quotes every name (`"customer"."customers"`), so the same statements work
through ScalarDB Native JDBC on Oracle and through the PostgreSQL Frontend.

1. A DBA-level user (on Amazon RDS for Oracle, the master user) and `sqlplus` (Oracle Instant Client).
2. Copy the settings file, open it in an editor and replace every `<...>`:

   ```sh
   cp setup/oracle/db-oracle.env.example setup/oracle/db-oracle.env && chmod 600 setup/oracle/db-oracle.env
   vi setup/oracle/db-oracle.env
   ```

   For example, with the Oracle Database Free container (the host and password are examples):

   ```sh
   export ORA_HOST=db.example.com
   export ORA_PORT=1521
   export ORA_SERVICE=FREEPDB1
   export ORA_USER=system
   export ORA_PASSWORD='change-me'
   export SQLPLUS=sqlplus
   ```

   Then run:

   ```sh
   setup/oracle/setup-db-oracle.sh
   ```

   It creates the schemas and tables with quoted lower-case names (`schema/oracle/tables.sql`), puts in
   the sample data, imports the tables into ScalarDB and runs SNJ's setup, as `setup/setup-db.sh` does.
   It ends with `setup-db-oracle OK`.
3. Add the database to ScalarDB Cluster with `cluster/multi-storage-oracle.properties.example`: three
   storages with the same contact point, and `jdbc.isolation_level=SERIALIZABLE` (Oracle refuses
   REPEATABLE READ). Restart the Cluster.
4. Open `application-local.properties` (step 4 above) in an editor. The three ScalarDB Native JDBC
   URLs are the same Oracle URL, and their users and passwords are the user of step 2 (with the
   PostgreSQL ones left, the sample stops at start-up with `ORA-01017: invalid username/password`).
   The PostgreSQL Frontend's lines do not change: the Cluster reaches Oracle. For example:

   ```properties
   app.datasource.customer.jdbc-url=jdbc:scalardb-native:oracle:thin:@//db.example.com:1521/FREEPDB1
   app.datasource.customer.username=system
   app.datasource.customer.password=change-me
   # the same three lines for inventory and ordering
   ```

   Then start the sample and try it as in step 4 above.

## Notes

- When the same row is updated from both sides at once, the PGFE transactions are usually the ones
  that are retried. SNJ takes the database's row lock and waits. PGFE (Consensus Commit) checks for
  conflicts when it commits, and the one that loses is retried. When an SNJ statement meets a row
  that a ScalarDB transaction is writing, it fails with "a row the statement locks is being written by
  a ScalarDB transaction; roll the transaction back and retry it" (SQLSTATE 40001), and it is retried.
  With many requests on one row, some fail after `retry.max-retries` (2 retries).
- Tables that ScalarDB does not manage can also sit in these databases. SNJ passes statements on them
  through unchanged, inside the same local transaction. The sample does not use any.
- Adding a table to ScalarDB later while applications run:
  1. run `SNJ_NO_WAIT=0 setup/setup-db.sh`, so that SNJ's setup waits before it returns;
  2. let ScalarDB transactions write the new table only after the time the setup prints (60 s later).

  See SNJ's documentation, "Adding a table to ScalarDB while applications run".
- Tested with ScalarDB Cluster 3.20.1 (standalone, in docker), ScalarDB Native JDBC 3.20.0, the
  Schema Loader 3.20.0 and PostgreSQL 16. The Oracle setup and ScalarDB Native JDBC on Oracle were tested
  with Oracle Database Free 23 (in docker).
