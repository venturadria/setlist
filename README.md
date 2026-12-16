# Setlist

Metrónomo + setlist para batería en directo (Android, Kotlin + Jetpack Compose).

- `app/` — código de la app.
- `setlists/*.json` — setlists que la app descarga con **Sincronizar** (y que se empaquetan en cada APK).

## Formato de `setlists/*.json`

```json
{
  "name": "Sala Apolo 20/12",
  "band": "Les Faranduliers",
  "date": "2026-12-20",
  "songs": [
    { "title": "Tema 1", "bpm": 128, "timeSignature": "4/4", "subdivision": 2,
      "countIn": 1, "accents": [2,1,1,1], "volume": 1.0, "notes": "Intro 8 compases" }
  ]
}
```

`subdivision`: 1 negras, 2 corcheas, 3 tresillos, 4 semicorcheas. `accents`: 2 acento, 1 normal, 0 silencio.
`countIn` (compases) es opcional: si falta, se usa el valor por defecto de Ajustes. El orden es el del array.

## Publicar versión

Subir `appVersionCode`/`appVersionName` en `app/build.gradle.kts`, `./gradlew assembleRelease`
(el keystore vive fuera del repo, en `~/.setlist-signing/`) y crear una Release `vX.Y.Z` con la APK.
