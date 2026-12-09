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

## Funciones

| Función | Estado |
|---|---|
| Conexión al Wi-Fi del intercomunicador sin internet (manual; la conexión automática se retiró) | ✅ |
| Lista por día y por viaje (trozos seguidos agrupados), calendario con los días grabados | ✅ |
| Miniaturas (fotograma del video vía Range; el firmware no soporta 4001) | ✅ |
| Reproductor: streaming, pantalla completa, ⏮/⏭, doble toque ±10 s, zoom, cuadro a cuadro, velocidad | ✅ |
| Tira de miniaturas del viaje (una por minuto) para encontrar momentos | ✅ |
| Foto del fotograma (respeta el zoom) y clips tipo CapCut (pueden cruzar trozos; Original/1080p/720p) | ✅ |
| Descargas en segundo plano con reanudación (Range ✅) a Movies/R1ProViewer | ✅ |
| Pestaña "En el teléfono": ver y compartir lo descargado sin el intercomunicador | ✅ |
| Borrar (cmd 4003 / `?del=1`) | ✅ |
| Ajustes (3014 + resoluciones 3030), sincronizar hora, formatear/reset con doble confirmación | ✅ |
| Vista en vivo RTSP (solo al tocar el botón) | ✅ pendiente de confirmar la URL |
| Registro de errores, novedades, pruebas automáticas en cada push | ✅ |
| Proteger/desproteger videos | ❌ falta descubrir el comando |
