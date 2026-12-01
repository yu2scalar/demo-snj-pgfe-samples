package com.example.demo_snj_pgfe_samples.config;

import com.example.demo_snj_pgfe_samples.repository.CustomerCustomersRepository;
import com.example.demo_snj_pgfe_samples.repository.InventoryItemsRepository;
import com.example.demo_snj_pgfe_samples.repository.OrderingOrdersRepository;
import com.example.demo_snj_pgfe_samples.repository.OrderingStatementsRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.resilience.annotation.EnableResilientMethods;

/**
 * Four DataSources, and for each a transaction manager and the repositories (JdbcTemplate).
 *
 * <pre>
 *   customer   jdbc:scalardb-native:postgresql://.../db_customer    ScalarDB Native JDBC   customerTxManager
 *   inventory  jdbc:scalardb-native:postgresql://.../db_inventory   ScalarDB Native JDBC   inventoryTxManager
 *   ordering   jdbc:scalardb-native:postgresql://.../db_ordering    ScalarDB Native JDBC   orderingTxManager
 *   pgfe       jdbc:postgresql://<ScalarDB Cluster>:5439/...         PostgreSQL Frontend    pgfeTxManager
 * </pre>
 *
 * A transaction in one database runs through ScalarDB Native JDBC on that database's DataSource: a
 * local transaction of the database, kept consistent with ScalarDB's transactions on the same rows by
 * the driver. A transaction across the databases runs through the PostgreSQL Frontend of ScalarDB
 * Cluster: one ScalarDB transaction (Consensus Commit) over the three databases, in PostgreSQL's SQL.
 *
 * A service picks a transaction manager with @Transactional(transactionManager = "...") and the
 * repositories of the same DataSource with @Qualifier. The repositories are the same classes for
 * both; each is created once per DataSource it is used on. JdbcTransactionManager (not
 * DataSourceTransactionManager) translates a failed COMMIT into Spring's DataAccessException, e.g. a
 * conflict (40001) into a TransientDataAccessException, which @Retryable runs again.
 *
 * {@code @EnableResilientMethods} turns on @Retryable. The retry wraps the transaction: each attempt
 * is a new transaction.
 */
@Configuration
@EnableResilientMethods
public class DataSourceConfig {

    // ---- DataSources (app.datasource.<name>.* in application.properties: jdbc-url, username, password, ...)

    @Bean
    @ConfigurationProperties("app.datasource.customer")
    public HikariDataSource customerDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    @Bean
    @ConfigurationProperties("app.datasource.inventory")
    public HikariDataSource inventoryDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    @Bean
    @ConfigurationProperties("app.datasource.ordering")
    public HikariDataSource orderingDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    @Bean
    @ConfigurationProperties("app.datasource.pgfe")
    public HikariDataSource pgfeDataSource() {
        return DataSourceBuilder.create().type(HikariDataSource.class).build();
    }

    // ---- Transaction managers: which one a service's @Transactional names is the choice this sample is about

    @Bean // SNJ, db_customer
    public JdbcTransactionManager customerTxManager(@Qualifier("customerDataSource") HikariDataSource ds) {
        return new JdbcTransactionManager(ds);
    }

    @Bean // SNJ, db_inventory
    public JdbcTransactionManager inventoryTxManager(@Qualifier("inventoryDataSource") HikariDataSource ds) {
        return new JdbcTransactionManager(ds);
    }

    @Bean // SNJ, db_ordering
    public JdbcTransactionManager orderingTxManager(@Qualifier("orderingDataSource") HikariDataSource ds) {
        return new JdbcTransactionManager(ds);
    }

    @Bean // PGFE, across the databases
    public JdbcTransactionManager pgfeTxManager(@Qualifier("pgfeDataSource") HikariDataSource ds) {
        return new JdbcTransactionManager(ds);
    }

    // ---- Repositories through ScalarDB Native JDBC: each on the DataSource of its own database

    @Bean
    public CustomerCustomersRepository customersSnj(@Qualifier("customerDataSource") HikariDataSource ds) {
        return new CustomerCustomersRepository(new JdbcTemplate(ds));
    }

    @Bean
    public InventoryItemsRepository itemsSnj(@Qualifier("inventoryDataSource") HikariDataSource ds) {
        return new InventoryItemsRepository(new JdbcTemplate(ds));
    }

    @Bean
    public OrderingOrdersRepository ordersSnj(@Qualifier("orderingDataSource") HikariDataSource ds) {
        return new OrderingOrdersRepository(new JdbcTemplate(ds));
    }

    @Bean
    public OrderingStatementsRepository statementsSnj(@Qualifier("orderingDataSource") HikariDataSource ds) {
        return new OrderingStatementsRepository(new JdbcTemplate(ds));
    }

    // ---- Repositories through the PostgreSQL Frontend: all on the one PGFE DataSource

    @Bean
    public CustomerCustomersRepository customersPgfe(@Qualifier("pgfeDataSource") HikariDataSource ds) {
        return new CustomerCustomersRepository(new JdbcTemplate(ds));
    }

    @Bean
    public InventoryItemsRepository itemsPgfe(@Qualifier("pgfeDataSource") HikariDataSource ds) {
        return new InventoryItemsRepository(new JdbcTemplate(ds));
    }

    @Bean
    public OrderingOrdersRepository ordersPgfe(@Qualifier("pgfeDataSource") HikariDataSource ds) {
        return new OrderingOrdersRepository(new JdbcTemplate(ds));
    }

    @Bean
    public OrderingStatementsRepository statementsPgfe(@Qualifier("pgfeDataSource") HikariDataSource ds) {
        return new OrderingStatementsRepository(new JdbcTemplate(ds));
    }
}
