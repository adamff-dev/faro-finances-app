# Configurar Google Drive en Faro

Faro puede guardar una copia de tu cartera en Google Drive y restaurarla desde allí. La app no
incluye credenciales de Google ni un servidor propio: Google identifica la aplicación por su
**nombre de paquete** y la **huella SHA-1 del certificado con el que está firmada**. Por eso hay
que crear una vez un cliente OAuth de Android en Google Cloud.

Esta configuración es necesaria **solo para usar Google Drive**. El resto de Faro (cartera,
compras, copias en archivo y cifrado local) funciona sin ella.

---

## Lo que necesitas

- Una cuenta de Google Cloud (puede ser la misma cuenta de Google que uses en el móvil).
- Un dispositivo Android real con Google Play Services y una cuenta de Google añadida.
  Los emuladores sin Play Store no pueden completar el acceso.
- El APK de release de Faro instalado:
  `dist/Faro-v1.0.0-release.apk`.
- Datos de firma de Faro:

  | Dato | Valor |
  |---|---|
  | Nombre de paquete | `com.faro.finanzas` |
  | SHA-1 del certificado de release | `97:AB:F6:6B:76:54:31:3B:6A:B0:8F:D4:1C:8F:48:2B:B5:CC:F7:2A` |
  | SHA-256 del certificado de release | `CD:B6:50:2C:05:19:3E:27:C4:0F:04:55:DA:AF:21:5D:B2:A3:8B:98:1F:9F:A9:2C:76:85:F8:90:82:5F:BF:35` |

  Puedes comprobar la huella del APK instalado con:

  ```bash
  $ANDROID_HOME/build-tools/36.0.0/apksigner verify --print-certs \
    dist/Faro-v1.0.0-release.apk
  ```

---

## Paso 1. Crear un proyecto en Google Cloud

1. Entra en <https://console.cloud.google.com/>.
2. Arriba a la izquierda, abre el selector de proyectos y pulsa **Nuevo proyecto**.
3. Ponle un nombre, por ejemplo `Faro`, y crea el proyecto.
4. Asegúrate de que el proyecto `Faro` está seleccionado antes de seguir.

No hace falta activar facturación para este uso personal.

---

## Paso 2. Habilitar la Google Drive API

1. En el menú lateral, ve a **APIs y servicios → Biblioteca**.
2. Busca **Google Drive API**.
3. Abre el resultado y pulsa **Habilitar**.

Sin este paso, la conexión puede llegar a funcionar pero la primera copia fallará con un error
HTTP 403 de Google Drive.

---

## Paso 3. Configurar la pantalla de consentimiento OAuth

Google ha ido renombrando esta sección; según la fecha verás **Pantalla de consentimiento OAuth**
o **Google Auth Platform**. Los conceptos son los mismos.

1. Ve a **APIs y servicios → Pantalla de consentimiento OAuth**
   (o **Google Auth Platform → Descripción general**).
2. Si es la primera vez, pulsa **Comenzar** / **Configurar**.
3. Rellena los datos básicos:
   - **Nombre de la aplicación:** `Faro`
   - **Correo de asistencia:** tu correo
   - **Correo del desarrollador:** tu correo
4. En **Público / Audience**, elige **Externo**.
   - Para uso personal, deja la app en **Testing** y añade tu propia cuenta de Google en
     **Usuarios de prueba**.
   - Si quieres que cualquier persona pueda conectar su cuenta, publica la app
     (**Publicar aplicación**). Google puede pedirte verificación si la app se distribuye
     públicamente; para uso personal normalmente basta con Testing.
5. En **Acceso a datos / Scopes**, añade estos permisos si la consola te los pide:
   - `openid`
   - `email`
   - `https://www.googleapis.com/auth/drive.file`

   Faro solo necesita `drive.file`: acceso a los archivos que la propia app crea o abre con el
   selector de Google. No puede ver el resto de tu Drive.

> Si la app está en modo Testing y tu cuenta no aparece como usuario de prueba, Google bloqueará
> el acceso. Añádela antes de probar.

---

## Paso 4. Crear el cliente OAuth de Android

1. Ve a **APIs y servicios → Credenciales**.
2. Pulsa **Crear credenciales → ID de cliente de OAuth**.
3. En **Tipo de aplicación**, elige **Android**.
4. Rellena:
   - **Nombre:** `Faro Android`
   - **Nombre del paquete:** `com.faro.finanzas`
   - **Huella digital SHA-1:** `97:AB:F6:6B:76:54:31:3B:6A:B0:8F:D4:1C:8F:48:2B:B5:CC:F7:2A`
5. Pulsa **Crear**.

No necesitas descargar ningún JSON ni copiar un client ID en el proyecto: la app usa
`AuthorizationClient` de Google Play Services y Google resuelve el cliente por paquete + firma.

### Si pruebas con una compilación de depuración

La variante debug usa otro paquete y otra firma. Crea un segundo cliente OAuth de Android con:

- Paquete: `com.faro.finanzas.debug`
- SHA-1 del keystore de depuración. Puedes obtenerlo con:

  ```bash
  keytool -list -v -keystore ~/.android/debug.keystore \
    -alias androiddebugkey -storepass android
  ```

El APK de release entregado usa el paquete y la SHA-1 indicados al principio; para él no hace falta
el cliente de depuración.

---

## Paso 5. Esperar la propagación e instalar

Google tarda unos minutos en reconocer un cliente OAuth nuevo (a veces hasta 15–30 minutos).

1. Instala el APK de release en el móvil:

   ```bash
   adb install -r dist/Faro-v1.0.0-release.apk
   ```

2. Comprueba que el dispositivo tiene una cuenta de Google en
   **Ajustes de Android → Cuentas**.
3. Abre Faro.

---

## Paso 6. Conectar Faro con Drive

1. En Faro, ve a **Ajustes → Google Drive**.
2. Pulsa **Conectar Google Drive**.
3. Elige la cuenta de Google.
4. Acepta los permisos. La primera vez puede aparecer una pantalla de consentimiento adicional.
5. Cuando vuelvas a Faro, la tarjeta mostrará la cuenta conectada y el archivo
   `Faro-backup.json`.
6. Pulsa **Hacer copia** para crear la primera copia, o activa **Copia automática diaria**.

### Qué ocurre a partir de ahí

- Faro crea o actualiza **un único archivo** llamado `Faro-backup.json` en la raíz de Mi unidad.
  No crea una copia nueva cada día: sobrescribe la anterior.
- **Restaurar** descarga ese archivo y, si la copia está cifrada, pide su contraseña. Después
  muestra una confirmación con el número de activos de la copia y de la cartera actual antes de
  reemplazarla. Al confirmar aparece un aviso con **Deshacer** que restaura la cartera y la moneda
  base anteriores mientras Faro siga desbloqueado; al bloquear la app se descarta.
- **Copia automática diaria** usa WorkManager: se ejecuta cada 24 horas, solo con conexión, aunque
  no abras la app. Al activarla se hace una copia inmediata.
- Si el acceso necesita que vuelvas a autorizar, la tarjeta muestra el aviso y el botón
  **Reconectar Google Drive**.
- Si activas **Cifrar copia en Drive**, la contraseña se guarda cifrada con el Android Keystore.
  Si olvidas esa contraseña, las copias cifradas de Drive no se pueden recuperar.
- La **protección local** de Faro (contraseña obligatoria y huella opcional en Ajustes) es
  independiente del cifrado de Drive: protege `portfolio.json` y `quote_cache.json` en el
  dispositivo, mientras que la contraseña de Drive cifra el archivo `Faro-backup.json`. La copia
  automática diaria se omite si Faro está bloqueado.

---

## Solución de problemas

| Mensaje o síntoma | Causa probable | Solución |
|---|---|---|
| «Google Drive no está configurado para esta instalación (error 10)» | No existe un cliente OAuth de Android para el paquete y la SHA-1 del APK instalado, o Google aún no lo ha propagado. | Revisa el paquete y la huella con `apksigner`; crea o corrige el cliente OAuth; espera unos minutos y reinstala el APK correcto. |
| La pantalla de Google dice que la app no está verificada o que el acceso está bloqueado | La app está en Testing y tu cuenta no es usuario de prueba, o la pantalla de consentimiento está incompleta. | Añade tu cuenta en **Usuarios de prueba** o publica la app; completa los datos de la pantalla de consentimiento. |
| «Google Drive respondió con un error (403)» | La Google Drive API no está habilitada en el proyecto. | Actívala en **APIs y servicios → Biblioteca → Google Drive API**. |
| «Autorización cancelada.» | Se cerró la pantalla de acceso de Google. | Vuelve a pulsar **Conectar Google Drive** y completa el acceso. |
| «No hay ninguna cuenta de Google disponible en el dispositivo.» | El dispositivo o emulador no tiene una cuenta de Google. | Añade una cuenta en los ajustes del dispositivo o usa un móvil real con Play Store. |
| «No se pudo iniciar sesión con Google…» | Play Services no pudo completar el acceso. | Comprueba la cuenta, la conexión y que Play Services esté actualizado. |
| «Sin conexión a internet.» | No hay red. | Conecta el dispositivo y reintenta. |
| «Falta la contraseña de cifrado…» | Se activó el cifrado de Drive pero no hay contraseña guardada (por ejemplo, tras borrar datos de la app). | En Ajustes, configura de nuevo la contraseña de la copia de Drive. |
| La copia automática no se ejecuta | WorkManager espera a tener conexión o el sistema pospone el trabajo. | Abre la app y usa **Hacer copia**; revisa el estado en la tarjeta de Drive. |

### Comprobar la firma del APK

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --verbose --print-certs \
  dist/Faro-v1.0.0-release.apk
```

Debe aparecer `Verifies`, el esquema v2 activo y la huella SHA-1 indicada arriba. Si instalaste una
compilación de depuración, su paquete y su firma son distintos y necesitan su propio cliente OAuth.

---

## Privacidad y seguridad

- Faro no tiene backend propio ni analítica. La cartera se guarda en el dispositivo.
- El token de acceso de Google es de corta duración y **no se guarda** en disco.
- El permiso `drive.file` limita el acceso al archivo de copia que crea Faro.
- La contraseña de cifrado de Drive se protege con una clave AES no exportable del Android Keystore.
- Si activas la protección local, la cartera y la caché se cifran en el dispositivo con AES-256-GCM;
  la clave de datos se envuelve con tu contraseña local (PBKDF2-HMAC-SHA256, 600.000 iteraciones) y,
  opcionalmente, con una clave del Android Keystore que exige huella. Esa protección no cambia el
  formato de `Faro-backup.json` (`faro-backup` v1, 310.000 iteraciones si la copia está cifrada).
- Desinstalar Faro no borra `Faro-backup.json` de tu Drive. Puedes eliminarlo desde Google Drive o
  revocar el acceso de Faro en <https://myaccount.google.com/permissions>.

---

## Estado de esta entrega

La configuración de Google Cloud **no se puede automatizar desde el proyecto**: depende de tu
cuenta y de tus credenciales. En el entorno de desarrollo se comprobó que Faro abre correctamente
la pantalla de acceso de Google Play Services y que cancelar vuelve a la app con un mensaje claro,
pero **no se pudo probar una conexión real, una subida, una restauración ni la copia automática**
porque no había una cuenta de Google ni un cliente OAuth disponibles. El flujo de restauración con
contraseña, confirmación y «Deshacer» está implementado y comparte código con la importación de
archivos, pero también requiere una cuenta y un cliente OAuth reales para verificarse de extremo a
extremo. Una vez completados los pasos de esta guía en un móvil real, esas funciones quedan
operativas.
