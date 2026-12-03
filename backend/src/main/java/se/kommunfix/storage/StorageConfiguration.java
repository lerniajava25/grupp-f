package se.kommunfix.storage;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Spring wiring for object storage (Garage via the S3 API). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(StorageProperties.class)
class StorageConfiguration {

    @Bean(destroyMethod = "close")
    S3Client storageS3Client(StorageProperties properties) {
        return StorageClients.s3Client(properties);
    }

    @Bean(destroyMethod = "close")
    S3Presigner storagePresigner(StorageProperties properties) {
        return StorageClients.presigner(properties);
    }

    @Bean
    StorageService storageService(
            S3Client s3, S3Presigner presigner, StorageProperties properties) {
        return new StorageService(s3, presigner, properties);
    }
}
