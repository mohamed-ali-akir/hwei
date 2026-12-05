package dev.hwei.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Pour les tests du mode démo : une base {@code hwei_demo} à part dans le PostgreSQL embarqué
 * (le mode démo refuse toute autre base, et la vide à chaque remise à zéro).
 */
public class DemoDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    public static final String DATABASE = "hwei_demo";

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        createDatabaseIfMissing();
        TestPropertyValues.of(
                "spring.datasource.url=" + EmbeddedDatabase.get().getJdbcUrl("postgres", DATABASE),
                "spring.datasource.username=postgres",
                "spring.datasource.password=postgres"
        ).applyTo(context.getEnvironment());
    }

    private static synchronized void createDatabaseIfMissing() {
        try (Connection connection = DriverManager.getConnection(EmbeddedDatabase.jdbcUrl(), "postgres", "postgres");
             Statement statement = connection.createStatement()) {
            try (ResultSet exists = statement.executeQuery("select 1 from pg_database where datname = '" + DATABASE + "'")) {
                if (exists.next()) {
                    return;
                }
            }
            statement.execute("create database " + DATABASE);
        } catch (SQLException e) {
            throw new IllegalStateException("Impossible de créer la base de démo", e);
        }
    }
}
