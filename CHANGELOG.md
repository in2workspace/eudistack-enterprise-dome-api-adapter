## [Unreleased]

## [0.1.1] - 2026-12-17

### Fixed

- **EUD-399 — `iat` y `exp` del `client_assertion` en segundos**: el `client_assertion` y la presentación que el adaptador envía al Verifier para obtener su token de sistema llevaban `iat`, `nbf` y `exp` en milisegundos, y un JWT los lleva en segundos (RFC 7519 §2, `NumericDate`). El Verifier con EUD-399 exige `exp - iat` de 5 minutos como máximo e `iat` no futuro, y rechazaría las de este adaptador. Hay que desplegar esta versión antes que ese Verifier.

## [0.1.0] - 2026-12-09

### Added

- **EUD-392 — un adaptador para varios entornos de DOME (multi-tenant)**: una sola instancia atiende `dome` (SBX) y `dome-dev2` (DEV2) con la configuración de cada uno. El tenant de cada petición sale de la cabecera `X-Tenant` que pone la distribución de CloudFront de cada tenant, nunca del `Host`: sin cabecera o con un valor mal formado responde `400` y con un tenant que el adaptador no atiende, `404` (`problem+json`); `/health`, `/prometheus` y `/springdoc` no lo necesitan. Cada tenant tiene su Issuer, su Verifier, su identidad de máquina (`did:key`, clave privada y LEARCredentialMachine) y sus destinatarios de los avisos de reintentos, en `app.tenants.<slug>` (YAML de EFS; la clave, por *placeholder* desde SSM). Todo se valida al arrancar, salvo los destinatarios de los avisos, que siguen siendo opcionales.
- Migración `V3`: columna `tenant_id` en `dome_adapter.procedure_retry`. Las filas que ya existían pasan al tenant heredado (`APP_LEGACY_TENANT`, por defecto `dome`) y se añade la clave única `(tenant_id, credential_id, action_type)`. La clave antigua `(credential_id, action_type)` y el valor por defecto de `tenant_id` se mantienen para que una imagen anterior siga funcionando si hay que volver atrás; una migración posterior los quitará.
- Con `app.tenants`, el tenant heredado (`app.legacy-tenant`) debe estar en el mapa: si no, el servicio no arranca, porque nadie reintentaría sus filas.
- `AdapterIdentityProperties` ya no imprime la clave privada ni la credencial en `toString`.
- Test de repositorio contra PostgreSQL real (Testcontainers, `org.testcontainers:postgresql` en test): migración de filas antiguas y aislamiento entre dos tenants.

### Changed

- Sin `app.tenants` el adaptador funciona como antes, con un solo tenant (`app.legacy-tenant`, por defecto `dome`) construido con las variables actuales: DEV y PRO no cambian su configuración.
- Un token solo se acepta si su `iss` es el Verifier o el Issuer del tenant de la petición: un token de otro entorno de DOME da `401` aunque lo firme el mismo Verifier de STG. Las claves del Verifier (JWKS) se guardan por `jwks_uri`, no en un único campo.
- Un solo `WebClient` con URL absolutas por tenant en lugar de los clientes con URL base fija del Issuer y del Verifier. `JWTService.generateJWT` recibe la clave del tenant; `CryptoConfig` desaparece y `CryptoComponent` guarda una clave por tenant.
- El planificador de reintentos recorre los tenants uno detrás de otro, cada uno con su contexto; el fallo de uno no para a los demás. Todas las consultas de reintentos filtran por tenant.
- El idioma de los correos sigue siendo global (`app.default-lang`).

### Fixed

- La subida inicial de la credencial de etiqueta, que corre fuera de la petición, conserva el tenant de la petición. Sin ello no sabría con qué identidad, reintentos y correos trabajar.

## [0.0.10] - 2026-11-18

### Fixed

- **EUD-268 — un solo modo de entrega en la credencial de etiqueta**: el emisor 3.15.0 acepta un solo modo en `delivery` y responde `400 invalid_delivery_mode` a una lista. El valor por defecto de la etiqueta (`email,direct`) hacía fallar toda emisión de `gx:LabelCredential`. Ahora la etiqueta se envía siempre como `direct`, aunque DOME indique otro modo: el adaptador necesita la credencial firmada para subirla a `response_uri`. Para el resto de esquemas se reenvía el `delivery` de DOME sin cambios (por defecto, `email`); si DOME envía una lista, el `400` del emisor vuelve a DOME.
- Deja de llegar el correo del emisor con la oferta para guardar la etiqueta en una wallet, que salía de la vía `email`. El correo de «certificación subida» que el adaptador envía a la misma dirección no cambia.

### Removed

- El valor por defecto `email,direct` del constructor de `IssuerPreSubmittedCredentialDataRequest`, que no se usaba.
- Los tests de `IssuerCoreClient` para respuestas híbridas y `207`, que el emisor ya no devuelve.

## [0.0.9] - 2026-11-16

### Changed

- Publicación de una nueva imagen en ECR sin cambios funcionales: incremento de versión para disparar el workflow `cd-dev` tras la migración a los workflows TBD.

## [0.0.8] - 2026-09-04

### Changed

- **Tech debt: `IssuerCoreClient` limpieza menor** (`docs/_shared/reference/tech-debt-register.md` TDG-4/TDG-5 de `eudistack-platform-dev`): eliminado el campo `ObjectMapper` sin uso, y el test `IssuerCoreClientPortTest.java` renombrado a `IssuerCoreClientTest.java` para coincidir con la clase que declara (`IssuerCoreClientTest`) — la regla `ArchUnit` `testClassesShouldResideInTheSamePackageAsImplementation` exige que el nombre de la clase de test empareje con una clase real de su mismo paquete, y `IssuerCoreClientPort` (la interfaz) vive en el paquete padre, no en este.


### Added

- **EUD-38 — inventario CycloneDX y gate de licencias**: el repositorio genera su inventario CycloneDX 1.6 en cada construcción, lo publica como activo de cada release (`sbom-v<version>.cdx.json`, comprobando que la versión del inventario coincide con la del artefacto) y evalúa cada pull request contra la lista de licencias admitidas (`.github/license-policy.json`, transcripción de `conv-quality-security-gates.md` §16.1). El evaluador y su suite de tests viven en `.github/scripts/`, sin dependencias de terceros y sin depender de ningún otro repositorio. Guía operativa: `docs/_shared/guides/license-gate-and-sbom.md` en `eudistack-platform-dev`.

### Changed

- **`net.jcip:jcip-annotations` excluida de `bitcoinj-core`**: no declara ninguna licencia, así que no hay derecho de distribución que invocar, y sus anotaciones son de retención `CLASS` — la JVM no las busca en ejecución.

### Fixed

- **EUD-168 — traducción del envelope `responses[]` del Issuer en `IssuerCoreClient`**: el Issuer cambió el body de emisión de un formato plano a un envelope por canal (`responses[]`, EUD-167 D-5/D-6); `IssuerCoreClient` seguía deserializando contra el formato antiguo, así que toda emisión directa de `gx:LabelCredential` (`delivery=email,direct` por defecto) leía un `signedCredential` nulo y fallaba pese a que el Issuer había emitido correctamente. `IssuanceResponse` no cambia de forma — es también el contrato legacy v2.x propio del adaptador hacia DOME (`LegacyIssuanceController` lo serializa verbatim) — la traducción queda confinada a `IssuerCoreClient`. Ver `docs/EUD-33-entrega-credenciales-delivery/EUD-167/spec-deltas.md` D-7 en `eudistack-platform-dev`.

### Removed

- `io.github.novacrypto:Base58:2022.01.17` (GPL-3.0), **declarada pero nunca importada**: el código usa `org.bitcoinj.base.Base58` (Apache-2.0). Era el mismo componente copyleft fuerte que EUD-219 retiró de emisión y verificación, y sobrevivía aquí porque este repositorio quedó fuera de aquel alcance.

## Changed (2026-06-16)
- Improved GDPR compliance by reducing PII logging.

## [0.0.6] - 2026-06-10
### Changed
- Configured the application base path through Spring WebFlux using `spring.webflux.base-path`.
- Removed `vci/` from the legacy issuance endpoint paths so the prefix is provided by the application context path.

## [0.0.5] - 2026-06-02
### Changed
- Set Flyway username and password using a common env var with R2DBC config to avoid duplication.

## [0.0.4] - 2026-06-02
### Changed
- Set the identity JWT credential env var via config file instead of env vars to avoid issues with env var length limits.

## [0.0.3] - 2026-06-02
### Changed
- This upgrade was performed to update ci/cd pipelines and activate them, it doesn't include significant code changes.

## [0.0.2] - 2026-05-22

### Changed
- Simplified SMTP-related env vars to make them similar to the Issuer Core config.

### [0.0.1] - 2026-05-19

### Added
- Added new `last_error` and `issued_by` columns for procedure retry table.

### Changed
- Changed the name of env var `ISSUER_DOME_ADAPTER_ENABLED` to `DOME_ADAPTER_ENABLED`.

## [0.0.0] - 2026-05-04

### Added
- Initial release of the project. This version includes the basic structure and setup for the application, along with initial features and functionalities, including the issuance endpoint for label credentials issuance.
- Added issuance for Employee and Machine credentials.