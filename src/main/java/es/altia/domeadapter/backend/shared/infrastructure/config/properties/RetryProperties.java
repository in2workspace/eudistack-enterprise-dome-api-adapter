package es.altia.domeadapter.backend.shared.infrastructure.config.properties;

import jakarta.validation.constraints.Email;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "retry")
@Validated
public record RetryProperties(
        LabelUpload labelUpload
) {
    @ConstructorBinding
    public RetryProperties(LabelUpload labelUpload) {
        this.labelUpload   = labelUpload;
    }

    @Validated
    public record LabelUpload(
            @Email String certifierEmail,
            @Email String marketplaceEmail
    ) {
    }
}
