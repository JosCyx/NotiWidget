# NotiWidget

Widget nativo para Android que muestra las notificaciones activas en una lista desplazable con diseño Material You, pensado para el panel de widgets de la pantalla de bloqueo y la pantalla de inicio en Android 14 a 17.

El proyecto nació para mantener limpia la pantalla de bloqueo principal en un Google Pixel 9 Pro y consultar o gestionar las alertas pendientes desde el panel de widgets con la misma estética dinámica del sistema, sin enviar ningún dato fuera del dispositivo.

---

## Para qué sirve

- Mantener la pantalla de bloqueo libre de tarjetas de notificaciones y consultarlas solo al deslizar hacia el panel de widgets o desde la pantalla de inicio.
- Ver notificaciones en orden cronológico inverso (más reciente arriba), con ícono de la aplicación, nombre, hora, título y cuerpo del mensaje (con soporte para estilos expandidos y líneas múltiples).
- Abrir la aplicación correspondiente tocando la tarjeta, descartar notificaciones individuales con el botón de cierre o limpiar toda la bandeja desde el pie del widget.
- Ocultar automáticamente el contenido sensible mientras el teléfono está bloqueado y revelarlo tras el desbloqueo (incluido desbloqueo facial en pantalla de bloqueo), sin ocultar el widget de la pantalla de inicio.
- Personalizar la opacidad del fondo, la opacidad de las tarjetas, la visibilidad del encabezado y qué botones de acción aparecen al pie del widget.

---

## Privacidad y seguridad

- **Cero permisos de red:** `android.permission.INTERNET` y `android.permission.ACCESS_NETWORK_STATE` están excluidos del `AndroidManifest.xml`. El workflow de integración continua audita tanto el manifiesto fusionado como el binario compilado con `aapt2 dump permissions`.
- **Permisos declarados en el manifiesto:** únicamente `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `android.permission.FOREGROUND_SERVICE` y `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`, para abrir el ajuste de batería y ejecutar la protección silenciosa contra el congelador de aplicaciones. No solicita `POST_NOTIFICATIONS` ni permisos de red.
- **Almacenamiento estrictamente local en memoria:** las notificaciones activas, íconos escalados y `PendingIntent` viven solo en memoria RAM mientras están vigentes y se limpian al descartarse o desconectarse el servicio. No existen bases de datos de mensajes ni telemetría.
- **Aislamiento de acciones internas:** el receptor público del widget (`NotiWidgetProvider`) únicamente acepta `android.appwidget.action.APPWIDGET_UPDATE`. Todas las acciones internas (abrir notificación, descartar ítem, limpiar todo, actualizar lista, abrir historial) se enrutan a `WidgetActionReceiver`, declarado con `android:exported="false"`.
- **Registro local de errores:** `AppErrorLogger` guarda hasta 150 líneas de diagnóstico en el archivo privado `notiwidget_errors.log` para facilitar la depuración desde la propia app (ver, copiar o limpiar), sin salir del dispositivo.

---

## Arquitectura y cómo está construido

NotiWidget está escrito completamente en Kotlin con Gradle Kotlin DSL (AGP 9.5.3 y Gradle 9.6.0), `minSdk = 34` (Android 14) y `compileSdk = 37` / `targetSdk = 37` (Android 17). No utiliza Jetpack Glance ni dependencias de red: implementa `AppWidgetProvider` con `RemoteViews.RemoteCollectionItems` sobre un `ListView` nativo y colores dinámicos del sistema (`@android:color/system_neutral1_*`, `system_neutral2_*`, `system_accent1_*`).

### Estructura de módulos

```text
app/src/main/java/com/pixel/notiwidget/
├── NotiWidgetApp.kt                     # Inicializa AppErrorLogger y el manejador global de fallos
├── model/
│   └── NotificationItem.kt              # Modelo inmutable en memoria de cada notificación
├── data/
│   ├── NotificationRepository.kt        # Estado reactivo (StateFlow), caché e IDs estables de 64 bits
│   └── WidgetPreferences.kt             # Preferencias de estilo, privacidad y visibilidad de botones
├── service/
│   ├── NotiListenerService.kt           # NotificationListenerService + receptor de bloqueo/desbloqueo
│   ├── LockStateKeepAliveService.kt     # Foreground Service specialUse silencioso contra el congelador
│   └── NotificationFilter.kt            # Lógica pura de filtrado, ordenación y extracción de cuerpo
├── widget/
│   ├── NotiWidgetProvider.kt            # Construye RemoteViews, diferencia bloqueo vs inicio y envía IPC
│   └── WidgetActionReceiver.kt          # Receptor interno (exported=false) para acciones del widget
├── ui/
│   └── MainActivity.kt                  # Pantalla Material 3 de configuración, permisos y visor de logs
└── util/
    └── AppErrorLogger.kt                # Registro local rotativo de errores y excepciones
```

### Detalles técnicos clave

1. **Filtrado y prevención de `TransactionTooLargeException`:**
   - Excluye notificaciones de la propia app, notificaciones continuas (`FLAG_ONGOING_EVENT`), resúmenes redundantes de grupo (`FLAG_GROUP_SUMMARY` cuando existen notificaciones hijas del mismo `groupKey`) y, opcionalmente, paquetes técnicos del sistema (`android`, `com.android.systemui`).
   - Limita el lote enviado al widget a las **20 notificaciones más recientes** (`NotificationFilter.DEFAULT_MAX_ITEMS = 20`), escala los íconos a `48–64 px` en `ARGB_8888` (convirtiendo bitmaps `HARDWARE` cuando es necesario) y usa un `LruCache` de 32 entradas por paquete.
   - Asigna IDs estables de 64 bits mediante `AtomicLong` en `NotificationRepository` para evitar colisiones de `hashCode()` en `RemoteCollectionItems`.

2. **Privacidad en pantalla de bloqueo sin congelamiento:**
   - En Android 16/17, el congelador de aplicaciones (`CachedAppOptimizer`) puede suspender procesos enlazados únicamente por `NotificationListenerService` tras unos segundos de inactividad y descartar broadcasts como `ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON`.
   - Cuando la opción *Ocultar contenido con pantalla bloqueada* está activa, `LockStateKeepAliveService` se ejecuta como Foreground Service de tipo `specialUse` (`oom_adj=200`) con canal silencioso (`IMPORTANCE_MIN`, `VISIBILITY_SECRET`) y sin permiso `POST_NOTIFICATIONS`. Así evita de forma permanente el congelamiento del sistema sin mostrar íconos en la barra de estado, mientras su estado activo se consulta directamente dentro de `MainActivity`.
   - Tras `ACTION_SCREEN_ON`, un sondeo adaptativo en el hilo principal (350 ms durante los primeros 3 s y 700 ms hasta completar 30 s) detecta automáticamente el desbloqueo facial incluso si el usuario permanece en la pantalla de bloqueo sin deslizar al escritorio.
   - `NotiWidgetProvider` consulta `AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY` en cada instancia del widget para redactar únicamente el widget alojado en `keyguard` (`WIDGET_CATEGORY_KEYGUARD`) sin ocultar el widget de la pantalla de inicio (`WIDGET_CATEGORY_HOME_SCREEN`).

---

## Requisitos y compatibilidad

| Plataforma / Dispositivo | Nivel de soporte | Notas |
|---|---|---|
| Google Pixel (Android 16 - 17) | Completo | Soporta panel de widgets en pantalla de bloqueo, pantalla de inicio, colores Material You y ocultamiento automático al bloquear. |
| Android 14 - 15 (API 34 - 35) | Compatible | Funciona en pantalla de inicio (y en pantalla de bloqueo si el lanzador/sistema del equipo habilita `keyguard` widgets). |
| Xiaomi HyperOS / MIUI y Samsung One UI (Android 14+) | Compatible con ajustes | Incluye respaldo automático para pantallas de historial/batería inexistentes y captura segura de excepciones al descartar. Requiere desactivar restricciones de batería del fabricante e *Inicio automático* en MIUI/HyperOS. |
| Android 13 o inferior (API <= 33) | No compatible | Bloqueado por `minSdk = 34`. |

---

## Descarga e instalación (Releases)

1. Ve a la pestaña **Releases** de este repositorio en GitHub y descarga el archivo `.apk` de la versión más reciente (por ejemplo `NotiWidget-v1.0.0.apk`) junto con `SHA256SUMS.txt` si deseas verificar su integridad.
2. Verifica el hash SHA-256 (opcional):
   ```bash
   sha256sum -c SHA256SUMS.txt
   ```
3. Instala la APK directamente en el teléfono o mediante ADB:
   ```bash
   adb install -r NotiWidget-v1.0.0.apk
   ```

---

## Configuración inicial en el teléfono

Al abrir **NotiWidget** por primera vez, completa los tres pasos guiados en la aplicación:

1. **Permitir ajustes restringidos:** en Android 14+ instalado desde APK/ADB, toca el botón *1. Permitir ajustes restringidos*, abre el menú de tres puntos (arriba a la derecha en *Información de la app*) y selecciona **Permitir ajustes restringidos**.
2. **Acceso a notificaciones:** toca *2. Acceso a notificaciones* y habilita **NotiWidget** para leer las alertas activas en tiempo real.
3. **Ignorar optimización de batería:** toca *3. Ignorar optimización de batería* y permite el uso sin restricciones para que el sistema no congele el receptor de bloqueo/desbloqueo.
   - **Nota adicional para Xiaomi (HyperOS / MIUI):** además del paso 3, entra en *Información de la app -> Ahorro de batería -> Sin restricciones* y habilita *Inicio automático*.
4. Añade el widget **Notificaciones Material You** desde el selector de widgets del panel de bloqueo (si tu sistema lo soporta) y/o desde la pantalla de inicio.

---

## Personalización desde la app

Desde `MainActivity` puedes ajustar en tiempo real todos los widgets añadidos:

- **Opacidad del fondo** (0 % a 100 %, completamente transparente por defecto).
- **Opacidad de las tarjetas** (25 % a 100 %).
- **Mostrar encabezado** (título y contador de notificaciones).
- **Auto-descartar notificación al abrirla** (se omite si la pantalla está bloqueada o si el lanzamiento falla).
- **Ocultar notificaciones técnicas del sistema** (`android` y `com.android.systemui`).
- **Ocultar contenido con pantalla bloqueada** (activado por defecto; aplica al widget de pantalla de bloqueo).
- **Visibilidad individual de botones del pie:** mostrar u ocultar por separado **Historial**, **Actualizar** y **Limpiar todo**.
- **Registro de errores:** botones para ver, copiar o limpiar el log local de fallos.

---

## Compilación local y pruebas

### Requisitos

- **JDK 17** (por ejemplo, OpenJDK 17 o Temurin 17).
- **Android SDK** con `platforms;android-37.0` y `build-tools;37.0.0`.
- Archivo `local.properties` en la raíz apuntando al SDK (ignorado por Git), por ejemplo:
  ```properties
  sdk.dir=/ruta/al/Android/Sdk
  ```

### Comandos

```bash
# Ejecutar todas las pruebas unitarias y compilar app-debug.apk
./gradlew testDebugUnitTest assembleDebug --no-daemon

# Auditar permisos incluidos en la APK generada
$ANDROID_HOME/build-tools/37.0.0/aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk
```

Las pruebas unitarias cubren `NotificationFilter` (filtrado por paquete, resúmenes de grupo, sistema, límite de elementos y extracción de texto), `NotificationRepository` (estado de conexión, modo redactado e IDs estables sin colisiones) y `ErrorLogStore` (escritura, rotación y sanitización de líneas).

---

## Integración continua y Releases por tags

El workflow [android-build.yml](.github/workflows/android-build.yml) se ejecuta en cada `push` a `main`, en `pull_request`, de forma manual (`workflow_dispatch`) y al publicar tags con prefijo `v*`:

1. Compila con JDK 17 y Android SDK API 37.
2. Ejecuta `./gradlew testDebugUnitTest assembleDebug`.
3. Verifica con `grep` y `aapt2 dump permissions` que no exista ningún permiso de red.
4. Empaqueta el `.apk` y `SHA256SUMS.txt` como artefactos de compilación.
5. Cuando el evento corresponde a un tag `v*`, crea automáticamente un **GitHub Release** y adjunta `NotiWidget-<tag>.apk` y `SHA256SUMS.txt` listos para descargar.

Ejemplo para publicar una nueva versión:

```bash
git tag v1.0.1
git push origin v1.0.1
```
