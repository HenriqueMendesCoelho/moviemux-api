package com.moviemux.collectionintegrations;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

class CollectionDiscordBackfillPersistenceIT {
  private String url,user,password,schema;

  @Test void historicalRoundPreviewAndQueueReuseSafeDeliveryLifecycle() throws SQLException {
    url=System.getenv("TEST_DATABASE_URL");
    if(url==null||!url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
      throw new IllegalStateException("Disposable loopback PostgreSQL required");
    user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");
    password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
    schema="discord_history_test_"+UUID.randomUUID().toString().replace("-","");
    try(var conn=DriverManager.getConnection(url,user,password);var statement=conn.createStatement()){
      statement.execute("create schema "+schema);
    }
    Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
        .createSchemas(false).cleanDisabled(true).load().migrate();
    var source=new DriverManagerDataSource(url,user,password) {
      @Override public Connection getConnection() throws SQLException {
        Connection conn=super.getConnection();
        conn.setSchema(schema);
        return conn;
      }
    };
    new CollectionDiscordBackfillScenario(new JdbcTemplate(source),
        new TransactionTemplate(new DataSourceTransactionManager(source))).run();
  }

  @AfterEach void disposeOnlyOwnedSchema() throws SQLException {
    if(schema!=null) try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){
      s.execute("drop schema "+schema+" cascade");
    }
  }
}
