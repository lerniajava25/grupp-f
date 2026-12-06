package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * The backend in Docker (docker-compose.yml, profile "app") reaches PostGIS: inside the compose
 * network the database host is "db" (not localhost) on its container port 5432, the credentials
 * come from .env, and the backend only starts once the database is healthy.
 */
class ComposeBackendDatabaseTest {

    private Map<String, Object> services;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void readCompose() throws IOException {
        Path compose = Path.of("..").resolve("docker-compose.yml");
        if (!Files.exists(compose)) {
            compose = Path.of("docker-compose.yml");
        }
        Map<String, Object> root = new Yaml().load(Files.readString(compose));
        services = (Map<String, Object>) root.get("services");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> section(String service, String key) {
        Map<String, Object> definition = (Map<String, Object>) services.get(service);
        assertThat(definition).as("service %s", service).isNotNull();
        Map<String, Object> value = (Map<String, Object>) definition.get(key);
        assertThat(value).as("%s.%s", service, key).isNotNull();
        return value;
    }

    @Test
    void theBackendConnectsToTheDbServiceNotLocalhost() {
        Map<String, Object> environment = section("backend", "environment");

        assertThat(environment.get("SPRING_DATASOURCE_URL"))
                .isEqualTo("jdbc:postgresql://db:5432/${POSTGRES_DB:-kommunfix}");
        assertThat(environment.get("POSTGRES_USER")).isEqualTo("${POSTGRES_USER:-kommunfix}");
        assertThat((String) environment.get("POSTGRES_PASSWORD"))
                .startsWith("${POSTGRES_PASSWORD:?");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theBackendStartsOnlyWhenTheDatabaseIsHealthy() {
        Map<String, Object> dependsOn = section("backend", "depends_on");
        Map<String, Object> db = (Map<String, Object>) dependsOn.get("db");

        assertThat(db).as("backend depends_on db").isNotNull();
        assertThat(db.get("condition")).isEqualTo("service_healthy");
        assertThat(section("db", "healthcheck")).containsKey("test");
    }
}
