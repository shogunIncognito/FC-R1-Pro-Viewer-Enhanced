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
)

private fun opts(vararg labels: String) = labels.mapIndexed { i, s -> MenuOption(i, s) }
private val OFF_ON = opts("Apagado", "Encendido")

/**
 * Ajustes que se ofrecen (orden de pantalla). Comandos estándar del firmware Novatek;
 * los valores de [SettingDef.fallback] son los típicos y pueden variar: si 3031 trae
 * el menú real, se usa ese.
 */
val KNOWN_SETTINGS = listOf(
    SettingDef(2003, "Duración de los trozos", "Grabación cíclica: cada cuánto se corta el video en archivos.", null),
    SettingDef(2002, "Resolución de video", "Calidad de grabación. Más resolución = archivos más pesados.", null),
    SettingDef(2007, "Grabar audio", "Incluir sonido del micrófono en los videos.", OFF_ON),
    SettingDef(2008, "Sello de fecha", "Fecha y hora impresas en el video.", OFF_ON),
    SettingDef(2004, "WDR / HDR", "Mejora contraluces y escenas con mucha diferencia de luz.", OFF_ON),
    SettingDef(2005, "Exposición (EV)", "Brillo de la imagen.", null),
    SettingDef(2011, "Sensor de impacto (G-sensor)", "Protege automáticamente el video cuando detecta un golpe.", opts("Apagado", "Baja", "Media", "Alta")),
    SettingDef(2006, "Detección de movimiento", "Graba solo cuando hay movimiento delante de la cámara.", OFF_ON),
    SettingDef(2012, "Grabación automática", "Empezar a grabar al encender (nombre probable del ajuste 2012).", OFF_ON),
    SettingDef(3007, "Apagado automático", "Apagar el equipo tras un tiempo sin uso.", null),
)

/** Comandos que NUNCA se muestran como ajuste editable aunque 3031 los describa. */
private val NEVER_EDITABLE = setOf(1001, 2001, 2015, 2016, 2017, 2018, 2019, 3003, 3004, 3010, 3011, 3013, 3018, 3033)

fun isEditableCmd(cmd: Int) = cmd !in NEVER_EDITABLE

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
