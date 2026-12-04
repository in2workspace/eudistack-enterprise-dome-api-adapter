package es.altia.domeadapter.backend.shared.infrastructure.config.properties;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.URL;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Map;

/**
 * {@code verifierUrl} and {@code issuerUrl} are only required in legacy single-tenant mode, when
 * {@code tenants} is empty; {@code TenantSettingsRegistry} validates them (EUD-392 P-13).
 */
@ConfigurationProperties(prefix = "app")
@Validated
public record AppProperties(
        @URL String verifierUrl,
        @URL String issuerUrl,
        @NotBlank String defaultLang,
        @NotBlank String configSource,
        boolean domeAdapterEnabled,
        @Valid Mail mail,
        String legacyTenant,
        Map<String, TenantProperties> tenants
) {
    public record Mail(
            @NotBlank @Email String from
    ) {
    }
}
