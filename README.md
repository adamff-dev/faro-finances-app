# Faro

**Finanzas personales con calma.** Faro es una aplicación Android nativa para llevar tu cartera
sin hojas de cálculo, sin depender de la nube y sin ruido: valor total, coste medio, plusvalía
latente y un historial claro de cada compra.

La app está escrita en Kotlin con Jetpack Compose (Material 3) y guarda todo en el propio
dispositivo. Los últimos precios y tipos de cambio se guardan en una caché local para abrir Faro
al instante y seguir funcionando sin conexión con los valores más recientes. Las copias de
seguridad son opcionales: en un archivo JSON (legible o cifrado) o en tu Google Drive.

> La interfaz, los textos y esta documentación están en español. Faro usa una única moneda base
> configurable. Las cotizaciones online de ETF/ETC, fondos y cripto se convierten automáticamente
> a ella, y al cambiar la moneda base se convierten también los importes guardados con el tipo de
> cambio del día.

---

## Capturas

Datos de ejemplo con cotizaciones reales del momento de la captura.

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/cartera-claro.png" width="260" alt="Cartera en tema claro" /><br /><sub>Cartera · tema claro</sub></td>
    <td align="center"><img src="docs/screenshots/cartera-oscuro.png" width="260" alt="Cartera en tema oscuro" /><br /><sub>Cartera · tema oscuro</sub></td>
    <td align="center"><img src="docs/screenshots/detalle-activo.png" width="260" alt="Detalle de un ETF con cotización online" /><br /><sub>Detalle con cotización online</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/cartera-activos.png" width="260" alt="Lista de activos y filtros" /><br /><sub>Activos y filtros</sub></td>
    <td align="center"><img src="docs/screenshots/nuevo-activo.png" width="260" alt="Alta de ETF con cotización automática por ISIN" /><br /><sub>Alta con cotización automática</sub></td>
    <td align="center"><img src="docs/screenshots/cartera-sin-conexion.png" width="260" alt="Cartera sin conexión con los últimos precios guardados" /><br /><sub>Sin conexión · precios en caché</sub></td>
  </tr>
  <tr>
    <td align="center" colspan="2"><img src="docs/screenshots/ajustes.png" width="260" alt="Ajustes con la protección de datos" /><br /><sub>Ajustes · protección de datos</sub></td>
    <td align="center"><img src="docs/screenshots/bloqueo.png" width="260" alt="Pantalla de bloqueo con contraseña" /><br /><sub>Bloqueo con contraseña</sub></td>
  </tr>
</table>

---

## Qué incluye

### Cartera

- Valor total, capital invertido, resultado latente y rentabilidad porcentual.
- Distribución por clase de activo con importes y porcentajes. Al filtrar por una clase concreta,
  la tarjeta muestra la distribución por cada activo de esa clase.
- Reordenación manual de los activos con flechas, persistente entre aperturas.
- Icono personalizable por activo (o el icono de su clase por defecto) y opción de excluir
  activos individualmente del valor total y de la distribución.
- Filtros por clase: Fiat, Depósitos, ETF / ETC, Cripto, Fondos indexados y Otros.
- En la lista, cada activo muestra junto al porcentaje de plusvalía o pérdida su importe
  monetario en la moneda base.
- Tarjeta de **Cotizaciones online** con la hora de la última actualización, modo automático o
  manual, aviso claro de modo sin conexión con los últimos precios guardados, avisos de activos
  pendientes o con error y botón para actualizar todas.
- Los valores guardados se muestran al instante al abrir la app; si hay conexión, las cotizaciones
  con más de un minuto se renuevan en segundo plano a los pocos segundos.
- Los activos aún sin cotización aparecen como «Sin cotización», no suman al valor total y no
  muestran una pérdida ficticia del −100 %.
- Ficha de cada activo con precio actual, precio medio, comisiones, historial de compras,
  resultado latente y tarjeta de cotización online con fuente, hora y botón de actualizar.
- Estados vacíos cuidados y una interfaz sin ruido, con tema claro, oscuro o el del sistema.

### Activos y compras

- Seis clases de activo: **Fiat**, **Depósitos**, **ETF / ETC**, **Cripto**,
  **Fondos indexados** (ISIN validado) y **Otros**.
- En ETF/ETC, fondos y cripto solo se indica cuántas **participaciones** o **unidades** tienes:
  Faro guarda esa cantidad y calcula el valor actual automáticamente con la cotización online.
- El precio de compra se usa únicamente para el coste medio. Si se deja vacío en un activo con
  cotización disponible, se rellena automáticamente con la cotización actual.
- ETF/ETC y fondos se identifican por **ISIN** de 12 caracteres con dígito de control válido;
  las criptomonedas, por **ticker** (o por nombre si se edita un activo existente sin ticker).
- Coste medio ponderado calculado a partir de todas las compras y sus comisiones.
- Fiat y depósitos se valoran 1:1 en la moneda base; solo se indica el saldo.
- Otros activos usan un precio actual manual opcional.
- Cada compra guarda cantidad, precio unitario, comisión, fecha y una nota opcional.
- Cada activo puede usar un icono personalizado, marcarse como no contabilizado en el total y la
  distribución, y colocarse en el orden que prefieras dentro de la lista.
- Se pueden añadir, editar y eliminar compras; eliminar la última compra elimina el activo.
- **Editar cantidad** sin perder el historial:
  - al aumentarla se añade un lote de ajuste al coste medio actual;
  - al reducirla se recortan primero los lotes más recientes y la comisión se escala en proporción;
  - el resultado se refleja al instante en el precio medio y en la plusvalía.
- Moneda base configurable: EUR, USD, GBP, CHF, JPY, MXN, COP, ARS, CLP, PEN o BRL.
  Al cambiarla se convierten los importes guardados y las cotizaciones online con el tipo de
  cambio del día. Si no hay conexión ni un tipo de cambio reciente en la caché local (6 horas),
  el cambio se cancela sin tocar los datos.
- Formato español: coma decimal, punto de miles, fechas y calendario en español.

### Precios online

- **ETF / ETC:** cotización de **justETF** a partir del ISIN (XETRA). EUR, USD, GBP y CHF se
  solicitan directamente; el resto de monedas base se convierten desde EUR.
- **Fondos indexados:** valor liquidativo de **Onvista** a partir del ISIN.
- **Criptomonedas:** precio de **CoinGecko** por ticker o nombre, con búsqueda automática para
  tickers menos conocidos.
- **Tipos de cambio:** **open.er-api.com**, con caché durante 6 horas en memoria y en disco.
- Sin cuentas, claves de API ni servidor propio. Son servicios públicos gratuitos (justETF y
  Onvista no son API oficiales con compromiso de servicio): si limitan las consultas o fallan,
  Faro muestra el error en español y conserva el último precio guardado.
- **Caché local de cotizaciones:** los últimos precios por activo y moneda base, los tipos de
  cambio y los identificadores de CoinGecko se guardan en `quote_cache.json` con escritura
  atómica. Al abrir Faro se cargan al instante, por lo que el valor total aparece sin esperar a la
  red. Si un activo guardado estaba pendiente, se hidrata con la última cotización en caché.
- **Carga instantánea y actualización en segundo plano:** al volver a la app se pintan primero los
  valores guardados y, si las cotizaciones tienen más de **1 minuto**, se lanzan en paralelo a los
  **1,5 segundos** sin bloquear la interfaz. Se puede desactivar con «Actualizar al abrir la app»
  en Ajustes. También hay actualización manual de toda la cartera y de cada activo. Al cambiar la
  moneda base se actualizan todas las cotizaciones.
- **Modo sin conexión:** Faro detecta la pérdida de red y no lanza consultas que fallarían. Muestra
  los últimos precios guardados sin marcar errores por activo y la tarjeta de cotizaciones indica
  «Sin conexión · últimos precios guardados» con su hora. Al recuperar internet se actualizan
  automáticamente las cotizaciones (si la actualización automática está activada). En el alta y la
  edición de activos, si falla la red se reutiliza la última cotización en caché y se avisa de
  ello. Los tipos de cambio guardados permiten cambiar de moneda sin conexión mientras no caduquen.
- El alta de un ETF/ETC consulta la cotización en cuanto se escribe un ISIN válido; la de un fondo,
  con su ISIN; y la de una cripto, con su ticker. Los activos existentes sin identificador pueden
  guardarse igualmente y conservan su último precio como respaldo manual.

### Copias de seguridad

- Exportación e importación mediante el selector de archivos de Android (SAF).
- Copia **JSON legible** o **cifrada con contraseña** (AES-256-GCM).
- La importación valida y sanea todos los datos antes de sustituir la cartera actual.
- Las copias incluyen el ISIN, los metadatos de la última cotización (`priceUpdatedAt` y
  `priceSource`), el icono personalizado, la exclusión del total y el orden manual; son campos
  opcionales, así que las copias antiguas siguen siendo compatibles.
- Las copias en claro piden confirmación antes de reemplazar los activos.
- Nombres de archivo con fecha: `faro-copia-YYYYMMDD-HHmm.json` y
  `faro-copia-cifrada-YYYYMMDD-HHmm.json`.

### Google Drive (opcional)

- Conexión con Google mediante Google Identity Services; no hay backend ni cliente OAuth
  embebido en el código.
- Copia manual y restauración desde un único archivo `Faro-backup.json` en la raíz de Mi unidad.
- Copia automática diaria con WorkManager (solo con conexión), aunque no se abra la app.
- Cifrado opcional de la copia de Drive; la contraseña se guarda protegida con el Android Keystore
  para que la copia automática funcione sin pedirla cada día.
- Estado de la última copia, avisos de reconexión y errores en español.

> Para que Google Drive funcione hay que crear una vez un cliente OAuth de Android en Google Cloud.
> Los pasos exactos están en **[docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md)**.

### Protección de datos

- **Bloqueo con contraseña o huella:** Faro pide la contraseña (o la huella, en Android 9 o
  superior con biometría fuerte) al abrirse y al volver desde segundo plano. Sin desbloquear no se
  muestran la cartera ni los precios guardados.
- **Cifrado en reposo:** con la protección activa, `portfolio.json` y `quote_cache.json` se guardan
  cifrados con **AES-256-GCM**. La clave de datos es aleatoria y se envuelve con la contraseña
  (PBKDF2-HMAC-SHA256, 310.000 iteraciones) o con una clave del Android Keystore que exige huella.
  La clave solo vive en memoria mientras Faro está desbloqueado.
- **Migración transparente:** al activar la protección se cifran los archivos existentes; al
  desactivarla se reescriben en claro. Si algo falla, Faro mantiene la protección anterior.
- **Las copias de seguridad no cambian:** el formato `faro-backup` v1 y su cifrado opcional siguen
  igual; la protección local solo afecta a los datos guardados en el dispositivo.
- Botón **Bloquear ahora** y cambio de contraseña desde Ajustes. La contraseña no se guarda en
  ningún sitio: si se olvida, no hay recuperación de los datos locales.

---

## APK de la entrega

| Dato | Valor |
|---|---|
| APK firmado | [`dist/Faro-v1.0.0-release.apk`](dist/Faro-v1.0.0-release.apk) |
| Paquete | `com.faro.finanzas` |
| Versión | `1.0.0` (versionCode 1) |
| SDK mínimo | Android 8.0 (API 26) |
| SDK objetivo | Android 16 (API 36) |
| Firma | APK Signature Scheme v2, RSA 4096 |
| Huella SHA-256 del certificado | `CD:B6:50:2C:05:19:3E:27:C4:0F:04:55:DA:AF:21:5D:B2:A3:8B:98:1F:9F:A9:2C:76:85:F8:90:82:5F:BF:35` |

Instalación en un dispositivo o emulador con depuración USB:

```bash
adb install -r dist/Faro-v1.0.0-release.apk
```

El APK está firmado y listo para instalar. No se ha publicado en Google Play.

---

## Compilar y probar

### Requisitos

- JDK 17.
- Android SDK Platform 36 y Build-Tools 36.0.0.
- `local.properties` con `sdk.dir=/ruta/a/Android/Sdk` o la variable `ANDROID_HOME` configurada.
- No se necesita `google-services.json`: la autenticación de Drive se configura en Google Cloud y
  se identifica por el nombre de paquete y la huella del certificado de firma.

### Comandos

```bash
# Pruebas unitarias
./gradlew :app:testDebugUnitTest

# Variante de depuración (paquete com.faro.finanzas.debug)
./gradlew :app:assembleDebug

# Variante de release, minificada y firmada
./gradlew :app:assembleRelease

# Pruebas + release + copia a dist/ + verificación de firma + SHA-256
./scripts/build-release.sh
```

Salidas:

- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`
- `dist/Faro-v1.0.0-release.apk`
- `dist/SHA256SUMS`

Para verificar la firma y el paquete:

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose --print-certs \
  dist/Faro-v1.0.0-release.apk
$ANDROID_HOME/build-tools/36.0.0/aapt2 dump badging \
  dist/Faro-v1.0.0-release.apk | head
```

### Pruebas unitarias

La lógica de negocio, las cotizaciones, la caché local, la protección de datos, los iconos y el
formato de las copias están cubiertos por **73 pruebas en 11 suites**, todas en verde:

| Suite | Qué cubre |
|---|---|
| `PortfolioMathTest` | Valor actual, coste, precio medio, plusvalía, porcentajes, distribución por clase y por activo, exclusión del total, orden manual y conversión de moneda. |
| `PortfolioOpsTest` | Compras, ajustes de cantidad al alza y a la baja, comisiones y borrado. |
| `QuoteServiceTest` | Elegibilidad e identidad de cotización, CoinGecko, justETF, Onvista, FX con caché y errores en español (con transporte HTTP falso). |
| `QuoteCacheTest` | Hidratación de activos desde caché, persistencia y poda de cotizaciones/FX/ids, recuperación de archivos corruptos, fallback sin conexión en formularios y caducidad de tipos de cambio. |
| `BackupCodecTest` | Ida y vuelta JSON, cifrado, contraseña incorrecta, validación, ISIN, metadatos de cotización, icono, exclusión del total y orden manual. |
| `FormattingTest` | Importes, porcentajes, precios, cantidades y fechas en formato español. |
| `DecimalInputTest` | Entrada decimal con coma o punto, límites y normalización. |
| `IsinValidatorTest` | Validación de ISIN y normalización del texto introducido. |
| `DriveMultipartTest` | Construcción del cuerpo multipart de la API de Google Drive. |
| `VaultCryptoTest` | Envoltura de la clave con contraseña, PBKDF2, AES-256-GCM con AAD, detección de manipulación, truncados y metadatos inválidos. |
| `LocalDataProtectionTest` | Cartera y caché cifradas, migración plano ↔ cifrado, bloqueo, clave incorrecta y códec de archivos locales. |

---

## Arquitectura

Aplicación de una sola actividad con Jetpack Compose y un único `MainViewModel`. La lógica de
dominio es pura y testeable; la persistencia y la red quedan aisladas en repositorios y clientes.

| Paquete | Responsabilidad |
|---|---|
| `model/` | `Asset`, `Purchase`, `AssetCategory`, `AssetIcons` y serialización de `BigDecimal`. |
| `domain/` | `PortfolioMath`, `PortfolioOps` e `IsinValidator`: cálculos y reglas sin Android. |
| `data/` | `PortfolioRepository` (JSON local atómico), `SettingsRepository` y `SecureSecretStore`. |
| `quotes/` | `QuoteEligibility` y `QuoteService`: proveedores gratuitos (justETF, Onvista, CoinGecko, open.er-api.com), análisis de respuestas, FX y errores en español. `QuoteCacheStore` y `QuoteCache`: caché persistente de cotizaciones, FX e identificadores, e hidratación de activos. |
| `backup/` | `BackupCodec`, modelos de copia y lectura/escritura mediante SAF. |
| `drive/` | Autorización, API REST de Drive, sincronización, WorkManager y errores en español. |
| `ui/` | Pantallas Compose, componentes, tema, tipografía y navegación. |
| raíz | `FaroApp` (contenedor manual), `MainActivity`, `MainViewModel`. |

### Tecnología

- Kotlin 2.1.21, Jetpack Compose con Material 3 (BOM 2025.06.00).
- AGP 8.13.0, Gradle 8.13, compileSdk/targetSdk 36, minSdk 26.
- Navigation Compose, Lifecycle, WorkManager 2.10.1.
- Google Play Services Auth 22.0.0 (`AuthorizationClient`) y OkHttp 4.12.0 para Drive y las
  consultas de cotizaciones.
- kotlinx.serialization 1.8.1.
- R8 y reducción de recursos en release.
- Tipografías Instrument Serif y Manrope incluidas con sus licencias SIL OFL.

### Datos y privacidad

- La cartera se guarda en `portfolio.json` dentro del almacenamiento privado de la app, con
  escritura atómica (archivo temporal + `fsync` + rename).
- La caché de cotizaciones, tipos de cambio e identificadores de CoinGecko vive en
  `quote_cache.json`, también con escritura atómica y recuperación silenciosa si se daña.
- Con la **protección de datos** activa, ambos archivos se cifran con AES-256-GCM y solo se leen
  tras desbloquear. La clave de datos se guarda envuelta en `faro_lock.json` (con la contraseña o
  con una clave del Android Keystore que exige huella); la contraseña y la huella no se almacenan.
- Los ajustes viven en `SharedPreferences` (tema, moneda base y preferencias; no contienen la
  cartera).
- No hay servidor propio, analítica ni publicidad. `android:allowBackup="false"`.
- Los tokens de Google Drive son de corta duración y nunca se guardan en disco.
- La contraseña de cifrado de Drive se cifra con una clave AES no exportable del Android Keystore.
- Faro solo accede al archivo de copia que crea, gracias al permiso `drive.file`.
- Las consultas de cotización envían únicamente el ISIN o ticker del activo y la moneda base a
  los proveedores públicos; la cartera completa nunca se envía.

---

## Formato de copia

Las copias en claro son JSON legible con esta forma:

```json
{
  "format": "faro-backup",
  "version": 1,
  "createdAt": 1797345000000,
  "encrypted": false,
  "payload": {
    "baseCurrency": "EUR",
    "assets": [
      {
        "id": "…",
        "name": "MSCI World",
        "symbol": "VWCE",
        "category": "etf",
        "currentPrice": "128.4",
        "purchases": [
          {
            "id": "…",
            "quantity": "12",
            "unitPrice": "105.2",
            "fee": "1.95",
            "date": "2025-09-15",
            "note": "Aportación inicial"
          }
        ],
        "isin": "IE00B4L5Y983",
        "priceUpdatedAt": 1797345000000,
        "priceSource": "justETF · XETRA"
      }
    ]
  }
}
```

Los campos `isin`, `priceUpdatedAt` y `priceSource` son opcionales: las copias generadas con
versiones anteriores se importan sin problema y se sanean al cargarlas.

Las copias cifradas envuelven la carga útil en un documento con metadatos:

- Derivación de clave **PBKDF2-HMAC-SHA256**, 310.000 iteraciones y sal de 16 bytes.
- Cifrado **AES-256-GCM** con IV de 12 bytes y etiqueta de 128 bits.
- Datos autenticados adicionales: `faro-backup:v1`.
- Contraseña mínima de 8 caracteres; tamaño máximo de archivo: 10 MB.

La importación comprueba formato, versión, moneda, límites numéricos, fechas, ISIN e identificadores,
y sanea los datos antes de mostrarlos. Después, sustituye la cartera actual.

---

## Firma y keystore

| Dato | Valor |
|---|---|
| Keystore | `keystore/faro-release.jks` |
| Alias | `faro` |
| Contraseñas | `keystore/keystore.properties` (permisos 600) |
| Clave | RSA 4096, validez 10.000 días |
| SHA-1 del certificado | `97:AB:F6:6B:76:54:31:3B:6A:B0:8F:D4:1C:8F:48:2B:B5:CC:F7:2A` |
| SHA-256 del certificado | `CD:B6:50:2C:05:19:3E:27:C4:0F:04:55:DA:AF:21:5D:B2:A3:8B:98:1F:9F:A9:2C:76:85:F8:90:82:5F:BF:35` |

> **Importante:** guarda una copia de seguridad de `keystore/faro-release.jks` y de
> `keystore/keystore.properties` en un lugar privado y seguro. Es la única copia existente en el
> proyecto. Sin esa clave no se pueden publicar actualizaciones que Android acepte sobre la app ya
> instalada. El directorio `keystore/` está excluido de Git.

Para probar Google Drive con una compilación de depuración hay que registrar también el paquete
`com.faro.finanzas.debug` y la huella SHA-1 del keystore de depuración:

```bash
keytool -list -v -keystore ~/.android/debug.keystore \
  -alias androiddebugkey -storepass android
```

---

## Google Drive: configuración

Faro no incluye credenciales de Google. Para activar la conexión hay que crear una vez un cliente
OAuth de tipo **Android** en Google Cloud con:

- Nombre de paquete: `com.faro.finanzas`
- Huella SHA-1: `97:AB:F6:6B:76:54:31:3B:6A:B0:8F:D4:1C:8F:48:2B:B5:CC:F7:2A`

Además hay que habilitar la **Google Drive API** y configurar la pantalla de consentimiento OAuth.
El proceso completo, con solución de problemas y el error 10, está en
**[docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md)**.

---

## Estado de pruebas

Probado manualmente sobre el APK de release en un emulador Pixel 8a con Android 16 (API 36) y en
un POCO F1 con Android 15:

- Alta de activos de varias clases, edición y borrado.
- Alta de ETF/ETC por ISIN con cotización automática de justETF, fondo por ISIN con valor
  liquidativo de Onvista y cripto por ticker con precio de CoinGecko, usando datos reales.
- Precio de compra vacío rellenado automáticamente con la cotización; valor actual calculado a
  partir de participaciones o cantidad; refresco manual de un activo y de toda la cartera.
- Arranque en frío con caché: los valores guardados aparecen al instante y las cotizaciones se
  renuevan en segundo plano a los pocos segundos, actualizando el valor total en pantalla.
- Modo avión con la caché creada: la cartera muestra los últimos precios sin errores por activo,
  la tarjeta indica «Sin conexión · últimos precios guardados», los activos pendientes se
  hidratan desde la caché y el buscador del formulario reutiliza la última cotización guardada.
- Recuperación de conexión: al desactivar el modo avión, Faro vuelve a actualizar las cotizaciones
  automáticamente y la tarjeta pasa a «Actualizado».
- Fallo de red simulado: se conserva el último precio, se muestra el error en español y el activo
  pendiente no distorsiona el total ni la distribución.
- Activo pendiente sin cotización («Sin cotización», sin −100 % ficticio) y recuperación al
  corregir el identificador.
- Cambio de moneda base EUR → USD → EUR con conversión de importes y cotizaciones; intento sin
  conexión ni tipo de cambio en caché cancelado sin modificar los datos.
- Compras: alta, edición, borrado y ajuste de cantidad al alza y a la baja.
- Cartera con varios activos, filtros, distribución, tema claro/oscuro y selector de fechas.
- Exportación e importación de copias en claro y cifradas; contraseña incorrecta y confirmación
  antes de reemplazar la cartera.
- Protección de datos con contraseña: activación desde Ajustes, cifrado de `portfolio.json` y
  `quote_cache.json` (cabecera `FAROENC1`), arranque bloqueado, rechazo de contraseña incorrecta,
  desbloqueo, cambio de contraseña (la antigua deja de valer), bloqueo manual, auto-bloqueo al
  pasar a segundo plano y desactivación con vuelta a JSON plano.
- Flujo de conexión con Google Drive: se abre la pantalla de acceso de Google Play Services y,
  al cancelar, Faro muestra «Autorización cancelada.» sin cerrarse.

También se han verificado en el emulador de depuración Pixel 8a (API 36) la distribución por cada
activo al filtrar por clase, la reordenación manual persistente, el cambio de icono, la exclusión
individual del total y la distribución, y el importe monetario de la plusvalía o pérdida en las
cards de la cartera.

Limitaciones conocidas y transparencia:

- **No se ha podido probar una conexión real con Google Drive** (subida, restauración y copia
  automática) porque el entorno de desarrollo no tiene una cuenta de Google ni un cliente OAuth
  de Google Cloud. Hace falta completar la configuración de
  [docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md) en un dispositivo con cuenta de Google.
- El desbloqueo con **huella** no se ha podido verificar de extremo a extremo en el entorno de
  desarrollo porque el emulador de pruebas no tiene una huella configurada; el flujo con contraseña
  sí está probado. La huella usa el `BiometricPrompt` del sistema y una clave del Android Keystore.
- Si se olvida la contraseña de protección, no hay forma de recuperar los datos locales: es una
  decisión de diseño. Las copias de seguridad exportadas antes siguen siendo válidas.
- Las cotizaciones dependen de servicios públicos gratuitos sin contrato de nivel de servicio:
  CoinGecko puede limitar las consultas, y justETF y Onvista son endpoints públicos no oficiales
  que podrían cambiar o limitar el acceso. Faro avisa en español y mantiene el último precio
  guardado; siempre se puede volver a actualizar manualmente.
- Los tipos de cambio son diarios y se cachean 6 horas en memoria y en disco; al cambiar de moneda
  base puede haber diferencias mínimas de redondeo según el momento de la consulta. Sin conexión,
  se usa el tipo guardado mientras no caduque.
- Sin conexión se muestran los últimos precios disponibles, que pueden tener minutos u horas de
  antigüedad; la tarjeta de cotizaciones indica la hora de la última actualización. La caché local
  no se sincroniza entre dispositivos y se guarda por dispositivo.
- La caché conserva hasta 200 cotizaciones recientes (por activo y moneda base); si se supera ese
  límite, se descartan las más antiguas.
- Los activos existentes sin ISIN o ticker válido no reciben cotización automática y conservan su
  último precio como respaldo manual.
- No hay pruebas de interfaz automatizadas (instrumentadas); las pruebas automáticas cubren la
  lógica de dominio, las cotizaciones con un transporte HTTP falso, el formato y el códec de
  copias.

---

## Documentación y licencias

- [Configuración de Google Drive](docs/GOOGLE_DRIVE_SETUP.md)
- [Licencia SIL OFL de Instrument Serif](docs/OFL-InstrumentSerif.txt)
- [Licencia SIL OFL de Manrope](docs/OFL-Manrope.txt)

Faro se distribuye como proyecto personal. Las tipografías se usan bajo SIL Open Font License.
