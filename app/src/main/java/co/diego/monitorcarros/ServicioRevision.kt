package co.diego.monitorcarros

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Se ejecuta SOLO cuando usted toca "🔍 Revisar" en la notificación.
 * Carga una vez TuCarro hoy en el navegador interno, sin abrir la app,
 * y le avisa únicamente si hay carros nuevos (o si no pudo revisar).
 */
class ServicioRevision : Service() {
    private var web: WebView? = null
    private val h = Handler(Looper.getMainLooper())
    private var terminado = true
    private var analizar: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifier.estado(this, "🔍 Revisando TuCarro…", "Le aviso solo si hay algo nuevo")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(600, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(600, n)
        }
        NotificationManagerCompat.from(this).cancel(500)
        NotificationManagerCompat.from(this).cancel(601)
        if (!terminado) return START_NOT_STICKY
        terminado = false

        val store = Store(this)
        store.reiniciarCarroYaUnaVez()
        pasos = Fuentes.pasos(store)
        pasoIdx = 0
        fotos.clear()
        pasos.map { it.clave }.distinct().forEach { fotos[it] = HashMap(store.vistos(it)) }
        nuevos.clear()
        resumen.clear()
        leidos = 0
        primeras = 0
        anterior = store.ultimaRevision

        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.loadWithOverviewMode = true
        w.settings.useWideViewPort = true
        CookieManager.getInstance().setAcceptCookie(true)
        w.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        w.layout(0, 0, 1080, 1920)
        Fuentes.prepararWeb(w)
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val sc = request.url.scheme
                return !(sc == "http" || sc == "https")
            }

            override fun onPageFinished(view: WebView, url: String) {
                val paso = pasos.getOrNull(pasoIdx) ?: return
                if (url.contains(paso.marca)) {
                    h.removeCallbacksAndMessages(TOKEN)
                    intentos = 0
                    bajadas = 0
                    h.postAtTime({ analizarPaso(store) }, TOKEN, android.os.SystemClock.uptimeMillis() + if (paso.nombre == "CarroYa") 3500 else 2000)
                }
            }
        }
        web = w
        h.postDelayed({ if (!terminado) finalizar(store) }, 150_000)
        cargarPaso(store)
        return START_NOT_STICKY
    }

    private var pasos: List<Paso> = emptyList()
    private var pasoIdx = 0
    private var intentos = 0
    private var leidos = 0
    private var primeras = 0
    private var anterior = ""
    private val fotos = HashMap<String, Map<String, Long>>()
    private val nuevos = mutableListOf<JSONObject>()
    private val resumen = mutableListOf<String>()
    private val TOKEN = Any()

    private fun cargarPaso(store: Store) {
        val paso = pasos.getOrNull(pasoIdx) ?: return finalizar(store)
        val idx = pasoIdx
        h.removeCallbacksAndMessages(TOKEN)
        h.postAtTime({
            if (!terminado && pasoIdx == idx) {
                pasoIdx++
                cargarPaso(store)
            }
        }, TOKEN, android.os.SystemClock.uptimeMillis() + 60_000)
        web?.loadUrl(paso.url)
    }

    private var bajadas = 0

    private fun analizarPaso(store: Store) {
        val paso = pasos.getOrNull(pasoIdx) ?: return
        if (paso.nombre == "CarroYa" && bajadas == 0) {
            bajadas = 1
            acumCY.clear()
            sinNuevosCY = 0
            web?.evaluateJavascript(Fuentes.JS_ARRIBA, null)
            h.postAtTime({ recorrerCarroYa(store, paso) }, TOKEN, android.os.SystemClock.uptimeMillis() + 800)
            return
        }
        web?.evaluateJavascript(paso.js) { res ->
            if (terminado || pasos.getOrNull(pasoIdx) != paso) return@evaluateJavascript
            val arr = try {
                JSONArray(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONArray()
            }
            if (arr.length() == 0 && intentos < 3) {
                intentos++
                h.postAtTime({ analizarPaso(store) }, TOKEN, android.os.SystemClock.uptimeMillis() + 2500)
                return@evaluateJavascript
            }
            cerrarPaso(store, paso, arr)
        }
    }

    private val acumCY = LinkedHashMap<String, JSONObject>()
    private var sinNuevosCY = 0

    private fun recorrerCarroYa(store: Store, paso: Paso) {
        if (terminado || pasos.getOrNull(pasoIdx) != paso) return
        web?.evaluateJavascript(paso.js) { res ->
            val n = Fuentes.juntar(acumCY, res)
            sinNuevosCY = if (n == 0) sinNuevosCY + 1 else 0
            bajadas++
            web?.evaluateJavascript(Fuentes.JS_PASITO) { fin ->
                val alFinal = fin == "true"
                if (bajadas < 26 && !(alFinal && sinNuevosCY >= 2) && sinNuevosCY < 4) {
                    h.postAtTime({ recorrerCarroYa(store, paso) }, TOKEN, android.os.SystemClock.uptimeMillis() + 900)
                } else {
                    cerrarPaso(store, paso, JSONArray(acumCY.values.toList()))
                }
            }
        }
    }

    private fun cerrarPaso(store: Store, paso: Paso, arr: JSONArray) {
        if (terminado) return
        if (arr.length() > 0) leidos++
        resumen.add(if (arr.length() == 0) "${paso.nombre}: sin resultados leídos" else "${paso.nombre}: leí ${arr.length()}")
        val r = Fuentes.procesar(store, paso, arr, fotos[paso.clave] ?: emptyMap())
        if (r.primera && arr.length() > 0) primeras++
        r.nuevos.forEach { n -> if (nuevos.none { it.optString("id") == n.optString("id") }) nuevos.add(n) }
        pasoIdx++
        if (pasoIdx < pasos.size) cargarPaso(store) else finalizar(store)
    }

    private fun finalizar(store: Store) {
        if (terminado) return
        val hora = SimpleDateFormat("hh:mm a", Locale("es", "CO")).format(Date())
        store.ultimaRevision = hora
        store.diagnostico = "Revisión desde la notificación $hora\n" + resumen.joinToString("\n") + "\nNuevos: ${nuevos.size}"
        val desde = if (anterior.isNotBlank()) " desde las $anterior" else ""
        when {
            leidos == 0 -> Notifier.resultado(
                this, "No pude revisar esta vez",
                "Las páginas no respondieron o pidieron verificar que es una persona. Toque para abrir Jerocar.",
                false, abrirApp(false),
            )
            nuevos.isNotEmpty() -> {
                store.ultimosNuevos = JSONArray(nuevos).toString()
                val nombres = nuevos.take(8).joinToString("\n") {
                    val p = it.optString("p")
                    "• [${it.optString("f").ifBlank { "TuCarro" }}] ${it.optString("t")}" + (if (p.isNotBlank()) " – $$p" else "")
                }
                Notifier.resultado(this, "🆕 ${nuevos.size} carro(s) nuevo(s)", nombres, true, abrirApp(true))
            }
            primeras > 0 -> Notifier.resultado(
                this, "✅ Revisión lista",
                "Guardé lo publicado en las fuentes nuevas. Desde la próxima le aviso solo lo nuevo.",
                false, abrirApp(false),
            )
            else -> Notifier.resultado(this, "Nada nuevo$desde", "Revisado a las $hora en TuCarro y CarroYa.", false, abrirApp(false))
        }
        terminar()
    }

    private fun abrirApp(mostrarNuevos: Boolean): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
        if (mostrarNuevos) i.putExtra("mostrarNuevos", true) else i.putExtra("revisar", true)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this, if (mostrarNuevos) 610 else 611, i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun terminar() {
        if (terminado) return
        terminado = true
        h.removeCallbacksAndMessages(null)
        web?.stopLoading()
        web?.destroy()
        web = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        terminado = true
        h.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
