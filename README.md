# R1 Pro Viewer

Una app Android para ver los videos del intercomunicador FreedConn R1 Pro (firmware Novatek) en lugar de RoadCam.
Solo se comunica con `192.168.1.254`. La única excepción es la búsqueda de actualizaciones en GitHub Releases.

© 2026 Samuel Aya. Todos los derechos reservados. Consulta [LICENSE](LICENSE).

## Compilar en el PC

```powershell
.\build.ps1
```

Genera `R1ProViewer.apk`, firmado con la llave `r1proviewer-release.jks`. Esa llave es la misma que usa GitHub, por lo que
un APK compilado en el PC se puede instalar encima de uno descargado de GitHub y al revés.

⚠️ **Guarda una copia de seguridad de `r1proviewer-release.jks` y `keystore.properties`** (por ejemplo, en un USB o en tu nube personal).
Si los pierdes, las versiones nuevas no podrán instalarse encima: tendrías que desinstalar la app y perderías sus datos.
Estos archivos nunca se suben a git.

## Actualizaciones automáticas (GitHub)

1. Cada `git push` a `main` hace que GitHub Actions compile el APK y lo publique como *Release*.
2. Al abrirse, la app busca una versión nueva usando los datos móviles u otro Wi-Fi con internet.
   Si la encuentra, muestra el aviso **Descargar e instalar**.
3. La versión es el número de commits. Por eso crece sola.

Configuración: en `gradle.properties` va `r1.updateRepo=usuario/repositorio`. En GitHub, en *Settings → Secrets and variables → Actions*, hay que crear
estos secretos: `KEYSTORE_BASE64` (con el contenido de `keystore.base64.txt`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`
(los valores están en `keystore.properties`).

Para descargar los APK sin iniciar sesión, el repositorio tiene que ser **público**. El código queda visible,
pero la licencia es "todos los derechos reservados" y la llave de firma sigue siendo privada.

## Instalar en el Xiaomi (la primera vez)

1. Pasa el APK al teléfono, por USB o por Telegram/WhatsApp a ti mismo.
2. Ábrelo desde el **Gestor de archivos**.
3. Si te lo pide, permite **Instalar apps desconocidas**.
4. Si MIUI/HyperOS muestra un aviso de seguridad, elige **Instalar de todas formas**.

## Estado por etapas

| Etapa | Estado |
|---|---|
| a. Conexión forzada al Wi-Fi sin internet + lista agrupada por día | ✅ |
| b. Miniaturas (cmd 4001; si falla, un fotograma del video) | ✅ (falta confirmar) |
| c. Reproducción en streaming, pantalla completa, ⏮/⏭ entre trozos (continúa sola) | ✅ |
| Doble toque a izquierda/derecha para ±10 s | ✅ |
| Foto del fotograma y clip con editor de línea de tiempo tipo CapCut (máx. 3 min, 1080p) | ✅ (falta probar) |
| Diagnóstico automático | ✅ |
| d. Descargas en segundo plano (servicio + notificación, reanuda con Range, a Movies/R1ProViewer) | ✅ (falta probar) |
| e. Borrar (uno o varios; cmd 4003 con respaldo `?del=1`, confirmado volviendo a pedir la lista) | ✅ (falta probar) |
| f. Ajustes (3014 + menú 3031, sincronizar hora, formatear/reset con doble confirmación) | ✅ (falta confirmar las opciones) |
