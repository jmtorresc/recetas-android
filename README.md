# Coquus para Android

Aplicación nativa de Coquus: Kotlin, Jetpack Compose y Material 3, para móvil y tableta, desde Android 8 (API 26). Guarda una copia de todo el recetario y funciona [sin conexión](#sin-conexión).

Coquus es un recetario para una casa: las recetas con sus ingredientes, pasos y fotos, para consultarlas y cocinar con ellas. Tiene tres aplicaciones, las tres software libre: [Android](https://github.com/jmtorresc/recetas-android), [GNOME](https://github.com/jmtorresc/recetas-desktop) y [web](https://github.com/jmtorresc/recetas-web). Todas se conectan a un servidor de Coquus, cuyo código no es público.

Este es uno de los cuatro repositorios de Coquus: el del servidor (`recetas-server`: API, despliegue y documentación, no público) y uno por aplicación. Para desarrollar, este se clona dentro del repositorio del servidor con el nombre `Android`, junto a `Web` y `Desktop`. Las rutas `docs/…`, `Api/…`, `marca/…` y `./comprobar` que aparecen en este documento y en los comentarios del código se refieren a esa disposición: son del servidor. Los cambios de esta aplicación se confirman, se etiquetan (`android-vX.Y.Z`) y se suben aquí.

## Organización

| Carpeta (`app/src/main/java/com/jamonete/coquus/`) | Contenido |
|---|---|
| `core/` | sin nada de Android: los modelos de la API, los filtros del listado, el buscador (`Search.kt`), lo que hace cada cambio en una receta (`Change.kt`), las portadas dibujadas (las mismas que en la web), las cantidades recalculadas (`Scale.kt`), los tiempos de los pasos (`Cooking.kt`), el formulario de una receta, con lo que se envía a la API (`RecipeForm.kt`), y el recorte y el giro de una foto (`PhotoEdit.kt`) |
| `data/` | la API con OkHttp (`Api.kt`), el inicio de sesión con AppAuth (`Auth.kt`), la sesión y la renovación del token (`Session.kt`), su cifrado con el Keystore (`SecureStore.kt`), la copia local en Room (`CacheDatabase.kt`), la cola de cambios (`Outbox.kt`), los repositorios que las unen, cuándo se sincroniza (`Sync.kt`), también con la aplicación cerrada (`SyncWorker.kt`), las fotos guardadas (`PhotoCache.kt`), los catálogos (`Catalogs.kt`), los borradores (`Drafts.kt`), la cola de fotos por subir (`Uploads.kt`), que sigue con la aplicación cerrada gracias a WorkManager (`UploadWorker.kt`), y sus ficheros (`PhotoFiles.kt`), lo que se está cocinando (`Kitchen.kt`), las alarmas de los temporizadores (`TimerAlarms.kt`) y los ajustes en DataStore (`Settings.kt`) |
| `ui/` | las pantallas en Compose, cada una con su ViewModel cuando tiene estado. `MainScreen.kt` es el armazón: la navegación, los atajos y la receta abierta en cada listado. Cómo se reparte en cada tamaño está en [Móvil y tableta](#móvil-y-tableta) |
| `AppGraph.kt` | las dependencias de la aplicación, a mano, sin marco de inyección |

Las pantallas observan Room, nunca la respuesta de la red: el repositorio pide a la API lo que haya cambiado y lo guarda. Al cerrar sesión se borra la copia.

## Móvil y tableta

Cada tamaño tiene su disposición, y la decide el ancho de la ventana, no el aparato: vale igual al girar, en pantalla partida y en DeX. Los cortes están en `ui/common/Adaptive.kt`.

| Ancho de la ventana | Navegación | Listado y receta | Filtros |
|---|---|---|---|
| menos de 600 dp: un móvil | abajo | una pantalla cada vez | en una hoja que se abre desde abajo |
| desde 600 dp: Galaxy Tab S8 de pie | a un lado | una cada vez, con más columnas | siempre a la vista |
| desde 840 dp: S8+ y S8 Ultra de pie | a un lado | las dos a la vez, con la abierta marcada | siempre a la vista |
| desde 1200 dp: las tres tumbadas | a un lado | las dos a la vez, con el listado más ancho | siempre a la vista |

- **La receta** pone los ingredientes a un lado y los pasos al otro si su panel tiene 640 dp o más.
- **El modo cocina** ocupa toda la pantalla, que no se apaga, con un paso cada vez en letra grande. En una tableta los ingredientes están siempre a la vista: a un lado desde 840 dp, y arriba en una de pie; en un móvil salen en una hoja. Se avanza deslizando, con los botones o con las flechas.
- **El editor** va por pestañas (datos, ingredientes y preparación) si tiene menos de 640 dp. Desde ahí, la preparación está siempre al lado de los ingredientes, y desde 1200 dp se ven las tres partes a la vez, cada una con su desplazamiento.
- **Con teclado:** Ctrl + F busca, Ctrl + N añade una receta, Ctrl + S guarda la que se está escribiendo, Ctrl + 1 a 4 van a cada sección y Esc cierra o vuelve atrás. Meta + / enseña la lista.
- **Con dos aplicaciones a la vez:** en pantalla partida se pueden arrastrar al editor listas, texto y fotos desde la otra.
- **Con ratón o lápiz:** el botón derecho o una pulsación larga sobre una receta abre su menú, y con el lápiz se puede escribir directamente sobre cualquier campo (Android 14 o posterior).

## Sin conexión

La primera vez se descarga el recetario entero, y desde entonces solo lo que cambia. Con el dispositivo en modo avión se puede:

- **Leer, buscar y cocinar** cualquier receta, aunque no se haya abierto nunca. Sus fotos se ven si ya se habían guardado: las pequeñas se guardan solas con una red que no sea de uso medido.
- **Marcar favoritas, valorar, anotar, apuntar que se ha cocinado, escribir, cambiar, borrar y duplicar** recetas, y añadirles fotos. Se ve al momento y se envía al volver la red, aunque la aplicación esté cerrada.

Arriba de cada listado se dice si no hay conexión y cuántos cambios quedan por enviar, y en Cuenta, cuándo se sincronizó por última vez. Si otra persona ha cambiado o borrado la misma receta, o si el servidor no acepta algo, se pregunta qué hacer: lo escrito no se pierde sin decidirlo. Si se cierra la sesión con algo sin enviar, se avisa antes.

Cómo funciona y qué pasa en cada caso: Sincronización y uso sin conexión (`docs/sincronizacion.md`, en el servidor).

| Permiso | Para qué |
|---|---|
| `ACCESS_NETWORK_STATE` | saber cuándo vuelve la red y si es de uso medido. No se pide: se tiene al instalar |

## Lo que apunta cada cuenta

Cada receta lleva, debajo del título, lo que tiene apuntado la cuenta. Solo lo ve ella, menos la media.

- **Valoración**, de una a cinco estrellas, que se puede quitar. Al lado sale la media si ha opinado alguien más. Las tarjetas enseñan la media de todas las cuentas, y el listado se puede ordenar por ella.
- **Cocinada hoy**, con cuándo fue la última vez y cuántas van. Al terminar el modo cocina se ofrece apuntarlo. El día es el del dispositivo, también si se envía más tarde.
- **Notas**, de hasta 2000 caracteres. Ctrl + Intro las guarda, y salir con algo escrito pregunta antes.

## Categorías y etiquetas

- **Ver las de una:** en el inicio están las categorías y, debajo, las etiquetas que lleva alguna receta. Las de cada receta son enlaces. En los listados y en la búsqueda se filtra por una categoría y una etiqueta a la vez, también sin conexión.
- **Organizar el recetario:** en Cuenta, solo para quien administra, porque son de todas las cuentas. Se añaden, se cambian y se eliminan, y las categorías se ordenan arrastrando, con las flechas o desde el menú de cada fila. Antes de eliminar se dice a cuántas recetas afecta. Hace falta conexión: estos cambios no esperan en la cola.

## Cocinar

- **Raciones:** se recalculan con las mismas reglas que en la web (`docs/modelo-datos.md`, en el servidor). Las raciones elegidas y los ingredientes y pasos marcados se guardan en el dispositivo y se olvidan a las 12 horas sin tocar la receta, o si la receta cambia. Al volver, el modo cocina sigue por el primer paso sin hacer.
- **Temporizadores:** cada paso propone los suyos, leídos del texto (`docs/modelo-datos.md`, en el servidor) si no los tiene apuntados, y siempre se puede poner otro. Puede haber varios a la vez, de recetas distintas.
- **Avisos:** cada temporizador es una alarma del sistema, así que suena a su hora con la aplicación cerrada y la pantalla apagada, con el volumen de las alarmas. Suena hasta que alguien lo atiende o, si no hay nadie, durante 10 minutos. Mientras corre, su notificación lleva la cuenta atrás, y desde Android 16 se ve también en la barra de estado. Si se reinicia el dispositivo, las alarmas no vuelven hasta que se abre la aplicación.
- **Compartir:** la receta sale como texto, con las raciones que se estén viendo.
- **Exportar en PDF:** pide al servidor la ficha maquetada de la receta, con las raciones que se estén viendo, y abre el selector para guardarla, imprimirla o enviarla. Hace falta conexión.

Permisos que hacen falta para los temporizadores:

| Permiso | Para qué |
|---|---|
| `POST_NOTIFICATIONS` | avisar. Se pide al poner el primer temporizador; sin él, la cuenta atrás solo se ve dentro de la aplicación |
| `POST_PROMOTED_NOTIFICATIONS` | la cuenta atrás en la barra de estado, desde Android 16 |
| `SCHEDULE_EXACT_ALARM` | que suene a su hora con el móvil en reposo. Desde Android 14 no viene dado: mientras falte, el modo cocina lo avisa junto a los temporizadores y lleva a los ajustes. Sin él suenan igual, pero con la aplicación cerrada Android los puede retrasar mucho: hasta media hora en uno de 40 minutos. No se usa `USE_EXACT_ALARM`, que no hay que pedir, porque Google Play solo lo admite en aplicaciones de alarma, temporizador o calendario |

## Escribir recetas

- **Ingredientes y pasos** se escriben uno por fila. Intro pasa a la siguiente, Retroceso en una vacía la quita y Mayúsculas + Intro parte un paso en dos líneas. Una línea acabada en dos puntos («Para la masa:») abre un grupo.
- **Ordenar:** arrastrando el asa, con Alt + ↑ y ↓, con las flechas si el foco está en el asa, o desde el menú de cada fila.
- **Listas enteras:** se pueden pegar o arrastrar desde otra aplicación, y cada línea va a su fila, detrás de aquella en la que se suelta. La descripción también admite texto arrastrado. Las de ingredientes las separa la API, que también saca las raciones y las notas.
- **Cantidades:** al terminar una línea, la API dice qué cantidad, unidad e ingrediente entiende, y se ve debajo. Si se equivoca, se corrige sin tocar el texto. Sin conexión, las entiende al enviar la receta.
- **Borradores:** lo que se está escribiendo se guarda en el dispositivo medio segundo después de parar y al dejar la aplicación. Al volver a la misma receta se recupera, también tras una actualización. Se borra al guardar, al salir sin guardar o al cerrar la sesión.
- **Si otra persona ha cambiado la receta** mientras tanto, se pregunta antes de guardar encima.
- **Una receta nueva lleva su identificador desde el principio:** si la respuesta no llega y se guarda otra vez, no se crea dos veces.
- **Eliminar** pide confirmación, y después se puede deshacer desde el aviso.

## Fotos

- **Añadir:** haciendo una con la cámara, eligiendo varias de la galería o soltándolas en cualquier parte del editor desde otra aplicación. Caben 20 por receta. No hace falta ningún permiso: la foto la hace la aplicación de la cámara, y del selector del sistema solo llegan las elegidas.
- **Ordenar:** manteniendo pulsada una y arrastrándola, con Alt + ← y →, o desde su menú. La primera es la portada.
- **Recortar y girar:** tocando la foto. Las esquinas se mueven con el dedo o con las flechas. Al recortar una que ya estaba en la receta se sube otra, y la de antes se borra del servidor al guardar.
- **Qué se ve en ella:** un texto por foto, que se lee en voz alta a quien no puede verla.
- **Antes de subirla** se endereza, se reduce a 2048 píxeles en su lado más largo, que es lo máximo que guarda la API, y se vuelve a comprimir. Por el camino pierde los datos que llevaba, también el sitio donde se hizo.
- **Ver:** la portada y las miniaturas de la receta se abren a pantalla completa. Se amplía con dos dedos, con dos toques, con Ctrl y la rueda del ratón o con + y −, y se pasa de una a otra deslizando o con las flechas.

Cada foto se empieza a subir en cuanto se elige, y no hay que esperarla: la receta se puede guardar antes, y la recibe cuando llega. Lo que falta se queda en el dispositivo y se sube cuando hay conexión, aunque la aplicación esté cerrada; mientras tanto, la receta dice cuántas quedan. Si la API rechaza alguna, la receta lo avisa y ofrece reintentarlo o quitarla. Al cerrar la sesión se pierden las que no se hayan subido.

## Desarrollo

Hacen falta el JDK 21 o posterior, el SDK de Android con la plataforma 37 y la API en marcha (`docker compose up -d` en el repositorio del servidor). En `local.properties` va la ruta del SDK (`sdk.dir=…`), que no se versiona.

| Variante | Servidor | Para qué |
|---|---|---|
| `debug` | la API local, `http://localhost:8001` | desarrollar |
| `qa` | la API local | probar el código reducido por R8 tal como se publica, firmado con la clave de depuración |
| `release` | https://recetas.jamonete.com | publicar; sale sin firmar, y la firma [`build-apk.sh`](#publicar-una-versión) |

```bash
./gradlew installDebug
```

Solo `debug` y `qa` permiten HTTP sin cifrar, y solo hacia `localhost`. Para que ese `localhost` sea este equipo, tanto en el emulador como en un teléfono conectado por USB:

```bash
adb reverse tcp:8001 tcp:8001
```

Las pantallas principales tienen vistas previas para Android Studio en un móvil y en las tres tabletas, de pie y tumbadas (`app/src/debug/…/ui/Previews.kt`). En el emulador, la pantalla de una tableta se imita con su resolución: 1600x2560 la S8, 1752x2800 la S8+ y 1848x2960 la Ultra. Al acabar, se le devuelve la suya:

```bash
adb shell wm size 1848x2960 && adb shell wm density 320
```

```bash
adb shell wm size reset && adb shell wm density reset
```

Los textos están en `res/values` (inglés, el idioma por defecto) y `res/values-es`. Los iconos son los de la web y el de la aplicación sale de `marca/`. Se generan (hacen falta los `node_modules` de `Web/`):

```bash
python3 build-aux/iconos.py
```

Las licencias de terceros que enseña la aplicación (Cuenta → Licencias de terceros) salen de las dependencias. Al cambiar una hay que regenerarlas, y sin eso no compila:

```bash
python3 build-aux/licenses.py
```

## Pruebas y calidad

`./comprobar android`, en el repositorio del servidor, pasa el formato (ktlint), Android Lint sin admitir avisos, las pruebas y la compilación de la versión publicable. Por separado:

| Orden | Qué hace |
|---|---|
| `./gradlew ktlintFormat` | corrige el formato |
| `./gradlew ktlintCheck lintDebug` | formato y Lint |
| `./gradlew testDebugUnitTest` | las pruebas |

Las pruebas son de JVM, sin emulador: los modelos se comparan con el contrato de la API (`Api/openapi/v1.json`), la sesión y los repositorios van contra un servidor simulado, que para la sincronización se acuerda de lo que se le manda (`RecipeServer.kt`), y `AppTest`, `EditorTest` y `PhotosTest` recorren la aplicación entera con Robolectric, en móvil y en tableta. `PreviewsTest` comprueba que las vistas previas se dibujan.

### Dependencias

Las versiones están en `gradle/libs.versions.toml` y Gradle comprueba cada dependencia con las sumas SHA-256 de `gradle/verification-metadata.xml`: una nueva o alterada hace fallar la compilación. Al cambiar una versión hay que regenerarlas, en Linux, y revisar la diferencia:

```bash
./gradlew --no-configuration-cache --write-verification-metadata sha256 ktlintCheck assembleDebug assembleQa assembleRelease lintDebug testDebugUnitTest
```

## Publicar una versión

1. Sube `versionCode` y `versionName` en `app/build.gradle.kts`. Android no instala una versión con un `versionCode` menor que el que ya tiene. Con otro `versionName`, las recetas se vuelven a pedir a la API; los cambios por enviar, los borradores y las fotos se conservan.
2. `./comprobar android` en el repositorio del servidor.
3. Compila el APK de producción, firmado:

```bash
build-aux/build-apk.sh
```

Lo deja en `dist/recetas-VERSIÓN.apk`, junto al `mapping.txt` de esa versión, que hace falta para leer sus errores. Con `--install`, además lo instala en el teléfono conectado por USB.

La clave de firma está fuera del repositorio, en `~/claves/recetas-publicacion.jks` (o donde diga `RECETAS_KEYSTORE`). La primera vez el guion ofrece crearla y pide la contraseña, que no se guarda en ningún sitio. **Guarda una copia de las dos fuera de este equipo**: un teléfono solo actualiza la aplicación si la versión nueva lleva la misma firma.

4. Commit, etiqueta y subida, en este repositorio. El guion compila lo que hay en la carpeta y avisa si quedan cambios sin confirmar: lo que se publique tiene que salir del commit etiquetado.

```bash
git commit -am "Coquus para Android X.Y.Z: …"
git tag -a android-vX.Y.Z -m "Coquus para Android X.Y.Z"
git push origin main android-vX.Y.Z
```

Si la versión usa algo nuevo de la API, el servidor se sube y se despliega antes (`docs/despliegue.md`).

### Google Play

Play pide un App Bundle en lugar de un APK. Lo deja firmado en `dist/recetas-VERSIÓN.aab`:

```bash
build-aux/build-apk.sh --bundle
```

- **Firma de aplicaciones de Play:** esa clave es solo la de subida; la que llega a los teléfonos la guarda Google. Se elige al crear la primera versión y, una vez publicada en abierto, no se cambia sin más. Con la que genera Google, un teléfono que tenga el APK de `build-apk.sh` no se actualiza desde Play: hay que desinstalarlo antes, y enviar lo que tenga pendiente.
- **Eliminación de datos:** la dirección para los datos es `https://recetas.jamonete.com/eliminar-datos`, y para la cuenta, `https://recetas.jamonete.com/eliminar-cuenta`.
- **Política de privacidad:** `https://recetas.jamonete.com/privacidad`. La aplicación la enlaza en Cuenta, que también lo pide Google.
- **Alarmas exactas:** solo se usa `SCHEDULE_EXACT_ALARM` ([permisos](#cocinar)). No hay que declarar `USE_EXACT_ALARM`.
- **Cifrado:** solo el estándar, HTTPS (TLS) y AES-GCM con el Android Keystore para la sesión. Ningún algoritmo propio.

### Variantes

Si el teléfono tiene la variante `debug` o `qa`, hay que desinstalarla antes, porque lleva otra firma.

## Seguridad

- **Inicio de sesión** con OAuth 2 (Authorization Code + PKCE S256) en una pestaña del navegador: la aplicación nunca ve la contraseña. Vuelve por `com.jamonete.coquus:/oauth/callback`.
- **Tokens** cifrados con AES-GCM y una clave del Android Keystore que no sale del dispositivo. Se renuevan de uno en uno, porque el servidor cierra la sesión si ve dos veces el mismo token de renovación.
- **Datos locales** fuera de las copias de seguridad y de la transferencia entre dispositivos.
- **Red** sin tráfico en claro en la versión publicada.
