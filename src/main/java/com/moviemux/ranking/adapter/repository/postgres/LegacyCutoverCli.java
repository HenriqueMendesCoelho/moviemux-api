package com.moviemux.ranking.adapter.repository.postgres;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintStream;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Explicit operator-only process. No Spring Boot application context, scheduled task, HTTP server,
 * outbound integrations, automatic fence, or automatic application of a freshly generated plan.
 */
public final class LegacyCutoverCli {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String ACK = "BACKUP_VERIFIED_AND_READERS_WRITERS_DRAINED";

  private LegacyCutoverCli() {}

  public static void main(String[] args) {
    try {
      run(args, System.getenv(), System.out);
    } catch (Exception failure) {
      String message = failure.getMessage();
      System.err.println(message != null && message.matches("(cutover|migration)\\.[a-z_]+")
          ? message : "cutover.operation_failed");
      System.exit(2);
    }
  }

  public static void run(String[] args, Map<String, String> env, PrintStream output) throws Exception {
    if (args.length == 1 && args[0].equals("--help")) {
      output.println("MovieMux legacy cutover operator: status | fence | preview | apply | import-discord");
      output.println("See docs/legacy-collections-cutover-checklist.md for required environment and maintenance proof.");
      return;
    }
    if (args.length != 1 || !Set.of("status", "fence", "preview", "apply", "import-discord").contains(args[0]))
      throw new IllegalArgumentException("cutover.invalid_action");
    String action = args[0];
    String jdbcUrl = required(env, "MOVIEMUX_CUTOVER_JDBC_URL");
    String database = required(env, "MOVIEMUX_CUTOVER_EXPECTED_DATABASE");
    String schema = required(env, "MOVIEMUX_CUTOVER_SCHEMA");
    String operatorRole = required(env, "MOVIEMUX_CUTOVER_OPERATOR");
    if (!jdbcUrl.startsWith("jdbc:postgresql:") || !schema.matches("[A-Za-z_][A-Za-z0-9_]{0,62}"))
      throw new IllegalArgumentException("cutover.invalid_target");
    var source = new DriverManagerDataSource(jdbcUrl, operatorRole,
        required(env, "MOVIEMUX_CUTOVER_PASSWORD"));
    source.setSchema(schema);
    var jdbc = new JdbcTemplate(source);
    var target = jdbc.queryForMap("select current_database() as db, current_schema() as schema, current_user as actor, session_user as login");
    if (!database.equals(target.get("db")) || !schema.equals(target.get("schema"))
        || !operatorRole.equals(target.get("actor")) || !operatorRole.equals(target.get("login")))
      throw new IllegalStateException("cutover.target_mismatch");
    var versions = jdbc.queryForList("select version from flyway_schema_history where success order by installed_rank", String.class);
    if (!versions.equals(java.util.stream.IntStream.rangeClosed(1,OfflineLegacyRankingMigration.REVIEWED_SCHEMA_VERSION).mapToObj(Integer::toString).toList())
        || jdbc.queryForObject("select count(*) from flyway_schema_history where not success", Long.class) != 0)
      throw new IllegalStateException("cutover.schema_version_mismatch");

    if (action.equals("status")) {
      var phase = jdbc.queryForObject("select phase from legacy_board_cutover where singleton", String.class);
      output.println(JSON.writeValueAsString(Map.of("phase", phase, "schemaVersion", OfflineLegacyRankingMigration.REVIEWED_SCHEMA_VERSION)));
      return;
    }
    if (!ACK.equals(env.get("MOVIEMUX_CUTOVER_MAINTENANCE_ACK")))
      throw new IllegalStateException("cutover.maintenance_required");
    UUID owner = uuid(env, "MOVIEMUX_CUTOVER_OWNER_ID");
    UUID collection = uuid(env, "MOVIEMUX_CUTOVER_COLLECTION_ID");
    if (owner.equals(collection)) throw new IllegalArgumentException("cutover.invalid_binding");
    int bound;
    try { bound = Integer.parseInt(required(env, "MOVIEMUX_CUTOVER_MAX_SOURCE_ROWS")); }
    catch (NumberFormatException invalid) { throw new IllegalArgumentException("cutover.invalid_bound"); }
    Set<String> runtime;
    try {
      runtime = Set.of(required(env, "MOVIEMUX_CUTOVER_RUNTIME_ROLES").split(",", -1));
    } catch (IllegalArgumentException invalid) {
      throw new IllegalArgumentException("cutover.invalid_runtime_roles");
    }
    if (runtime.contains(operatorRole)) throw new IllegalStateException("cutover.operator_is_runtime");
    var migration = new OfflineLegacyRankingMigration(source, bound, runtime);
    switch (action) {
      case "fence" -> {
        migration.fence(owner, collection, true);
        output.println(JSON.writeValueAsString(Map.of("phase", "FENCED")));
      }
      case "preview" -> output.println(JSON.writeValueAsString(migration.preview(owner, collection)));
      case "apply" -> {
        OfflineLegacyRankingMigration.Plan plan;
        try { plan = JSON.readValue(required(env, "MOVIEMUX_CUTOVER_PLAN"), OfflineLegacyRankingMigration.Plan.class); }
        catch (Exception invalid) { throw new IllegalArgumentException("cutover.invalid_reviewed_plan"); }
        if (!owner.equals(plan.ownerId()) || !collection.equals(plan.rankingId()))
          throw new IllegalArgumentException("cutover.plan_binding_mismatch");
        output.println(JSON.writeValueAsString(migration.apply(plan, true)));
      }
      case "import-discord" -> {
        var imported = new LegacyDiscordIntegrationImport(source).execute(owner, collection,
            required(env, "MOVIEMUX_COLLECTION_INTEGRATION_KEY"), required(env, "DISCORD_WEBHOOK_URL"));
        output.println(JSON.writeValueAsString(Map.of("configured", true, "messages", imported)));
      }
      default -> throw new IllegalArgumentException("cutover.invalid_action");
    }
  }

  private static String required(Map<String, String> env, String key) {
    String value = env.get(key);
    if (value == null || value.isBlank()) throw new IllegalArgumentException("cutover.missing_configuration");
    return value;
  }

  private static UUID uuid(Map<String, String> env, String key) {
    try {
      String value = required(env, key);
      UUID id = UUID.fromString(value);
      if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
      return id;
    }
    catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("cutover.invalid_binding"); }
  }
}
