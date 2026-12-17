# AGENTS.md — Guía para agentes en Faro

Este documento resume cómo está construido Faro, qué reglas no se deben romper y cómo trabajar
(compilar, probar, verificar en emulador, documentar y publicar) sin perder tiempo ni introducir
regresiones. Está pensado para cualquier agente o desarrollador que toque este repositorio.

## 1. Contexto rápido

- **Producto:** Faro, app Android nativa de finanzas personales en español.
- **Paquete:** `com.faro.finanzas` (debug: `com.faro.finanzas.debug`).
- **Versión actual:** `1.0.0` / `versionCode 1`.
- **Stack:** Kotlin 2.1.21, Jetpack Compose Material 3 (BOM 2025.06.00), AGP 8.13.0, Gradle 8.13,
  minSdk 26, compile/target 36, kotlinx.serialization 1.8.1, OkHttp 4.12.0, WorkManager 2.10.1,
  Play Services Auth 22.0.0.
- **Almacenamiento local:** todo en el dispositivo (`portfolio.json`, `quote_cache.json`,
  `faro_lock.json` cuando la protección está activa, `SharedPreferences` y Android Keystore). No hay
  backend ni analítica.
- **Protección local:** contraseña o huella opcional; con la protección activa, la cartera y la
  caché se cifran con AES-256-GCM y no se leen hasta desbloquear. Las copias de seguridad no
  cambian.
- **Idioma:** interfaz, mensajes, documentación, comentarios de producto y respuestas al usuario en
  **español**. El código (nombres de clases, funciones y variables) está en inglés; los textos
  visibles y mensajes de error están en español.
- **Estado Git:** el proyecto usa Git desde el commit inicial. `keystore/`, `local.properties` y
  las carpetas de build están ignorados; el APK de release y `dist/SHA256SUMS` sí se versionan.

## 2. Reglas no negociables

1. **Dinero con `BigDecimal`**, nunca `Double`/`Float`. Usa `PortfolioMath.clean` y respeta
   `MAX_DECIMALS = 8`, `MAX_AMOUNT = 999999999999.99999999` y `DecimalInput.fitsLimits`.
2. **Una sola moneda base configurable** (`AppSettings.baseCurrency`). No añadas moneda por activo.
   Las cotizaciones se guardan ya convertidas a la moneda base.
3. **No rompas el formato de copia `faro-backup` v1.** Los campos nuevos de `Asset`/`Purchase` deben
   ser opcionales con valor por defecto y sanearse en `BackupCodec.validateAndSanitize`.
4. **La caché nunca puede romper la app.** `QuoteCacheStore` carga de forma síncrona y tolera
   archivos corruptos; cualquier fallo de disco se ignora silenciosamente y se sigue funcionando.
5. **Modo sin conexión real:** sin red se muestran los últimos valores guardados, sin errores por
   activo ni bloqueos; al recuperar conexión se actualiza solo si `autoPriceUpdates` está activo.
6. **No toques `keystore/`** salvo que se pida explícitamente. Nunca commitees `keystore/`,
   `local.properties`, contraseñas ni tokens. El APK de release debe firmarse siempre con la misma
   clave (`keystore/faro-release.jks`) para que Android acepte actualizaciones.
7. **Mantén la compatibilidad pública de constructores usados en tests:**
   `QuoteService(transport, cache = null, now = ...)`; el último parámetro es el lambda `now`, por
   lo que `QuoteService(transport) { 123L }` debe seguir funcionando.
8. **Nada de dependencias nuevas sin justificarlo.** El proyecto evita librerías innecesarias; ya hay
   Compose, serialización, coroutines, OkHttp y WorkManager.
9. **Textos nuevos en español**, con formato español (coma decimal, punto de miles, fechas español).
   No uses recursos en inglés ni dejes cadenas en inglés visibles para el usuario.
10. **Compatibilidad de constructores con protección:** `QuoteCacheStore(file)` y
    `QuoteCacheStore(file, maxQuotes = ...)` deben seguir funcionando; el parámetro `protection` va
    siempre al final y es opcional. Lo mismo para `PortfolioRepository`.
11. **No rompas el formato cifrado local:** archivos `FAROENC1` (magic ASCII + IV de 12 bytes +
    AES-256-GCM con AAD `faro-local:v1:<nombreDeArchivo>`) y metadatos `faro_lock.json` v1. Cualquier
    cambio debe seguir leyendo lo anterior y migrar sin pérdida.
12. **La clave de datos (DEK) solo vive en memoria mientras Faro está desbloqueado.** Nunca la
    escribas en claro ni en logs; al bloquear se limpia de repositorios y caché.
13. **Nada de lecturas ni escrituras de datos protegidos estando bloqueado.** Respeta `isLocked`,
    `withDeferredLock` y `externalFlowDepth`; las operaciones que deban sobrevivir a un segundo
    plano usan los mecanismos existentes, no excepciones ad hoc.

## 3. Comandos habituales

```bash
# Pruebas unitarias (JUnit 4, 73 tests en 11 suites)
./gradlew :app:testDebugUnitTest

# APK de depuración -> app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug

# Pruebas + release firmado + copia a dist/ + verificación de firma + SHA-256
./scripts/build-release.sh

# Limpiar y comprobar compilación completa
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

- Requiere **JDK 17** y Android SDK Platform 36 + Build-Tools 36.0.0. `local.properties` contiene
  `sdk.dir=...` (ignorado por Git).
- Es normal ver al inicio `Picked up JAVA_TOOL_OPTIONS: ...`; es ruido del entorno, no un error.
- Para contar pruebas: `grep -h '<testsuite ' app/build/test-results/testDebugUnitTest/*.xml`.
- El script de release **hardcodea** `VERSION="1.0.0"`. Si subes versión, actualiza también
  `versionCode`/`versionName` en `app/build.gradle.kts`, `VERSION` en el script y las referencias
  de `README.md`/`docs/GOOGLE_DRIVE_SETUP.md`.

## 4. Mapa del proyecto

```
app/src/main/java/com/faro/finanzas/
├── FaroApp.kt              Application + AppContainer (inyección manual de dependencias)
├── MainActivity.kt         Única Activity; fija locale es-ES y llama a onAppForeground() en onResume
├── MainViewModel.kt        Único ViewModel: estado UI, cotizaciones, caché, moneda, copias, Drive
├── model/Models.kt         Asset, AssetDraft, Purchase, PurchaseDraft, AssetCategory
├── domain/
│   ├── PortfolioMath.kt    Cálculos puros + PortfolioOps (compras y ajuste de cantidad)
│   └── IsinValidator.kt    Normalización y validación de ISIN
├── data/
│   ├── PortfolioRepository.kt   portfolio.json atómico + StateFlow (cifrado o plano según protección)
│   ├── SettingsRepository.kt    SharedPreferences + StateFlow<AppSettings>
│   ├── SecureSecretStore.kt     Contraseña de Drive cifrada con Android Keystore
│   ├── DataVaultCrypto.kt       Cripto AES-256-GCM, metadatos faro_lock.json y códec local
│   ├── DataProtectionManager.kt Bloqueo/desbloqueo, Keystore y ciclo de protección
│   └── BigDecimalSerializer.kt  Serializador JSON de BigDecimal como texto
├── quotes/
│   ├── QuoteService.kt     Proveedores, FX, transporte inyectable, QuoteEligibility
│   └── QuoteCache.kt       QuoteCacheStore persistente (protegido opcional) + QuoteCache.mergeAssets
├── backup/
│   ├── BackupCodec.kt      Códec JSON/cifrado y validateAndSanitize
│   ├── BackupModels.kt     BackupDocument, BackupPayload
│   └── BackupFiles.kt      Nombres de archivo y lectura/escritura SAF
├── drive/                  Auth Google, DriveApi REST, DriveSyncManager, WorkManager y errores
├── ui/                     Pantallas Compose y navegación (FaroRoot); LockScreen y BiometricUi
└── util/                   Money.kt (Formatters, Currencies), DecimalInput.kt

app/src/test/java/com/faro/finanzas/
├── PortfolioMathTest.kt        PortfolioMathTest + PortfolioOpsTest
├── QuoteServiceTest.kt         Proveedores, FX y errores con transporte falso
├── QuoteCacheTest.kt           Caché, hidratación, offline y FX persistente
├── BackupCodecTest.kt          JSON, cifrado, validación y campos opcionales
├── FormattingAndDriveTest.kt   FormattingTest + DriveMultipartTest
├── DataProtectionTest.kt       VaultCryptoTest + LocalDataProtectionTest
└── UtilTest.kt                 DecimalInputTest + IsinValidatorTest

docs/                       Capturas, guía de Google Drive y licencias de fuentes
scripts/build-release.sh    Pipeline de release
dist/                       Faro-v1.0.0-release.apk + SHA256SUMS (versionados)
```

- **Sin Hilt/Dagger:** `FaroApp.container` (`AppContainer`) construye repositorios, caché,
  `QuoteService` y Drive. Si añades una dependencia compartida, créala allí y pásala al ViewModel o
  al worker.
- La UI observa `MainViewModel.uiState` con `collectAsStateWithLifecycle()`. Los eventos one-shot
  (snackbars, consentimiento de Drive) van por `viewModel.events` (`SharedFlow<UiEvent>`).
- `PortfolioOps` vive dentro de `domain/PortfolioMath.kt`, no en un archivo separado.

## 5. Modelo y reglas de dominio

- `AssetCategory`: `FIAT`, `DEPOSIT`, `ETF`, `CRYPTO`, `FUND`, `OTHER` con `@SerialName` en
  minúsculas (`fiat`, `deposit`, `etf`, `crypto`, `fund`, `other`).
- `isUnitPriced` es `false` solo para `FIAT` y `DEPOSIT`. En esas clases el saldo es la cantidad de
  la única compra, `currentPrice = 1`, `unitPrice = 1`, `fee = 0`. El resto (ETF, cripto, fondos y
  Otros) usa participaciones/unidades × `currentPrice`.
- **Cantidades:** el usuario introduce participaciones/unidades/cripto; la app calcula
  `valor actual = totalQuantity × currentPrice`. El precio de compra solo sirve para el coste
  medio ponderado y la plusvalía.
- **Otros:** `currentPrice` es manual; no se consulta online.
- **Identificadores online:**
  - ETF/ETC: `Asset.isin` (fallback: `symbol` si es un ISIN válido). En el formulario, un ETF nuevo
    exige ISIN válido; uno existente puede guardarse sin él.
  - Fondos: el ISIN se guarda en `symbol`.
  - Cripto: ticker en `symbol`; si falta, se usa `name` como consulta (útil al editar activos
    antiguos). En alta nueva el ticker es obligatorio.
  - `QuoteEligibility.quoteKey(...)` genera la clave estable `CATEGORY:IDENTIFIER` en mayúsculas.
  - `QuoteEligibility.sameQuoteIdentity(...)` decide si un cambio de nombre/ticker/ISIN mantiene la
    misma identidad; se usa en `MainViewModel.updateAsset` y `AssetFormScreen`. Si cambia la
    identidad, el precio online anterior se invalida y se vuelve a consultar.
- **Activos pendientes:** `QuoteEligibility.isPendingQuote` = clase online con `currentPrice <= 0`.
  Se excluyen de total, distribución y rentabilidad (`PortfolioScreen`), se muestran como
  «Sin cotización»/«Pendiente» y no generan −100 %. `priceUpdatedAt = 0` significa precio manual o
  pendiente; si es `> 0`, `priceSource` etiqueta el proveedor.
- **Exclusión individual (`Asset.includeInTotals`):** por defecto `true`; si es `false` el activo
  aparece en la lista con la etiqueta «No contabilizado», pero `PortfolioMath.summary` y
  `PortfolioMath.allocation` lo ignoran (también su coste y plusvalía). Se edita en el formulario
  y en `AssetDetailScreen` (`MainViewModel.setAssetIncludedInTotals`).
- **Icono personalizado (`Asset.iconKey`):** clave vacía = icono de la categoría. El catálogo vive
  en `model/AssetIcons.kt` y el mapeo a `ImageVector` en `ui/CategoryUi.kt` (`assetIconVector`,
  `Asset.displayIcon`); `AssetIcons.sanitize` descarta claves desconocidas.
- **Orden manual (`Asset.sortOrder`):** `null` mantiene el orden por valor descendente. Al pulsar
  «Reordenar» y mover con flechas, `MainViewModel.reorderAssets` asigna posiciones 0..n-1 a todos
  los activos; los nuevos se añaden al final si ya hay orden manual. El filtro por categoría mueve
  el activo visible intercambiándolo con el siguiente/anterior de esa categoría sin descolocar al
  resto (`PortfolioMath.sortForDisplay` y `PortfolioMath.moveAssetRelativeToVisible`, puras y
  probadas).
- **Distribución por activo (`PortfolioMath.assetAllocation`):** agrupa/filtra cualquier lista y
  reparte el 100 % entre sus activos incluidos con valor positivo. En `PortfolioScreen`, con
  «Todos» se usa `allocation` (por clase); con una categoría seleccionada se usa `assetAllocation`
  sobre los activos de esa categoría.
- **Metadatos online:** `priceUpdatedAt` (epoch millis) y `priceSource`. Al pasar a clase no online
  o quedarse sin identificador se limpian a `0`/`""` (también en `BackupCodec`).
- **Ajuste de cantidad (`PortfolioOps.adjustQuantity`):** al alza añade un lote al coste medio
  actual; a la baja recorta primero los lotes más recientes (fecha descendente, luego orden de
  inserción) escalando la comisión proporcionalmente. No permite dejar la posición vacía.
- **Conversión de moneda (`PortfolioMath.convertCurrency`):** escala precios actuales, precios de
  compra y comisiones de activos unit-priced; en Fiat/Depósitos escala la cantidad (saldo) y deja
  precio 1. Las cantidades de ETF/cripto/fondos no se tocan. `MainViewModel.setBaseCurrency` pide
  el tipo de cambio, transforma atómicamente con `transformAll`, cambia el ajuste y refresca
  cotizaciones; si no hay tipo ni caché válida, cancela sin modificar datos.

## 6. Cotizaciones, caché y modo sin conexión

### Proveedores (`QuoteService`)

| Activo | Fuente | Endpoint / notas |
|---|---|---|
| Cripto | CoinGecko | `simple/price?ids=<id>&vs_currencies=<code>&include_last_updated_at=true`; búsqueda en `search?query=` si el ticker no está en `KNOWN_COIN_IDS` ni en caché. |
| ETF/ETC | justETF | `api/etfs/{ISIN}/quote?currency={CODE}&locale=en` con User-Agent de navegador, `Accept: application/json` y `Referer` del perfil. EUR/USD/GBP/CHF directos; resto desde EUR vía FX. |
| Fondos | Onvista | `instruments/search?searchValue={ISIN}` y luego `instruments/{entityType}/{entityValue}/quote`. Puede devolver HTTP 200 con `{"ERROR":"TOO_MANY_REQUESTS"}`: `getJson` lo convierte en `QuoteException` en español. |
| Divisas | open.er-api.com | `v6/latest/{FROM}`; caché de 6 horas en memoria **y** en disco. |

- `QuoteTransport` es inyectable (`OkHttpQuoteTransport` en producción; falso en tests).
- `QuoteHttpException` (HTTP no 2xx) se traduce a mensajes españoles por código (404, 429, 5xx).
- `QuoteNetworkException` (subclase de `QuoteException`) representa fallo de conectividad
  (`IOException` en el transporte). Es la señal que usa ViewModel para marcar `offline` y la que
  permite el fallback a caché en formularios.
- Los precios se normalizan (`normalizePrice`): > 0, hasta 8 decimales `HALF_UP`, limpios y dentro
  de límites. Las fuentes justETF/Onvista no son APIs oficiales con SLA; no las cambies a claves de
  API de pago sin petición expresa.

### Caché persistente (`QuoteCacheStore` / `QuoteCache`)

- Archivo: `<filesDir>/quote_cache.json` (en depuración: `files/quote_cache.json`), escritura
  atómica con `.tmp` + `fd.sync()` + rename y `Mutex` para concurrencia.
- Esquema (`QuoteCacheFile` v1):
  - `quotes`: mapa `CLAVE|MONEDA` → `CachedQuote(quoteKey, baseCurrency, price, source, updatedAt,
    nativePrice, nativeCurrency)`. Clave generada con `QuoteCacheStore.cacheKey` (mayúsculas).
    Máximo 200 entradas, se podan las más antiguas por `updatedAt`.
  - `fxRates`: mapa `MONEDA` → `CachedFxRates(base, fetchedAt, rates)`; caduca a las 6 h.
  - `coinIds`: mapa consulta en mayúsculas → id de CoinGecko; máximo 300.
- `QuoteCache.mergeAssets(assets, baseCurrency, cachedQuotes)` es pura: aplica la cotización en
  caché si el activo es online y la entrada coincide en clave **y moneda base**, y si el activo está
  pendiente o la entrada es más reciente (`cached.updatedAt > asset.priceUpdatedAt`). Nunca pisa
  cotizaciones locales más nuevas ni precios manuales más recientes.
- `QuoteService.fetchDraftQuote(..., allowCacheFallback = true)` (lo usa `MainViewModel.lookupPrice`
  desde el formulario) devuelve `CachedQuote.toQuoteResult()` con `fromCache = true` si falla la red.
  Si no hay entrada en caché, propaga `QuoteNetworkException`.
- La UI combina `portfolioRepository.assets`, `settings` y `quoteCache.quotes` en `uiState` para
  pintar valores al instante; además `hydrateAssetsFromCache()` persiste la hidratación en
  `portfolio.json` y `applyPayload` hidrata también copias importadas/restauradas.

### Actualización y offline (`MainViewModel`)

- `hasNetwork()` usa `ConnectivityManager.activeNetwork` + `NET_CAPABILITY_INTERNET`; el ViewModel
  registra un `NetworkCallback` por defecto y lo libera en `onCleared()`.
- `onAppForeground()` se llama desde `MainActivity.onResume()`. Pinta primero lo que ya está en
  `uiState`; si hay red, `autoPriceUpdates` está activo, no hay refresco en curso y algún activo
  necesita refresco (`QuoteEligibility.needsRefresh`, intervalo `AUTO_REFRESH_INTERVAL_MS = 60 s`),
  programa un refresco con retardo `FOREGROUND_REFRESH_DELAY_MS = 1.500 ms`.
- `refreshAllPrices()` lanza como máximo 4 peticiones concurrentes (`Semaphore(4)`), actualiza cada
  activo con `mutateAsset` comprobando que no hayan cambiado categoría/símbolo/ISIN, y guarda la
  cotización en la caché dentro de `QuoteService`. Los fallos de red no se añaden a `quoteErrors`;
  si todo falla por red se marca `offline`. Los errores de proveedor sí se muestran por activo.
- `refreshAssetQuote(id)` hace lo mismo para un activo; `announce` controla el snackbar.
- Offline: `offline = true` en estado; `QuotesStatusCard` muestra «Sin conexión · últimos precios
  guardados (fecha)» o «Sin conexión · sin precios guardados»; no se lanzan consultas; al volver
  `onAvailable` con `autoPriceUpdates` activo se programa refresco forzado (`force = true`).
- `lookupPrice(...)` siempre pasa `allowCacheFallback = true`. En el formulario
  (`AssetFormScreen`), si la cotización viene de caché, la nota indica «Sin conexión: usando la
  última cotización guardada.».
- Al desactivar `autoPriceUpdates` no se refresca automáticamente, pero el botón manual y la
  recuperación de red solo actúan según lo indicado (reconexión requiere ajuste activo). Al cambiar
  de moneda se refrescan todas las cotizaciones aunque el ajuste esté desactivado.
- Para probar la caché en tests usa `QuoteCacheStore(tempFile)` (carga síncrona) y `QuoteService(fakeTransport, store) { now }`.

## 7. UI y flujo de pantallas

- `ui/FaroRoot.kt`: `NavHost` con rutas `portfolio`, `settings`, `new-asset`, `asset/{assetId}`,
  `edit-asset/{assetId}`; dock inferior solo en `portfolio`/`settings`; snackbar global. Si
  `uiState.unlocking` muestra `UnlockingScreen`; si `ProtectionState.Locked`, muestra `LockScreen`
  bloqueante **sin componer el NavHost ni diálogos**.
- `LockScreen.kt`: `LockScreen` (contraseña o huella, error en español) y `UnlockingScreen`.
  `BiometricUi.kt`: `BiometricPrompt` de plataforma y `showBiometricPrompt` con `CryptoObject`.
- `MainActivity.onStop` (si `!isChangingConfigurations`) llama a `viewModel.onAppBackground()`;
  `onResume` llama a `onAppForeground()`. El auto-bloqueo no ocurre con `externalFlowDepth > 0`
  (SAF, consentimiento Drive), `lockBusy`/`deferredLockDepth > 0` ni dentro de `withDeferredLock`;
  `backgroundPending` se resuelve con `settleBackgroundLock()`.
- `PortfolioScreen`: cabecera con fecha larga, hero de total/plusvalía, tarjeta de cotizaciones
  (solo si hay activos online), distribución (por clase o, con filtro de categoría, por activo),
  filtros por categoría, modo «Reordenar» con flechas arriba/abajo y lista ordenada por
  `sortOrder` (o valor descendente si no hay orden manual). Cada card muestra valor, % de PnL e
  importe monetario del PnL, además de la etiqueta «No contabilizado» si procede.
- `AssetDetailScreen`: detalle, hero pendiente o valor, switch «Contabilizar en el total», compras,
  editar/eliminar, ajustar cantidad, tarjeta de cotización.
- `AssetFormScreen`: alta/edición; consulta cotización con debounce al escribir ISIN/ticker/nombre;
  el precio de compra vacío se rellena con la cotización; precio manual solo para Otros; selector
  de icono personalizado y switch «Contabilizar en el total». No rompas la validación de ISIN nuevo
  de ETF ni el ticker obligatorio en cripto nueva.
- `SettingsScreen`: tema, moneda base, precios online (toggle + explicación de caché),
  **Protección de datos** (activar con contraseña o huella, bloquear ahora, cambiar contraseña,
  desactivar con confirmación), copias archivo/Drive, cifrado, sobre Faro.
- `QuoteUi.kt`: `QuoteCard` y `QuoteRefreshButton` compartidos; `Formatters.formatQuoteTime`
  produce «Hoy, HH:mm» / «Ayer, HH:mm».
- Tema en `ui/theme/`; colores extendidos con `faroExtendedColors()`. Respeta `MaterialTheme` y
  componentes existentes (`FaroCard`, `InlineNotice`, etc.). La app fuerza `es-ES` en
  `MainActivity.attachBaseContext`.

## 8. Copias de seguridad y Google Drive

- `BackupCodec` (`faro-backup` v1): copia en claro JSON legible (`payload`) o cifrada con
  PBKDF2-HMAC-SHA256 (310.000 iteraciones), AES-256-GCM (IV 12 bytes, tag 128 bits, AAD
  `faro-backup:v1`), contraseña mínima 8 caracteres, máximo 10 MB.
- `decode` distingue `BackupPasswordRequiredException`, `BackupWrongPasswordException` y
  `BackupFormatException`; después llama a `validateAndSanitize`.
- `validateAndSanitize` valida moneda, límites, fechas ISO, duplicados de IDs, nombre, longitudes y
  sanea según categoría: Fiat/Depósitos fuerzan precio 1 y compras unidad 1/comisión 0; `isin` solo
  se conserva válido en ETF; `priceSource` se vacía si `priceUpdatedAt <= 0`; `iconKey` se valida
  contra `AssetIcons.sanitize`; `includeInTotals` se conserva; `sortOrder` negativo pasa a `null`.
  Cualquier campo nuevo debe seguir este patrón y ser opcional para copias antiguas.
- Archivos exportados con `BackupFiles`: `faro-copia-YYYYMMDD-HHmm.json` y
  `faro-copia-cifrada-YYYYMMDD-HHmm.json` (SAF). Las copias en claro piden confirmación antes de
  sustituir la cartera.
- Drive (`drive/`): Google Identity Services (`AuthorizationClient`), scope `drive.file`, archivo
  único `Faro-backup.json` en la raíz; copia manual/restauración y copia diaria con WorkManager
  (`faro-drive-auto-backup`, solo con red, primera ejecución a las 24 h y una inmediata al activar).
  La contraseña de cifrado de Drive se guarda cifrada con clave AES no exportable de Android
  Keystore (`SecureSecretStore`).
- **Limitación conocida:** la conexión real con Drive no se ha podido probar de extremo a extremo en
  este entorno (falta cliente OAuth de Google Cloud y cuenta Google). No la declares verificada sin
  hacer esa prueba real. Los pasos están en `docs/GOOGLE_DRIVE_SETUP.md`.

### Protección local de datos (bloqueo y cifrado)

- **Formato:** `DataVaultCrypto` define `FAROENC1` (magic ASCII de 8 bytes) + IV de 12 bytes +
  AES-256-GCM con etiqueta de 128 bits y AAD `faro-local:v1:<nombreDeArchivo>` (solo se cifran
  `portfolio.json` y `quote_cache.json`; las copias `faro-backup` v1 no se tocan).
- **Clave:** DEK aleatoria AES-256 que se envuelve con contraseña (PBKDF2-HMAC-SHA256 310.000
  iteraciones, sal 16 bytes) o con la clave AES-256 no exportable del Android Keystore
  `faro_data_protection_key_v1`, que exige autenticación biométrica (`AUTH_BIOMETRIC_STRONG` en
  API ≥ 30; validez `-1` en API < 30; `setInvalidatedByBiometricEnrollment(false)`). La biometría
  usa `BiometricPrompt` de plataforma (API 28+); disponibilidad con `FingerprintManager`.
- **Metadatos:** `faro_lock.json` v1 (`ProtectionMetadata`: `method`, `kdf`, `iterations`, `salt`,
  `wrappedKey` Base64) con escritura atómica. Si está corrupto o es incompatible se pasa a
  `Locked(method = null, error = …)` y la UI muestra el error.
- **Estados:** `ProtectionState` = `Unprotected`, `Locked(method?, error?)`, `Unlocked(method)`. La
  DEK solo existe en memoria desbloqueada; `DataProtectionManager` se crea antes que
  `PortfolioRepository`/`QuoteCacheStore` en `AppContainer`. Si está bloqueado, ambos arrancan
  vacíos sin leer disco; al desbloquear hacen `reloadFromDisk()` y reescriben cifrado para migrar
  archivos en claro. Al bloquear se limpia memoria (`clearMemory`), se cancela el refresco de
  cotizaciones y se resetean estados sensibles (`uiState.assets = emptyList()`).
- **Alta/baja:** al activar con contraseña se crea la DEK, se cifran ambos archivos y se guarda
  `faro_lock.json`. Al desactivar, `beginProtectionRemoval()` suspende escrituras, reescribe ambos
  archivos en claro con `forcePlain`, y `finishProtectionRemoval()` borra metadatos y clave del
  Keystore; si falla, `abortProtectionRemoval()` reanuda la operación protegida. Cambiar la
  contraseña reenvuelve la misma DEK.
- **Bloqueo:** `MainViewModel.onAppBackground()` y el botón «Bloquear ahora» llaman a `lockApp()`;
  `onAppForeground()` limpia `externalFlowDepth` para no quedar desbloqueado para siempre si un
  selector no devuelve resultado. `withDeferredLock { … }` protege operaciones largas (cambio de
  moneda, importación); `onCleared()` limpia la memoria si sigue bloqueado.
- **Drive:** `DriveSyncManager.runAutoBackup()` devuelve `Skipped` si está bloqueado;
  `uploadBackup()` toma la instantánea antes de comprobar el bloqueo y lanza
  `DriveAuthException` (error en español) si se bloquea a mitad.
- **Limitación conocida:** el desbloqueo con huella no se ha podido verificar de extremo a extremo
  en el entorno de desarrollo (el emulador no tiene huella configurada); el flujo con contraseña sí
  está verificado. No declares verificada la huella sin una prueba en dispositivo real.

## 9. Pruebas

- Framework: JUnit 4 + `kotlinx.coroutines.runBlocking`; sin Robolectric ni tests instrumentados.
- Estado actual: **73 tests en 11 suites** (ver README para detalle). Si añades pruebas, actualiza el
  recuento y la tabla del README.
- Patrón de tests de cotizaciones: implementa un `QuoteTransport` falso que registre URLs y
  devuelva JSON o lance `IOException`/`QuoteHttpException`; construye `QuoteService(transport)` o
  `QuoteService(transport, cache) { now }`.
- Patrón de tests de caché: `Files.createTempDirectory` para el archivo, `runBlocking`, comprobar
  persistencia recargando `QuoteCacheStore(file)`, corrupción y poda con `maxQuotes`.
- Patrón de tests de protección (`DataProtectionTest.kt`): `VaultCryptoTest` prueba derivación,
  envoltura de la DEK, AES-GCM/AAD, manipulación y metadatos; `LocalDataProtectionTest` usa
  `LocalFileProtection` falso (clave en memoria + `isLocked`) con archivos temporales para
  `QuoteCacheStore`/`PortfolioRepository` y `LocalFileCodec` sin Android.
- Pruebas puras van a `domain/`; no metas lógica de negocio en Composable si se puede extraer a
  objetos/testear. `QuoteCache.mergeAssets` y `QuoteEligibility` son ejemplos a seguir.
- Al tocar `MainViewModel`, `AssetFormScreen`, `QuoteService` o `QuoteCache`, ejecuta todos los
  tests y luego verifica en emulador (no hay tests de UI).

### Verificación manual en emulador

Emulador de referencia: Pixel 8a API 36 headless `emulator-5554` (otros IDs pueden variar).

```bash
./gradlew :app:assembleDebug
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am force-stop com.faro.finanzas.debug
adb -s emulator-5554 shell am start -n com.faro.finanzas.debug/com.faro.finanzas.MainActivity

# Datos privados de la variante debug
adb -s emulator-5554 shell run-as com.faro.finanzas.debug ls -la files/
adb -s emulator-5554 shell run-as com.faro.finanzas.debug cat files/quote_cache.json
adb -s emulator-5554 shell run-as com.faro.finanzas.debug cat files/portfolio.json

# Simular sin conexión / recuperar
adb -s emulator-5554 shell cmd connectivity airplane-mode enable
adb -s emulator-5554 shell svc wifi disable
adb -s emulator-5554 shell cmd connectivity airplane-mode disable
adb -s emulator-5554 shell svc wifi enable

# Captura
adb -s emulator-5554 exec-out screencap -p > /tmp/captura.png
```

Lista mínima de comprobaciones manuales tras cambios en cotizaciones/caché:

1. Arranque en frío con caché: valor total visible al instante; a los ~5 s cambia la hora a
   «Actualizado: Hoy, …» si había red y datos con más de 1 minuto.
2. Modo avión: tarjeta «Sin conexión · últimos precios guardados (…)», sin errores por activo,
   total calculado con los últimos precios; activos pendientes se hidratan desde la caché.
3. Formulario sin conexión con un ISIN/ticker ya cacheado: aparece la cotización y la nota
   «Sin conexión: usando la última cotización guardada.».
4. Recuperar red: la actualización se lanza sola a los pocos segundos y desaparece el aviso.
5. Cambio de moneda con red: importes y cotizaciones coherentes; sin red ni FX en caché se cancela
   sin tocar datos.
6. En release, repetir al menos alta de activo, precios, copia en archivo y arranque offline.

Lista mínima tras cambios en protección local:

1. Activar con contraseña en Ajustes: `faro_lock.json` aparece y `portfolio.json`/`quote_cache.json`
   empiezan por `FAROENC1`; cerrar la app (force-stop) y abrirla muestra la pantalla de bloqueo.
2. Contraseña incorrecta muestra error en español sin cargar datos; la correcta desbloquea y pinta
   la cartera.
3. Ir a inicio (segundo plano) y volver: debe pedir desbloqueo (salvo durante SAF/Drive o cambio de
   moneda/importación en curso).
4. «Bloquear ahora» bloquea al instante; «Cambiar contraseña» invalida la anterior.
5. «Desactivar protección» elimina `faro_lock.json` y deja ambos JSON en claro.

## 10. Capturas y documentación

- Capturas en `docs/screenshots/` a 1080×2400 (`cartera-claro.png`, `cartera-oscuro.png`,
  `cartera-activos.png`, `cartera-sin-conexion.png`, `detalle-activo.png`, `nuevo-activo.png`,
  `ajustes.png`, `bloqueo.png`). Si cambias UI visible, regenera las afectadas y revisa `README.md`.
- `README.md` es la documentación de usuario/entrega: mantén actualizados funcionalidades, APIs,
  capturas, recuento de tests, instrucciones de compilación, firma, estado de pruebas y
  limitaciones.
- `docs/GOOGLE_DRIVE_SETUP.md` contiene la configuración OAuth paso a paso y la huella SHA-1 de
  release. Si cambia el certificado de firma, actualiza ambas huellas (SHA-1 y SHA-256) en README y
  en esa guía.
- `AGENTS.md` (este archivo): mantenlo al día cuando cambien comandos, arquitectura, reglas de
  caché/offline o el proceso de release.

## 11. Release y firma

- `./scripts/build-release.sh` ejecuta tests + `assembleRelease`, copia
  `app/build/outputs/apk/release/app-release.apk` a `dist/Faro-v1.0.0-release.apk`, verifica la
  firma con `apksigner` y escribe `dist/SHA256SUMS`.
- R8/minify está activo en release; `proguard-rules.pro` conserva serializers, `Companion`,
  `DriveBackupWorker` y evita avisos de OkHttp/Conscrypt.
- Datos de firma actuales:
  - Keystore: `keystore/faro-release.jks` (ignorado por Git), alias `faro`, RSA 4096.
  - SHA-1: `97:AB:F6:6B:76:54:31:3B:6A:B0:8F:D4:1C:8F:48:2B:B5:CC:F7:2A`
  - SHA-256: `CD:B6:50:2C:05:19:3E:27:C4:0F:04:55:DA:AF:21:5D:B2:A3:8B:98:1F:9F:A9:2C:76:85:F8:90:82:5F:BF:35`
- No publiques ni pierdas la keystore; sin ella no se pueden instalar actualizaciones sobre la app
  ya firmada. No borres `dist/` tras un release: el APK y el SHA-256 forman parte de la entrega.
- Tras un release, comprueba la firma y el hash:
  ```bash
  $ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose --print-certs dist/Faro-v1.0.0-release.apk
  (cd dist && sha256sum -c SHA256SUMS)
  ```

## 12. Recetas para cambios típicos

- **Añadir un campo opcional a `Asset`:** añádelo con valor por defecto en `Models.kt`; si es
  monetario usa `BigDecimalSerializer`; actualiza `AssetDraft` solo si el formulario lo edita;
  trata el campo en `BackupCodec.validateAndSanitize`; conserva compatibilidad con JSON existente
  (`ignoreUnknownKeys` + default); añade test en `BackupCodecTest`.
- **Añadir una categoría de activo:** actualiza `AssetCategory` (label y `@SerialName`), decide
  `isUnitPriced`, revisa `QuoteEligibility` si tiene cotización online, textos de formulario/filtros,
  `BackupCodec.sanitizeSymbol` y tests.
- **Cambiar el refresco automático o la caché:** toca constantes en `MainViewModel`
  (`AUTO_REFRESH_INTERVAL_MS`, `FOREGROUND_REFRESH_DELAY_MS`) y/o `QuoteCacheStore`
  (`MAX_QUOTE_ENTRIES`, FX 6 h en `QuoteService.FX_CACHE_MS`), actualiza textos de
  `SettingsScreen`/`PortfolioScreen`, README, tests de `QuoteCacheTest` y verifica en emulador con
  modo avión. No bloquees el hilo principal en red: `QuoteCacheStore` carga síncrono al inicio,
  pero las escrituras y las consultas van en IO/coroutines.
- **Añadir un proveedor o cambiar un endpoint:** encapsúlalo en `QuoteService` con `getJson`,
  mensajes de error españoles, `QuoteException`/`QuoteNetworkException`, normalización de precio y
  test con transporte falso. Mantén la clave de identidad de `QuoteEligibility` estable para no
  invalidar la caché existente sin necesidad.
- **Cambiar el formato de copia:** sube `VERSION` solo con compatibilidad hacia atrás para leer v1;
  actualiza `BackupCodecTest`, README y la sección de saneado; no rompas copias exportadas antes.
- **Cambiar el cifrado local o la protección:** toca `DataVaultCrypto`/`DataProtectionManager`,
  mantén compatibilidad con `FAROENC1` y `faro_lock.json` v1 (o sube versión y migra al
  desbloquear), actualiza `DataProtectionTest`, README y AGENTS; no guardes la DEK fuera de memoria
  ni toques el formato de copia `faro-backup`.

## 13. Problemas conocidos y trampas frecuentes

- **Google Drive real sin verificar:** falta cliente OAuth de Google Cloud; el flujo de UI está
  probado hasta cancelar consentimiento. No afirmes que funciona subir/restaurar de verdad.
- **Huella sin verificar en el entorno:** el emulador de referencia no tiene huella configurada, así
  que solo se ha probado el flujo con contraseña. No afirmes que la biometría funciona de extremo a
  extremo sin probarla en un dispositivo real.
- **Archivos cifrados en debug:** con protección activa, `portfolio.json` y `quote_cache.json`
  empiezan por `FAROENC1` y no son JSON legible. No los edites a mano: desactiva la protección o
  usa la app.
- **Emulador compartido:** otro proceso puede reinstalar el APK en `emulator-5554` y pisar la
  variante en pruebas (desaparece la UI nueva). Si pasa, usa un AVD/puerto aislado (`-port 5556`).
- **APIs no oficiales:** justETF y Onvista pueden cambiar respuestas o limitar por IP; Onvista
  devuelve HTTP 200 con `ERROR` cuando limita. CoinGecko limita consultas gratuitas. Los tests usan
  transporte falso para no depender de la red.
- **Fechas/horas:** `Formatters.formatQuoteTime` y `formatBackupTime` usan la zona horaria del
  dispositivo y `System.currentTimeMillis`. Los tests de formato deben pasar un `now` explícito si
  dependen de la fecha.
- **Debug vs release:** `applicationIdSuffix = ".debug"` y `versionNameSuffix = "-debug"`; usa
  `com.faro.finanzas.debug` con `adb`/`run-as`. El release usa paquete `com.faro.finanzas` y R8.
- **`onAppForeground` se dispara en cada `onResume`:** evita lanzar refrescos duplicados
  (`refreshQueued`, `scheduledRefreshJob`, `quotesRefreshing`). El `scheduledRefreshJob` se cancela
  al perder red y en `onCleared()`.
- **Caché por dispositivo y por moneda:** las entradas se guardan por `quoteKey|baseCurrency`; al
  cambiar de moneda no se reutilizan precios de otra divisa (los importes se convierten con FX, y
  después se refrescan las cotizaciones). Si un activo cambia de identidad, no hereda la cotización
  cacheada de la identidad anterior.
- **Activos sin identificador:** se pueden guardar si ya existían; no reciben cotización online y
  conservan el último precio como respaldo manual. No elimines esa tolerancia.
- **UI sin tests instrumentados:** cualquier cambio visual o de flujo debe comprobarse a mano en
  emulador; apoyarse en `uiautomator`/`adb` o capturas.
- **Respuestas y documentación:** el usuario espera respuestas en español, claras y sin jerga
  innecesaria; los resúmenes de cambios deben indicar qué se probó y qué limitaciones quedan.

## 14. Git y secretos

- `.gitignore` excluye `.gradle/`, `.kotlin/`, `build/`, `app/build/`, `local.properties`, `.idea/`,
  `*.iml`, `keystore/`, `.env`. No quites estas reglas.
- Antes de commitear: `git status --short`, comprueba que no aparezcan keystore, propiedades locales
  ni archivos de build; ejecuta tests; si toca release, regenera `dist/` con el script.
- Mensajes de commit claros y en español (p. ej. `feat: caché local de cotizaciones y modo sin
  conexión`). Un cambio por commit cuando sea posible.
