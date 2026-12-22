# Runbook: Migración de los reintentos de entrega de credenciales de etiqueta (Issuer legacy de DOME → adaptador)

| Campo | Valor |
|---|---|
| **Origen** | Issuer legacy del entorno de DOME que se migra (`in2-issuer-core-api` 2.2.23; SBX, DEV2, PRD…) · tabla `issuer.procedure_retry` |
| **Destino** | Adaptador DOME de EUDIStack (0.1.0 o superior, multi-tenant) · tabla `dome_adapter.procedure_retry`, filas del tenant de destino (`tenant_id` = `<tenant>`; p. ej. `dome` para PRD de DOME, `dome-dev2` para DOME DEV2) |
| **Scripts** | `procedure-retry/00_export_source.sql` … `06_drop_staging.sql` (solo `psql`, 13 o superior) |
| **Revisión** | 1.4 · 2026-12-23 — correcciones de la revisión: `migrated` guarda el tenant y el rollback ya no vacía el registro (se detiene si el tenant no coincide); reinicio del adaptador, que afecta a todos los tenants; no ensayar en local con el adaptador en marcha; causa conocida de `empty_target.sql` distinto de 0 en `dome` (V3) |
|  | 1.3 · 2026-12-22 — genérico para cualquier entorno de DOME y tenant de destino (`-v tenant=<tenant>`); `empty_target.sql` solo cuenta: si el tenant ya tiene reintentos, la migración se detiene |
|  | 1.2 · 2026-12-11 — comprobación del destino con `empty_target.sql`; *keepalives* en la conexión |
|  | 1.1 · 2026-12-04 — un solo adaptador para varios tenants: las filas llevan `tenant_id` y los scripts 02 a 05 piden `-v tenant` (EUD-392, P-14) |
|  | 1.0 · 2026-12-03 — primera versión (EUD-392, DOME DEV2) |

---

## 1. Contexto

En los entornos de DOME no hay adaptador: el propio Issuer legacy entrega cada credencial de etiqueta (LabelCredential) a la `responseUri` del solicitante y, si la entrega falla, la guarda en `issuer.procedure_retry` y la reintenta cada 12 horas durante 14 días, con correos al usuario, al certificador y al marketplace. En EUDIStack esa función es del adaptador, con la misma lógica y una tabla casi igual. Migrar los reintentos permite que las entregas pendientes del entorno de origen sigan reintentándose desde EUDIStack.

Diferencias entre las dos tablas:

| Origen | Destino | Migración |
|---|---|---|
| `id`, `action_type`, `status`, `attempt_count`, `last_attempt_at`, `first_failure_at`, `payload` | Iguales | Se copian. `first_failure_at` se conserva: el plazo de 14 días **no** se reinicia |
| `procedure_id` (clave junto con `action_type`) | `credential_id` (clave junto con `action_type`) | `credential_id` = `payload.credentialId` sin el prefijo `urn:uuid:` (el Issuer legacy lo toma del `id` de la VC) |
| — | `last_error`, `issued_by` | `NULL`: el Issuer legacy no los guardaba |

El `payload` lleva todo lo necesario para repetir la entrega (`responseUri`, credencial firmada, correo, especificación de producto): el reintento no depende de que la emisión esté migrada al Issuer de EUDIStack.

---

## 2. Archivos

| Archivo | Dónde se ejecuta | Qué hace |
|---|---|---|
| `empty_target.sql` | BD del adaptador destino (solo lectura) | Antes de todo: cuenta los reintentos del tenant (solo los de ese tenant) |
| `00_export_source.sql` | BD del Issuer de origen (solo lectura) | Exporta `procedure_retry.csv` y muestra recuentos por estado |
| `01_load_staging.sql` | BD del adaptador destino | Crea `migration_procedure_retry.procedure_retry_old`, carga el CSV y calcula `credential_id` y `problem` |
| `02_validate.sql` | BD del adaptador destino (solo lectura) | Filas que no se migrarán y qué hará el adaptador con las demás |
| `03_migrate.sql` | BD del adaptador destino | Inserta en `dome_adapter.procedure_retry` en una transacción; registra los `id` en `migration_procedure_retry.migrated` |
| `04_reconcile.sql` | BD del adaptador destino (solo lectura) | Recuentos por estado y diferencias campo a campo |
| `05_rollback.sql` | BD del adaptador destino | Borra solo las filas migradas |
| `06_drop_staging.sql` | BD del adaptador destino | Borra el esquema de staging |

`procedure_retry.csv` contiene correos y credenciales firmadas: `.gitignore` lo excluye y se borra al terminar.

---

## 3. Prerrequisitos

- [ ] Adaptador 0.1.0 o superior desplegado, con el tenant de destino configurado y Flyway aplicado hasta `V3` (existe `dome_adapter.procedure_retry.tenant_id`). Una sola instancia atiende varios tenants y cada uno solo reintenta sus filas; los scripts 02 a 05 reciben el tenant con `-v tenant=<tenant>` y fallan sin él.
- [ ] Correos de aviso configurados en la instancia (`RETRY_LABEL_UPLOAD_CERTIFIER_EMAIL`, `RETRY_LABEL_UPLOAD_MARKETPLACE_EMAIL`).
- [ ] Acordado con DOME el momento del corte y cómo se para el planificador del Issuer de origen (sección 4.1).
- [ ] Avisados el certificador, el marketplace y QA de los correos que llegarán tras la migración (sección 6).
- [ ] Acceso de lectura a la BD del Issuer de origen y de escritura a la del adaptador. Cadenas de conexión en `SOURCE_DATABASE_URL` y `TARGET_DATABASE_URL`; en la del RDS, *keepalives* (`&keepalives=1&keepalives_idle=30&keepalives_interval=10&keepalives_count=3`), que corta las conexiones inactivas.
- [ ] Sin reintentos del tenant en el destino:
  ```bash
  psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f <ruta>/procedure-retry/empty_target.sql
  ```
  Debe dar 0. **Si no es 0, la migración se detiene** y se investiga de dónde salen esas filas: estos scripts no vacían el destino.

  **Causa conocida, tenant `dome`:** la migración `V3` del adaptador (0.1.0) asignó a `dome` (`APP_LEGACY_TENANT`, por defecto `dome`) todos los reintentos que ya tenía la instancia. Donde el adaptador ya atendía a `dome`, el recuento de `dome` puede no ser 0 aunque nadie haya migrado nada: son reintentos propios del adaptador de ese entorno. No se deshacen con el rollback de este runbook. Si se migra con ellos, lo deciden la DM y el Tech Lead (la importación se salta los que repiten credencial y acción).
- [ ] **Ensayo en local: el adaptador local parado** (o sin el tenant en su configuración) mientras dure. Con él en marcha, a los 2 minutos reintentaría las entregas migradas contra el marketplace configurado y enviaría correos al usuario, al certificador y al marketplace.

---

## 4. Paso a paso

Todos los comandos se ejecutan desde la carpeta donde estará el CSV, con la ruta de los scripts (`<ruta>/procedure-retry/…`). `<tenant>` es el tenant de destino (p. ej. `dome` o `dome-dev2`).

### 4.1 Parar los reintentos en el origen

Si el Issuer de origen sigue reintentando después de la exportación, el mismo envío se repite desde los dos sistemas, con correos duplicados. El planificador no se puede desactivar por configuración (se ejecuta cada 12 horas, a contar desde el arranque del Issuer). Opciones, a acordar con DOME:

- **Issuer de origen parado** durante la ventana de corte (lo habitual: en el corte el tráfico pasa a EUDIStack). Exportar después de pararlo.
- **El Issuer de origen sigue en marcha** (p. ej. hasta que DOME valide): exportar y, en la misma sesión, cerrar en el origen los pendientes exportados, con el acuerdo de DOME y por quien administre ese entorno:

  ```sql
  UPDATE issuer.procedure_retry
     SET status = 'COMPLETED'
   WHERE status = 'PENDING'
     AND first_failure_at <= '<instante de la exportación>';
  ```

  El Issuer legacy solo reintenta las filas `PENDING`, y un `UPDATE` directo no envía correos. Anotar en el registro de la migración que esas filas se cerraron por la migración, no por una entrega.

### 4.2 Exportar del origen

```bash
psql "$SOURCE_DATABASE_URL" -v ON_ERROR_STOP=1 -f <ruta>/procedure-retry/00_export_source.sql
```

Anotar los recuentos por estado: el total debe coincidir con las líneas de `procedure_retry.csv` menos la cabecera. `pending_over_14_days` son pendientes que el adaptador agotará en su primera ejecución (sección 6).

### 4.3 Cargar el staging

```bash
psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -f <ruta>/procedure-retry/01_load_staging.sql
```

Los recuentos por estado deben coincidir con los del paso 4.2. Re-ejecutable.

### 4.4 Validar

```bash
psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f <ruta>/procedure-retry/02_validate.sql
```

1. **Filas que no se migrarán.** Lo esperado es ninguna. Motivos posibles:

   | Motivo | Qué significa | Qué hacer |
   |---|---|---|
   | `payload no es JSON` | Fila corrupta en el origen | Revisar en el origen; sin payload no se puede reintentar |
   | `credentialId no es un UUID` | La VC tenía un `id` que no es un UUID | Revisar; el adaptador solo admite UUID |
   | `payload sin responseUri o signedCredential` | No hay a dónde ni qué entregar | Revisar en el origen |
   | `action_type desconocido` / `status desconocido` | Valor que el adaptador no conoce | Revisar; el adaptador fallaría al leer la fila |
   | `credencial repetida en el origen` | Dos procedimientos con la misma credencial; el destino admite una fila por credencial | Decidir cuál se conserva y migrarla a mano, o aceptar perderlas |
   | `ya existe en el destino` | El adaptador ya tiene esa credencial (o la migración ya se ejecutó) | Ninguna si es una re-ejecución |

2. **Efecto previsto** de lo que sí se migra (sección 6).

### 4.5 Migrar

```bash
psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f <ruta>/procedure-retry/03_migrate.sql
```

Una transacción. Por defecto migra los `PENDING` y, como historial, los `COMPLETED` y `RETRY_EXHAUSTED` (el adaptador no hace nada con ellos). Con `-v only_pending=1`, solo los `PENDING`. Re-ejecutable: lo que ya está en el destino se omite.

### 4.6 Reconciliar

Justo después de migrar, antes de que el adaptador reintente (cambiaría estados e intentos):

```bash
psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f <ruta>/procedure-retry/04_reconcile.sql
```

`migrated` + `not_migrated` = `source` en cada estado; `not_migrated` debe coincidir con las filas del paso 4.4 (más el historial, si se usó `only_pending`). `mismatches` = 0.

### 4.7 Puesta en marcha

El adaptador procesa los reintentos 2 minutos después de arrancar y después cada 12 horas. Para que la primera ejecución sea en un momento controlado (con el certificador y el marketplace avisados), reiniciar la instancia tras migrar; si no, se procesarán en su siguiente ejecución.

**El reinicio afecta a todos los tenants:** una sola instancia atiende a todos los tenants de DOME del entorno. Según cómo se reinicie, `/vci` puede dejar de responder un momento para todos, y a los 2 minutos procesa los reintentos pendientes de todos, no solo los migrados. Hacerlo en un momento pactado y avisar a los demás tenants si hace falta.

---

## 5. Validación posterior

En los registros del adaptador, tras la primera ejecución: `[RETRY] [RetryScheduler] Completed scheduled retry processing`, sin `ERROR during scheduled retry processing`, y una línea `[SCHEDULER]` por cada pendiente migrado.

```sql
SELECT status, COUNT(*) FROM dome_adapter.procedure_retry GROUP BY status;
```

Los pendientes migrados pasan a `COMPLETED` (entregados), siguen `PENDING` con `attempt_count` + 1 y `last_error` relleno (falló) o pasan a `RETRY_EXHAUSTED` (más de 14 días).

---

## 6. Efectos de la migración

En la primera ejecución del adaptador tras migrar:

| Filas migradas | Qué hace el adaptador | Correos |
|---|---|---|
| `PENDING` de menos de 14 días | Reintenta la entrega | Si sale bien: al usuario, al certificador y al marketplace |
| `PENDING` de más de 14 días | Reintenta y, si falla, las marca `RETRY_EXHAUSTED` | De agotamiento: al usuario, al certificador y al marketplace |
| `COMPLETED`, `RETRY_EXHAUSTED` | Nada | Ninguno |

Lo normal es que no haya pendientes de más de 14 días: el Issuer de origen los agota con la misma regla. Si los hay, su planificador no se estaba ejecutando: confirmar con DOME antes de migrarlos (`02_validate.sql` los cuenta como `reintenta y agota`).

---

## 7. Rollback

```bash
psql "$TARGET_DATABASE_URL" -v ON_ERROR_STOP=1 -v tenant=<tenant> -f <ruta>/procedure-retry/05_rollback.sql
```

Borra solo las filas que migró `03_migrate.sql` para ese tenant (las de `migration_procedure_retry.migrated`, que guarda el tenant de cada una); las que el adaptador creó por su cuenta no se tocan. Si `migrated` tiene filas de otro tenant, se detiene sin tocar nada: comprobar `-v tenant`. Solo quita del registro las filas que ha borrado, así que se puede repetir; `still_in_migrated` debe acabar en 0. Las entregas y los correos que el adaptador ya haya hecho no se deshacen. Si en el origen se cerraron los pendientes (sección 4.1), volver a abrirlos allí es decisión de DOME.

---

## 8. Al terminar

- Cuando la migración esté validada y ya no haga falta el rollback: `06_drop_staging.sql`.
- Borrar `procedure_retry.csv`.

```
[ ] 0. psql destino → empty_target.sql      <- 0; si no, detener e investigar
[ ] 1. Parar reintentos en el origen (4.1)
[ ] 2. psql origen  → 00_export_source.sql   <- CSV + recuentos
[ ] 3. psql destino → 01_load_staging.sql    <- recuentos = paso 2
[ ] 4. psql destino → 02_validate.sql        <- ninguna fila descartada (o aceptadas)
[ ] 5. psql destino → 03_migrate.sql         <- una transacción
[ ] 6. psql destino → 04_reconcile.sql       <- mismatches = 0
[ ] 7. Reiniciar la instancia del adaptador y revisar la primera ejecución (4.7, 5)
[ ] 8. psql destino → 06_drop_staging.sql; borrar el CSV
```
