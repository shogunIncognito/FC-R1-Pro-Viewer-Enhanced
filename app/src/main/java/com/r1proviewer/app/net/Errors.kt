package com.r1proviewer.app.net

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownServiceException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

fun friendlyError(e: Throwable): String = when (e) {
    is SocketTimeoutException ->
        "El intercomunicador no respondió a tiempo. Puede estar ocupado: espera unos segundos y pulsa Reconectar."
    is ConnectException, is NoRouteToHostException ->
        "No se pudo llegar a $DEVICE_HOST. Revisa que el teléfono esté conectado a la red Wi-Fi del intercomunicador (FreedConn…)."
    is UnknownServiceException ->
        "Android bloqueó la conexión HTTP sin cifrar (error de configuración de la app)."
    is HttpStatusException ->
        "El intercomunicador respondió con un error (HTTP ${e.code})."
    is IOException ->
        "Se cortó la comunicación con el intercomunicador (${e.javaClass.simpleName}: ${e.message})."
    else -> "Error inesperado: ${e.javaClass.simpleName}: ${e.message}"
}
