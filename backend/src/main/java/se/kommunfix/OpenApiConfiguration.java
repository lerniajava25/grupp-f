package se.kommunfix;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Title and description of the OpenAPI document (/v3/api-docs). Swagger UI: /swagger-ui.html, for
 * trying the API locally without a frontend.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    @Bean
    OpenAPI kommunFixOpenApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("KommunFix API")
                                .version("v1")
                                .description(
                                        "Citizen issue reporting. Try POST /api/images/analyze with"
                                                + " a test image (no people or licence plates)."));
    }
}
