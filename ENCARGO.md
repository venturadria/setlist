# Encargo: app "Setlist" — metrónomo + setlist para batería en directo

Soy batería y toco en dos grupos (Les Faranduliers y Mangrooves). Necesito una app Android nativa, muy estable y muy bien diseñada, para llevar el click en los bolos por in-ears. La quiero hoy funcionando en mi móvil (Xiaomi M2012K11AG, conectado por USB con depuración activa). En este PC ya hicimos una APK antes: comprueba qué hay instalado (JDK, Android SDK, adb) y reutilízalo; instala solo lo que falte.

## Stack y estabilidad (lo más importante)
- Kotlin + Jetpack Compose, minSdk razonable, sin dependencias innecesarias.
- Motor de audio propio: AudioTrack en streaming (o Oboe), click generado contando muestras (sample-accurate), sin setInterval/Handler para el tempo. Cero deriva y cero cortes.
- Foreground service tipo mediaPlayback: el click sigue sonando con pantalla bloqueada, en segundo plano o con otra app abierta. Notificación con play/stop y siguiente.
- 100 % offline: todo guardado en local. Internet solo para sincronizar setlists y buscar actualizaciones.
- Al terminar, dime qué ajustes de batería/autoinicio tengo que poner en MIUI para que nunca la cierre.

## Diseño y usabilidad (pensado para el directo)
Quiero que esté currada a nivel visual y de uso, aspecto muy profesional, no una app de prueba.
- Tema oscuro de alto contraste, tipografía grande y legible desde el taburete, colores sobrios con un acento claro para el tiempo fuerte.
- Pantalla principal = modo bolo:
  - Título de la canción actual muy grande, BPM enorme, compás y subdivisión.
  - Indicador visual del pulso (destello/barra por tiempo, acento distinto en el 1).
  - Botón PLAY/STOP gigante. Un toque = arranca la canción con su tempo (con cuenta de entrada si está configurada).
  - Botones grandes ANTERIOR / SIGUIENTE: al pasar, se carga el siguiente tempo, compás y notas al instante (opción: arrancar automáticamente o esperar a que pulse play).
  - Vista previa de la siguiente canción (título y BPM) en pequeño.
  - Posición en el setlist (ej. 4/14).
  - Anotaciones de la canción visibles en la pantalla principal, con un botón para mostrarlas/ocultarlas (y que recuerde mi elección).
  - Bloqueo de pantalla anti-toques accidentales (mantener pulsado para desbloquear).
  - Pantalla siempre encendida mientras está en modo bolo.
- Lista del setlist: tocar una canción la carga; reordenar arrastrando.
- Varios setlists (uno por bolo/grupo), fáciles de cambiar.
- Edición dentro de la app: crear/editar canciones (título, BPM, compás, subdivisión, acentos, cuenta de entrada en compases, volumen del click, notas) y setlists.
- Ajustes: sonido del click (varios, que corten bien por in-ears), volumen, acento, cuenta de entrada por defecto, auto-play al pasar de canción.
- Funciona bien en vertical y en horizontal.

## Datos y sincronización
- Formato `setlists/*.json` en el repo (título, BPM, compás, subdivisión, cuenta de entrada, notas, orden).
- Botón "Sincronizar": descarga los JSON del repo de GitHub y los guarda en local. Los cambios hechos en el móvil no se pierden (resuelve conflictos de forma sensata o avisa).
- Cuando yo te pase canciones, tú editas los JSON, haces commit y push.

## Actualizaciones
- Al abrir (si hay conexión) la app consulta GitHub Releases; si hay versión nueva, muestra "Actualizar", descarga la APK y lanza el instalador.
- Tú publicas cada versión como Release con la APK firmada (keystore fuera del repo; si hace falta contraseña, la pongo yo).
- Si el móvil está conectado por USB, instala también directamente por adb.

## Forma de trabajar
- Proyecto en esta carpeta, repo en GitHub (te digo la cuenta).
- Antes de programar, enséñame un plan breve de pantallas y estructura. Luego construye, instala en el móvil y dame la lista de lo que tengo que probar.
