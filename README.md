# Bambi Moria

Repositorio privado de trabajo para las modificaciones de Bambi y la integración del catálogo Moria.

## Licencia y procedencia

Este proyecto parte de Bambi, de `grodri99/bambi`, publicado bajo GNU General Public License v3.0 (GPL-3.0). Esta copia contiene modificaciones propias para integrar el catálogo Moria; modificaciones iniciadas el 10 de noviembre de 2026. Se conserva la licencia GPL-3.0 y el texto completo está en `LICENSE`.

## Estado

- Repositorio independiente del proyecto original.
- Flujo de GitHub Actions preparado para compilar una APK Android de depuración al subir el código a `main` o al lanzarlo manualmente.
- El código fuente del proyecto todavía debe incorporarse desde el ZIP **Bambi Moria Fase 4**.

## Compilación

Cuando el proyecto Android esté subido, GitHub Actions ejecutará `./gradlew assembleDebug` y publicará la APK como artefacto descargable durante 30 días.

## Seguridad

No subir aquí:
- Bases de datos Moria (`.sqlite`, `.cm3`, etc.).
- Claves API, tokens ni contraseñas.
- Claves privadas de firma Android (`.jks`, `.keystore`) ni `keystore.properties`.

La firma de producción se configurará más adelante mediante secretos de GitHub. La APK debug inicial no garantiza actualización sobre una APK firmada con otra clave.
