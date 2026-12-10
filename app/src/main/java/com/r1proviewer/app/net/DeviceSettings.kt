package com.r1proviewer.app.net

/** Una opción de menú del firmware (cmd 3031): índice que se manda en "par" + nombre interno. */
data class MenuOption(val index: Int, val id: String)

data class MenuItem(val cmd: Int, val name: String, val options: List<MenuOption>)

/** Ajuste que la app sabe mostrar. [fallback] se usa si el firmware no describe sus opciones (3031). */
data class SettingDef(
    val cmd: Int,
    val title: String,
    val help: String,
    val fallback: List<MenuOption>?,
    /** true = los nombres de [fallback] son una deducción, no confirmada por el equipo. */
    val guess: Boolean = false,
    /** false = solo se puede cambiar si el equipo describe sus opciones (cmd 3031&str=all). */
    val editableWithoutMenu: Boolean = true,
)

private fun opts(vararg labels: String) = labels.mapIndexed { i, s -> MenuOption(i, s) }
private val OFF_ON = opts("Apagado", "Encendido")

/**
 * Ajustes que se ofrecen (orden de pantalla). Comandos estándar del firmware Novatek;
 * los valores de [SettingDef.fallback] son los típicos y pueden variar: si 3031 trae
 * el menú real, se usa ese.
 */
val KNOWN_SETTINGS = listOf(
    // Valor actual 4 = trozos de 10 min. RoadCam ofrece 1/2/3/5/10/20/30 min, así que el orden real
    // no se conoce: solo se permite cambiarlo cuando el equipo entregue su menú (3031&str=all).
    SettingDef(
        2003, "Duración de los trozos", "Grabación cíclica: cada cuánto se corta el video en archivos.",
        null, guess = true, editableWithoutMenu = false,
    ),
    // Las opciones reales vienen de cmd 3030 (lista de resoluciones del equipo).
    SettingDef(2002, "Resolución de video", "Calidad de grabación. Más resolución = archivos más pesados.", null),
    SettingDef(2007, "Grabar audio", "Incluir sonido del micrófono en los videos.", OFF_ON),
    SettingDef(2008, "Sello de fecha", "Fecha y hora impresas en el video.", OFF_ON),
    SettingDef(2004, "WDR / HDR", "Mejora contraluces y escenas con mucha diferencia de luz.", OFF_ON),
    SettingDef(2005, "Exposición (EV)", "Brillo de la imagen.", null),
    SettingDef(2011, "Sensor de impacto (G-sensor)", "Protege automáticamente el video cuando detecta un golpe.", opts("Apagado", "Baja", "Media", "Alta")),
    SettingDef(
        2006, "Detección de movimiento",
        "Si está encendida, la cámara SOLO graba mientras ve movimiento y se detiene cuando todo está quieto " +
            "(pensado para autos estacionados). En el casco conviene dejarla apagada.",
        OFF_ON,
    ),
    SettingDef(
        2012, "Grabar al desconectar la app",
        "WIFI_AUTO_RECORDING: la cámara vuelve a grabar sola cuando el teléfono se desconecta de su Wi-Fi. " +
            "Recomendado: encendido, para no olvidar reanudar la grabación.",
        OFF_ON,
    ),
    SettingDef(
        3007, "Apagado automático",
        "Apaga el equipo tras un tiempo sin uso, para ahorrar batería. \"Nunca\" = siempre encendido " +
            "(lo recomendado mientras viajas).",
        null, editableWithoutMenu = false,
    ),
    SettingDef(3008, "Idioma del equipo", "Idioma de los avisos del intercomunicador.", null, editableWithoutMenu = false),
    SettingDef(1002, "Tamaño de foto", "Resolución de las fotos que toma la cámara.", null, editableWithoutMenu = false),

)

/** Comandos que NUNCA se muestran como ajuste editable aunque 3031 los describa. */
private val NEVER_EDITABLE = setOf(3009, 3021, 1001, 2001, 2015, 2016, 2017, 2018, 2019, 3003, 3004, 3010, 3011, 3013, 3018, 3033)

fun isEditableCmd(cmd: Int) = cmd !in NEVER_EDITABLE

// ------------------------------------------------------------------ Red Wi-Fi del equipo (3029 / 3003 / 3004 / 3018)

/** Respuesta de cmd 3029 → (nombre de la red, clave). */
fun parseWifiCredentials(xml: String): Pair<String?, String?> {
    val leaves = xmlLeaves(xml)
    val ssid = leaves.firstOrNull { it.first.contains("SSID", ignoreCase = true) }?.second
    val pass = leaves.firstOrNull { Regex("PASS|PWD|KEY", RegexOption.IGNORE_CASE).containsMatchIn(it.first) }?.second
    return ssid to pass
}

/**
 * Solo letras, números, guion, guion bajo y punto: así no hay sorpresas con cómo el equipo
 * interpreta caracteres especiales en la URL (espacios, &, #, +, %…).
 */
private val SAFE = Regex("^[A-Za-z0-9._-]+$")

/** null si es válido; si no, el motivo en español. */
fun ssidProblem(s: String): String? = when {
    s.isEmpty() -> "Escribe un nombre"
    s.length > 32 -> "Máximo 32 caracteres"
    !SAFE.matches(s) -> "Solo letras, números, guion (-), guion bajo (_) y punto (.)"
    else -> null
}

fun passwordProblem(s: String): String? = when {
    s.length < 8 -> "Mínimo 8 caracteres"
    s.length > 63 -> "Máximo 63 caracteres"
    !SAFE.matches(s) -> "Solo letras, números, guion (-), guion bajo (_) y punto (.)"
    else -> null
}

/** Texto de una opción según el ajuste (casos especiales del R1 Pro). */
fun optionLabel(cmd: Int, o: MenuOption): String = when {
    cmd == 3007 && o.id.equals("ON", ignoreCase = true) -> "Nunca (siempre encendido)"
    cmd == 3008 && o.id.equals("EN", ignoreCase = true) -> "Inglés"
    cmd == 3008 && o.id.equals("ES", ignoreCase = true) -> "Español"
    else -> prettyOption(o.id)
}

/** Nombre interno del firmware → texto legible ("CYCLIC_REC_3MIN" → "3 min"; "1080P" → "1080P"). */
fun prettyOption(id: String): String {
    val s = id.trim()
    Regex("(\\d+)\\s*MIN", RegexOption.IGNORE_CASE).find(s)?.let { return "${it.groupValues[1]} min" }
    Regex("(\\d+)\\s*SEC", RegexOption.IGNORE_CASE).find(s)?.let { return "${it.groupValues[1]} s" }
    return when (s.uppercase()) {
        "OFF" -> "Apagado"
        "ON" -> "Encendido"
        "LOW" -> "Baja"
        "MED", "MIDDLE", "MEDIUM" -> "Media"
        "HIGH" -> "Alta"
        else -> s.replace('_', ' ')
    }
}

private val ITEM = Regex("<Item>(.*?)</Item>", RegexOption.DOT_MATCHES_ALL)
private val OPTION = Regex("<Option>(.*?)</Option>", RegexOption.DOT_MATCHES_ALL)

/** Parsea la respuesta de cmd 3031 (menú del firmware). Lista vacía si el formato no es el esperado. */
fun parseMenu(xml: String): List<MenuItem> = ITEM.findAll(xml).mapNotNull { m ->
    val body = m.groupValues[1]
    val head = xmlLeaves(body.substringBefore("<Option>")).toMap()
    val cmd = head["Cmd"]?.toIntOrNull() ?: return@mapNotNull null
    val options = OPTION.findAll(body).mapNotNull { o ->
        val f = xmlLeaves(o.groupValues[1]).toMap()
        val idx = f["Index"]?.toIntOrNull() ?: return@mapNotNull null
        MenuOption(idx, f["Id"] ?: f["Name"] ?: "Opción $idx")
    }.toList()
    MenuItem(cmd, head["Name"] ?: "Ajuste $cmd", options)
}.toList()

/** cmd 3030: <Item><Name>FHD P30</Name><Index>11</Index><Size>1920*1080</Size>… → opciones de resolución. */
fun parseMovieSizes(xml: String): List<MenuOption> = ITEM.findAll(xml).mapNotNull { m ->
    val f = xmlLeaves(m.groupValues[1]).toMap()
    val idx = f["Index"]?.toIntOrNull() ?: return@mapNotNull null
    val h = f["Size"]?.substringAfter('*')?.let { " (${it}p)" } ?: ""
    MenuOption(idx, (f["Name"] ?: "Opción $idx") + h)
}.toList()

/** cmd 3014 devuelve pares <Cmd>X</Cmd><Status>valor</Status>. */
fun parseCurrentValues(xml: String): Map<Int, Int> {
    val out = LinkedHashMap<Int, Int>()
    var pending: Int? = null
    for ((tag, value) in xmlLeaves(xml)) {
        when (tag) {
            "Cmd" -> pending = value.toIntOrNull()
            "Status" -> pending?.let { c -> value.toIntOrNull()?.let { out[c] = it } }.also { pending = null }
        }
    }
    return out
}
