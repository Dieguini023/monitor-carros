package co.diego.monitorcarros

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.work.WorkManager
import co.diego.monitorcarros.Estilo.dp
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Jerocar – pantalla principal.
 * Inicio (tablero) · Detectados (lista ordenable) · TuCarro y Marketplace dentro de la app.
 * Las revisiones siempre salen de un toque del usuario.
 */
class MainActivity : AppCompatActivity() {
    companion object {
        val JS_LISTA = """
            (function(){
              var out=[], seen={};
              var as=document.querySelectorAll('a[href*="MCO"]');
              for (var i=0;i<as.length;i++){
                var a=as[i]; var m=a.href.match(/MCO-?(\d{6,})/); if(!m) continue;
                var id='MCO'+m[1]; if(seen[id]) continue;
                var card=a.closest('li')||a.closest('.poly-card')||a.parentElement;
                var t=(a.textContent||'').trim();
                if(t.length<4 && card){ var h=card.querySelector('h2,h3,.poly-component__title'); t=h?h.textContent.trim():''; }
                if(t.length<4) continue;
                var p=card?card.querySelector('.andes-money-amount__fraction'):null;
                var img=card?card.querySelector('img'):null; var src='';
                if(img){ src=img.getAttribute('data-src')||img.currentSrc||img.src||''; if(src.indexOf('data:')===0){ src=img.getAttribute('data-src')||''; } }
                var at=card?Array.prototype.map.call(card.querySelectorAll('[class*="attributes"] li, [class*="attributes-list__item"], [class*="attributes_list__item"]'),function(x){return x.textContent.trim();}).filter(function(x){return x.length>0&&x.length<30;}):[];
                var loc=card?card.querySelector('[class*="location"]'):null;
                var sel=card?card.querySelector('[class*="seller"], [class*="official-store"], [class*="store-name"]'):null;
                var st=sel?sel.textContent.replace(/^\s*(por|by)\s+/i,'').trim():'';
                if(st.length>40) st=st.substring(0,40);
                var f=location.hostname.indexOf('tucarro')>=0?'TuCarro':'Mercado Libre';
                seen[id]=1;
                out.push({id:id,t:t.substring(0,90),p:p?p.textContent.trim():'',u:a.href.split('#')[0],
                          img:src,a:at.slice(0,3).join(' · '),l:loc?loc.textContent.trim():'',s:st,f:f});
              }
              return JSON.stringify(out);
            })()
        """.trimIndent()

        private const val V_INICIO = 0
        private const val V_LISTA = 1
        private const val V_WEB = 2
    }

    private lateinit var store: Store
    private lateinit var web: WebView
    private lateinit var banner: TextView
    private lateinit var capaInicio: ScrollView
    private lateinit var inicio: LinearLayout
    private lateinit var capaLista: LinearLayout
    private lateinit var tituloLista: TextView
    private lateinit var listaScroll: ScrollView
    private lateinit var lista: LinearLayout
    private lateinit var capaWeb: LinearLayout
    private lateinit var tituloWeb: TextView
    private lateinit var segmento: LinearLayout
    private val navItems = mutableListOf<LinearLayout>()
    private lateinit var botonGuardar: android.widget.Button

    private var vista = V_INICIO
    private var pestana = 0
    private var foto: Map<String, Long> = emptyMap()
    private var modoRevision = false
    private val handler = Handler(Looper.getMainLooper())
    private val reloj = Handler(Looper.getMainLooper())

    private fun jsResaltar(ids: List<String>): String = """
        (function(ids){
          var set={}; ids.forEach(function(x){set[x]=1;});
          var as=document.querySelectorAll('a[href*="MCO"]');
          for (var i=0;i<as.length;i++){
            var m=as[i].href.match(/MCO-?(\d{6,})/); if(!m||!set['MCO'+m[1]]) continue;
            var c=as[i].closest('li')||as[i].closest('.poly-card')||as[i].parentElement;
            if(!c||c.getAttribute('data-nuevo')) continue;
            c.setAttribute('data-nuevo','1');
            c.style.outline='4px solid #ff8a00'; c.style.borderRadius='10px';
            var b=document.createElement('div'); b.textContent='🆕 NUEVO';
            b.style.cssText='background:#ff8a00;color:#fff;font-weight:bold;padding:4px 10px;display:inline-block;border-radius:8px;margin:4px';
            c.insertBefore(b,c.firstChild);
          }
        })(${JSONArray(ids)})
    """.trimIndent()

    private fun d(v: Float) = dp(this, v)

    // ------------------------------------------------------------------ UI

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        Notifier.crearCanal(this)
        window.statusBarColor = Estilo.FONDO
        window.navigationBarColor = Estilo.TARJETA

        if (!store.migrado05) {
            store.intervalo = 0
            WorkManager.getInstance(this).cancelUniqueWork("monitor")
            store.migrado05 = true
        }
        store.reiniciarCarroYaUnaVez()
        store.limpiarPruebaMarketplace()
        store.limpiarPruebaMarketplace2()
        if (!store.migrado06) {
            store.intervalo = 30
            Programador.programar(this)
            store.migrado06 = true
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Estilo.FONDO)

        val marco = FrameLayout(this)
        root.addView(marco, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(barraInferior())

        // ---- capa web
        capaWeb = LinearLayout(this)
        capaWeb.orientation = LinearLayout.VERTICAL
        capaWeb.setBackgroundColor(Estilo.FONDO)
        capaWeb.addView(barraWeb())
        banner = Estilo.texto(this, "", 14f, Color.parseColor("#0B1020"), true)
        banner.setPadding(d(14f), d(10f), d(14f), d(10f))
        banner.background = Estilo.degradado(Estilo.NARANJA, Color.parseColor("#FFC14D"), 0f, this)
        banner.visibility = View.GONE
        capaWeb.addView(banner)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.loadWithOverviewMode = true
        web.settings.useWideViewPort = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Puente(), "Jerocar")
        Fuentes.prepararWeb(web)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.scheme == "intent") {
                    try {
                        val it = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                        val dato = it.data
                        if (dato != null && abrirWhatsApp(dato)) return true
                        if (it.`package` == "com.whatsapp" && mensajePendiente != null) it.putExtra(Intent.EXTRA_TEXT, mensajePendiente)
                        startActivity(it)
                    } catch (e: Exception) {
                        // se ignora
                    }
                    return true
                }
                if (abrirWhatsApp(u)) return true
                val h = u.host.orEmpty()
                if (h.contains("m.me") || h.contains("messenger.com")) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, u))
                    } catch (e: Exception) {
                        // se ignora
                    }
                    return true
                }
                if (u.scheme == "http" || u.scheme == "https") return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, u))
                } catch (e: Exception) {
                    // se ignora
                }
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                actualizarBoton(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                revisarFinalizada(url)
                if (modoSeleccion && url.contains("facebook.com")) web.evaluateJavascript(jsSelOn, null)
                actualizarBoton(url)
                if (modoRevision) {
                    val paso = pasos.getOrNull(pasoIdx)
                    if (paso != null && url.contains(paso.marca)) {
                        handler.removeCallbacksAndMessages(null)
                        intentosPaso = 0
                        bajadas = 0
                        handler.postDelayed({ analizarPaso() }, if (paso.nombre == "CarroYa") 3500 else 1800)
                    }
                } else if (url.contains("carros.tucarro.com.co") || url.contains("carros.mercadolibre.com.co")) {
                    handler.removeCallbacksAndMessages(null)
                    handler.postDelayed({ analizar() }, 1800)
                }
            }
        }
        val marcoWeb = FrameLayout(this)
        marcoWeb.addView(web, FrameLayout.LayoutParams(-1, -1))
        botonGuardar = Estilo.boton(this, "⭐ Guardar en Detectados", true) {
            val u = web.url.orEmpty()
            when {
                u.contains("/marketplace/item/") -> guardarMarketplace()
                modoSeleccion -> guardarSeleccionados()
                else -> revisarMarketplace()
            }
        }
        botonGuardar.textSize = 15f
        val pb = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        pb.setMargins(0, 0, 0, d(18f))
        botonGuardar.elevation = d(6f).toFloat()
        botonGuardar.visibility = View.GONE
        marcoWeb.addView(botonGuardar, pb)
        capaWeb.addView(marcoWeb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        marco.addView(capaWeb, FrameLayout.LayoutParams(-1, -1))

        // ---- capa lista
        capaLista = LinearLayout(this)
        capaLista.orientation = LinearLayout.VERTICAL
        capaLista.setBackgroundColor(Estilo.FONDO)
        val cab = LinearLayout(this)
        cab.orientation = LinearLayout.HORIZONTAL
        cab.gravity = Gravity.CENTER_VERTICAL
        cab.setPadding(d(16f), d(14f), d(16f), d(6f))
        tituloLista = Estilo.texto(this, "", 20f, Estilo.TEXTO, true)
        cab.addView(tituloLista, LinearLayout.LayoutParams(0, -2, 1f))
        capaLista.addView(cab)
        listaScroll = ScrollView(this)
        lista = LinearLayout(this)
        lista.orientation = LinearLayout.VERTICAL
        lista.setPadding(d(14f), d(4f), d(14f), d(20f))
        listaScroll.addView(lista)
        capaLista.addView(listaScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        marco.addView(capaLista, FrameLayout.LayoutParams(-1, -1))

        // ---- capa inicio
        capaInicio = ScrollView(this)
        capaInicio.setBackgroundColor(Estilo.FONDO)
        inicio = LinearLayout(this)
        inicio.orientation = LinearLayout.VERTICAL
        inicio.setPadding(d(16f), d(16f), d(16f), d(24f))
        capaInicio.addView(inicio)
        marco.addView(capaInicio, FrameLayout.LayoutParams(-1, -1))

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    vista == V_WEB && web.canGoBack() -> web.goBack()
                    vista != V_INICIO -> mostrarInicio()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        when {
            intent.getBooleanExtra("seleccion", false) -> marketplaceSeleccion()
            intent.getBooleanExtra("mostrarNuevos", false) -> mostrarGuardados()
            intent.getBooleanExtra("revisar", false) -> revisar()
            intent.hasExtra("pestana") && intent.getIntExtra("pestana", -1) >= 0 -> abrir(intent.getIntExtra("pestana", 0))
            else -> mostrarInicio()
        }
    }

    override fun onResume() {
        super.onResume()
        if (vista == V_INICIO) construirInicio()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        when {
            intent.getBooleanExtra("seleccion", false) -> marketplaceSeleccion()
            intent.getBooleanExtra("mostrarNuevos", false) -> mostrarGuardados()
            intent.getBooleanExtra("revisar", false) -> revisar()
            intent.getIntExtra("pestana", -1) >= 0 -> abrir(intent.getIntExtra("pestana", 0))
        }
    }

    private fun ponerVista(v: Int, nav: Int) {
        vista = v
        capaInicio.visibility = if (v == V_INICIO) View.VISIBLE else View.GONE
        capaLista.visibility = if (v == V_LISTA) View.VISIBLE else View.GONE
        // la web queda INVISIBLE (no GONE) para que pueda cargar mientras se revisa
        capaWeb.visibility = if (v == V_WEB) View.VISIBLE else View.INVISIBLE
        navItems.indices.forEach { i ->
            val activo = i == nav
            navIconos[i].setColorFilter(if (activo) Estilo.CIAN else Estilo.GRIS)
            navTextos[i].setTextColor(if (activo) Estilo.TEXTO else Estilo.GRIS)
            navTextos[i].typeface = if (activo) Estilo.MEDIA else Typeface.create("sans-serif", Typeface.NORMAL)
            navLineas[i].visibility = if (activo) View.VISIBLE else View.INVISIBLE
        }
    }

    private val navIconos = mutableListOf<android.widget.ImageView>()
    private val navTextos = mutableListOf<TextView>()
    private val navLineas = mutableListOf<View>()

    private fun barraInferior(): View {
        val barra = LinearLayout(this)
        barra.orientation = LinearLayout.HORIZONTAL
        val fondoBarra = android.graphics.drawable.GradientDrawable()
        fondoBarra.setColor(Color.parseColor("#0E1017"))
        fondoBarra.setStroke(1, Estilo.BORDE)
        barra.background = fondoBarra
        barra.setPadding(0, d(4f), 0, d(8f))
        data class It(val ico: Int, val lab: String, val ins: String?, val insF: Int, val insT: Int)
        val items = listOf(
            It(R.drawable.ic_home, "Inicio", null, 0, 0),
            It(R.drawable.ic_radar, "Detectados", null, 0, 0),
            It(R.drawable.ic_car, "TuCarro", "TC", Color.parseColor("#FFE600"), Color.parseColor("#111111")),
            It(R.drawable.ic_store, "Marketplace", "FB", Color.parseColor("#1877F2"), Color.WHITE),
        )
        items.forEachIndexed { i, it ->
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER_HORIZONTAL
            val linea = View(this)
            linea.background = Estilo.degradado(Estilo.CIAN, Color.parseColor("#818CF8"), 2f, this)
            item.addView(linea, LinearLayout.LayoutParams(d(26f), d(2.5f)).also { p -> p.bottomMargin = d(6f) })
            val caja = FrameLayout(this)
            val ico = Estilo.icono(this, it.ico, Estilo.GRIS, 24f)
            caja.addView(ico, FrameLayout.LayoutParams(d(24f), d(24f), Gravity.CENTER))
            if (it.ins != null) {
                val b = Estilo.insignia(this, it.ins, it.insF, it.insT)
                val pb = FrameLayout.LayoutParams(-2, d(12f), Gravity.TOP or Gravity.END)
                caja.addView(b, pb)
            }
            item.addView(caja, LinearLayout.LayoutParams(d(40f), d(28f)))
            val lab = Estilo.texto(this, it.lab, 11f, Estilo.GRIS)
            lab.gravity = Gravity.CENTER
            lab.setPadding(0, d(2f), 0, 0)
            item.addView(lab)
            item.setOnClickListener {
                when (i) {
                    0 -> mostrarInicio()
                    1 -> mostrarDetectados(0)
                    2 -> abrir(0)
                    else -> abrir(2)
                }
            }
            barra.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            navItems.add(item)
            navIconos.add(ico)
            navTextos.add(lab)
            navLineas.add(linea)
        }
        return barra
    }

    private fun barraWeb(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(d(12f), d(10f), d(12f), d(8f))
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        val atras = Estilo.icono(this, R.drawable.ic_back, Estilo.TEXTO, 24f)
        atras.setPadding(0, 0, d(10f), 0)
        atras.layoutParams = LinearLayout.LayoutParams(d(34f), d(24f))
        atras.setOnClickListener { if (web.canGoBack()) web.goBack() else mostrarInicio() }
        fila.addView(atras)
        tituloWeb = Estilo.texto(this, "", 18f, Estilo.TEXTO, true)
        fila.addView(tituloWeb, LinearLayout.LayoutParams(0, -2, 1f))
        val rec = Estilo.icono(this, R.drawable.ic_refresh, Estilo.CIAN, 22f)
        rec.setOnClickListener {
            tomarFoto()
            banner.visibility = View.GONE
            web.reload()
        }
        fila.addView(rec)
        col.addView(fila)
        segmento = LinearLayout(this)
        segmento.orientation = LinearLayout.HORIZONTAL
        segmento.setPadding(0, d(8f), 0, 0)
        col.addView(segmento)
        return col
    }

    private fun pintarSegmento() {
        segmento.removeAllViews()
        if (pestana == 2) {
            segmento.visibility = View.VISIBLE
            listOf("Hoy" to 1, "7 días" to 7, "Todo" to 0).forEach { (t, dias) ->
                val c = Estilo.chip(this, t, diasMarket == dias) { diasMarket = dias; abrir(2) }
                val p = LinearLayout.LayoutParams(-2, -2)
                p.setMargins(0, 0, d(8f), 0)
                segmento.addView(c, p)
            }
            return
        }
        segmento.visibility = View.VISIBLE
        listOf("Publicados hoy", "Todos").forEachIndexed { i, t ->
            val c = Estilo.chip(this, t, pestana == i) { abrir(i) }
            val p = LinearLayout.LayoutParams(-2, -2)
            p.setMargins(0, 0, d(8f), 0)
            segmento.addView(c, p)
        }
    }

    // ------------------------------------------------------------------ INICIO

    private fun mostrarInicio() {
        modoRevision = false
        construirInicio()
        ponerVista(V_INICIO, 0)
    }

    private fun construirInicio() {
        inicio.removeAllViews()
        val todas = store.fichas().filter { store.pasaFiltro(it) }
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0)
        val hoy = todas.count { it.optLong("d") >= cal.timeInMillis }

        // encabezado con logo
        val cab = LinearLayout(this)
        cab.orientation = LinearLayout.HORIZONTAL
        cab.gravity = Gravity.CENTER_VERTICAL
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.logo_jerocar)
        cab.addView(logo, LinearLayout.LayoutParams(d(54f), d(54f)))
        val tit = LinearLayout(this)
        tit.orientation = LinearLayout.VERTICAL
        tit.setPadding(d(12f), 0, 0, 0)
        tit.addView(Estilo.texto(this, "JEROCAR", 22f, Estilo.TEXTO, true).also { it.letterSpacing = 0.18f })
        tit.addView(Estilo.texto(this, "Radar de compraventa de vehículos", 12.5f, Estilo.GRIS))
        cab.addView(tit, LinearLayout.LayoutParams(0, -2, 1f))
        val aj = Estilo.icono(this, R.drawable.ic_sliders, Estilo.GRIS, 24f)
        aj.background = Estilo.fondo(Estilo.TARJETA, 12f, this, Estilo.BORDE)
        aj.setPadding(d(9f), d(9f), d(9f), d(9f))
        aj.layoutParams = LinearLayout.LayoutParams(d(42f), d(42f))
        aj.setOnClickListener { startActivity(Intent(this, AjustesActivity::class.java)) }
        cab.addView(aj)
        inicio.addView(cab)
        inicio.addView(Estilo.espacio(this, 18f))

        // tarjeta de estado (degradado)
        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.setPadding(d(18f), d(18f), d(18f), d(18f))
        val hf = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#161A26"), Color.parseColor("#10121A")),
        )
        hf.cornerRadius = d(20f).toFloat()
        hf.setStroke(d(1f).coerceAtLeast(1), Color.parseColor("#2B3A4E"))
        hero.background = hf
        hero.addView(Estilo.texto(this, "ZONA ACTIVA", 10.5f, Estilo.CIAN, true).also { it.letterSpacing = 0.2f })
        hero.addView(Estilo.texto(this, "${store.departamento} · ${Revision.pesos(store.precioMin)} – ${Revision.pesos(store.precioMax)}", 16f, Color.WHITE, true))
        val rf = store.resumenFiltro()
        if (rf.isNotBlank()) hero.addView(Estilo.texto(this, rf, 12.5f, Estilo.GRIS).also { it.setPadding(0, d(3f), 0, 0) })
        hero.addView(Estilo.espacio(this, 14f))
        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        fun stat(valor: String, etiqueta: String) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.addView(Estilo.texto(this, valor, 26f, Color.WHITE).also { it.typeface = Estilo.FINA })
            c.addView(Estilo.texto(this, etiqueta.uppercase(), 9.5f, Estilo.GRIS, true).also { it.letterSpacing = 0.12f })
            stats.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        stat("$hoy", "detectados hoy")
        stat("${todas.size}", "en seguimiento")
        stat(store.ultimaRevision.ifBlank { "—" }, "última revisión")
        hero.addView(stats)
        inicio.addView(hero)
        inicio.addView(Estilo.espacio(this, 16f))

        // botón principal
        val bRev = Estilo.boton(this, "Revisar ahora", true) { revisar() }
        val lupa = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_search)?.mutate()
        lupa?.setTint(Color.parseColor("#0A0B10"))
        lupa?.setBounds(0, 0, d(20f), d(20f))
        bRev.setCompoundDrawables(lupa, null, null, null)
        bRev.compoundDrawablePadding = d(10f)
        bRev.setPadding(d(72f), 0, d(72f), 0)
        inicio.addView(bRev, LinearLayout.LayoutParams(-1, -2))
        val rec = if (store.intervalo > 0) "Recordatorio cada ${store.intervalo} min · ${store.horaInicio}:00 a ${store.horaFin}:00" else "Recordatorio apagado"
        inicio.addView(Estilo.texto(this, rec, 12f, Estilo.GRIS).also { it.gravity = Gravity.CENTER; it.setPadding(0, d(8f), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        inicio.addView(Estilo.espacio(this, 22f))

        // últimos detectados
        val filaT = LinearLayout(this)
        filaT.orientation = LinearLayout.HORIZONTAL
        filaT.gravity = Gravity.CENTER_VERTICAL
        filaT.addView(Estilo.texto(this, "ÚLTIMOS DETECTADOS", 12f, Estilo.GRIS, true).also { it.letterSpacing = 0.15f }, LinearLayout.LayoutParams(0, -2, 1f))
        val ver = Estilo.texto(this, "Ver todos", 13f, Estilo.CIAN, true)
        ver.setOnClickListener { mostrarDetectados(0) }
        filaT.addView(ver)
        inicio.addView(filaT)
        inicio.addView(Estilo.espacio(this, 8f))
        val ultimos = todas.sortedByDescending { it.optLong("d") }.take(3)
        if (ultimos.isEmpty()) {
            inicio.addView(vacio("Todavía no hay carros detectados.\nToque “Revisar ahora” para empezar."))
        } else {
            ultimos.forEach { inicio.addView(tarjeta(it)) }
        }
        inicio.addView(Estilo.espacio(this, 18f))

        // fuentes
        inicio.addView(Estilo.texto(this, "FUENTES", 12f, Estilo.GRIS, true).also { it.letterSpacing = 0.15f })
        inicio.addView(Estilo.espacio(this, 8f))
        val f1 = LinearLayout(this)
        f1.orientation = LinearLayout.HORIZONTAL
        f1.addView(mosaico(R.drawable.ic_car, "TC", "TuCarro hoy", "Publicados hoy") { abrir(0) }, mosaicoLp(true))
        f1.addView(mosaico(R.drawable.ic_layers, "TC", "TuCarro todo", "Todo el inventario") { abrir(1) }, mosaicoLp(false))
        inicio.addView(f1)
        val f2 = LinearLayout(this)
        f2.orientation = LinearLayout.HORIZONTAL
        f2.addView(mosaico(R.drawable.ic_store, "FB", "Marketplace", "Vehículos recientes") { abrir(2) }, mosaicoLp(true))
        f2.addView(mosaico(R.drawable.ic_sliders, null, "Ajustes", "Zona, precio y avisos") { startActivity(Intent(this, AjustesActivity::class.java)) }, mosaicoLp(false))
        inicio.addView(f2)
    }

    private fun mosaicoLp(izq: Boolean): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(0, -2, 1f)
        p.setMargins(if (izq) 0 else d(5f), d(5f), if (izq) d(5f) else 0, d(5f))
        return p
    }

    private fun mosaico(ico: Int, ins: String?, t: String, sub: String, accion: () -> Unit): View {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(d(16f), d(16f), d(16f), d(16f))
        c.background = Estilo.fondo(Estilo.TARJETA, 18f, this, Estilo.BORDE)
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        val circ = FrameLayout(this)
        circ.background = Estilo.fondo(Estilo.TARJETA2, 12f, this, Estilo.BORDE)
        circ.addView(Estilo.icono(this, ico, Estilo.CIAN, 22f), FrameLayout.LayoutParams(d(22f), d(22f), Gravity.CENTER))
        fila.addView(circ, LinearLayout.LayoutParams(d(42f), d(42f)))
        if (ins != null) {
            val b = if (ins == "TC") Estilo.insignia(this, "TC", Color.parseColor("#FFE600"), Color.parseColor("#111111"))
            else Estilo.insignia(this, "FB", Color.parseColor("#1877F2"), Color.WHITE)
            fila.addView(b, LinearLayout.LayoutParams(-2, d(14f)).also { p -> p.leftMargin = d(8f) })
        }
        c.addView(fila)
        c.addView(Estilo.espacio(this, 12f))
        c.addView(Estilo.texto(this, t, 15f, Estilo.TEXTO, true))
        c.addView(Estilo.texto(this, sub, 12f, Estilo.GRIS))
        c.setOnClickListener { accion() }
        return c
    }

    private fun vacio(t: String): View {
        val v = Estilo.texto(this, t, 14f, Estilo.GRIS)
        v.gravity = Gravity.CENTER
        v.setPadding(d(16f), d(22f), d(16f), d(22f))
        v.background = Estilo.fondo(Estilo.TARJETA, 16f, this, Estilo.BORDE)
        return v
    }

    // ------------------------------------------------------------------ WEB

    private fun url(i: Int): String = when (i) {
        0 -> TuCarro.url(store, 1)
        1 -> TuCarro.urlTodos(store)
        else -> TuCarro.marketplace(store, diasMarket)
    }

    private var diasMarket = 1
    private var mensajePendiente: String? = null

    /** Enlaces de WhatsApp de la página del vendedor: se abren en WhatsApp con el mensaje ya escrito. */
    private fun abrirWhatsApp(u: android.net.Uri): Boolean {
        val host = u.host.orEmpty()
        val esWa = u.scheme == "whatsapp" || host.contains("wa.me") || host.contains("api.whatsapp.com") || host.contains("web.whatsapp.com")
        if (!esWa) return false
        val msg = mensajePendiente
        val destino = if (msg != null && u.scheme != "whatsapp") {
            val b = u.buildUpon().clearQuery()
            u.queryParameterNames.filter { it != "text" }.forEach { k -> u.getQueryParameter(k)?.let { b.appendQueryParameter(k, it) } }
            b.appendQueryParameter("text", msg)
            b.build()
        } else {
            u
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, destino))
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "No pude abrir WhatsApp", android.widget.Toast.LENGTH_SHORT).show()
        }
        return true
    }
    private var modoSeleccion = false

    private val jsSelOn = """
        (function(){
          window.__jsel=true;
          if(!window.__jselInit){
            window.__jselInit=true;
            var RX=/marketplace(?:\\\/|\/|%2F)item(?:\\\/|\/|%2F)(\d{6,})/;
            function tarjeta(t){
              var el=t, n=0;
              while(el && el!==document.body && n<12){
                var h=el.outerHTML||'';
                if(h.length<20000){
                  var all=h.match(new RegExp(RX.source,'g'))||[];
                  var ids={}; all.forEach(function(x){var m=x.match(RX); if(m) ids[m[1]]=1;});
                  var k=Object.keys(ids);
                  if(k.length===1 && (el.querySelector('img')||el.tagName==='A')) return {el:el,id:k[0]};
                  if(k.length>1) return null;
                }
                el=el.parentElement; n++;
              }
              return null;
            }
            function marcar(c){
              var el=c.el;
              if(el.getAttribute('data-jsel-id')){
                el.removeAttribute('data-jsel-id'); el.style.outline=''; var b=el.querySelector('.jsel-b'); if(b) b.remove();
              } else {
                el.setAttribute('data-jsel-id',c.id); el.style.outline='5px solid #ff8a00'; el.style.outlineOffset='-5px';
                if(getComputedStyle(el).position==='static') el.style.position='relative';
                var t=document.createElement('div'); t.className='jsel-b'; t.textContent='✓';
                t.style.cssText='position:absolute;top:8px;left:8px;z-index:99;background:#ff8a00;color:#fff;font-weight:bold;font-size:20px;width:34px;height:34px;border-radius:17px;text-align:center;line-height:34px;pointer-events:none';
                el.appendChild(t);
              }
              try{ Jerocar.contador(document.querySelectorAll('[data-jsel-id]').length); }catch(e){}
            }
            var x0=0,y0=0,mov=false;
            function bloquear(e){ if(!window.__jsel) return; if(e.target.closest && e.target.closest('[data-jsel-ignorar]')) return; e.stopPropagation(); if(e.type!=='touchstart'&&e.type!=='touchmove') e.preventDefault(); }
            document.addEventListener('touchstart',function(e){ if(!window.__jsel) return; var p=e.touches[0]; x0=p.clientX; y0=p.clientY; mov=false; e.stopPropagation(); },true);
            document.addEventListener('touchmove',function(e){ if(!window.__jsel) return; var p=e.touches[0]; if(Math.abs(p.clientX-x0)>10||Math.abs(p.clientY-y0)>10) mov=true; e.stopPropagation(); },true);
            document.addEventListener('touchend',function(e){
              if(!window.__jsel) return;
              e.stopPropagation();
              if(mov) return;
              e.preventDefault();
              var c=tarjeta(e.target);
              if(c) marcar(c); else { try{ Jerocar.aviso('Toque sobre la foto del carro'); }catch(err){} }
            },true);
            ['click','pointerdown','pointerup','mousedown','mouseup','contextmenu'].forEach(function(ev){ document.addEventListener(ev,bloquear,true); });
          }
          try{ Jerocar.contador(document.querySelectorAll('[data-jsel-id]').length); }catch(e){}
          return document.querySelectorAll('[data-jsel-id]').length;
        })()
    """.trimIndent()

    private val jsSelOff = """
        (function(){ window.__jsel=false;
          document.querySelectorAll('[data-jsel-id]').forEach(function(a){a.removeAttribute('data-jsel-id');a.style.outline='';var b=a.querySelector('.jsel-b');if(b)b.remove();});
          try{ Jerocar.contador(0); }catch(e){}
        })()
    """.trimIndent()

    private val jsSelLeer = """
        (function(){
          function miles(d){return d.replace(/\B(?=(\d{3})+(?!\d))/g,'.');}
          var out=[];
          document.querySelectorAll('[data-jsel-id]').forEach(function(a){
            var id=a.getAttribute('data-jsel-id');
            var lines=(a.innerText||'').split('\n').map(function(x){return x.trim();}).filter(function(x){return x&&x!=='✓';});
            var p='',t='',km='',loc='';
            lines.forEach(function(l){
              if(!p && l.indexOf('$')>=0){ var dg=l.replace(/\D/g,''); if(dg) p=miles(dg); return; }
              if(!km && /(km|millas)/i.test(l)){ km=l; return; }
              if(!t){ t=l; return; }
              loc=l;
            });
            var img=a.querySelector('img');
            out.push({id:'FB'+id,t:t,p:p,u:'https://www.facebook.com/marketplace/item/'+id+'/',img:img?(img.currentSrc||img.src):'',a:km,l:loc});
          });
          return JSON.stringify(out);
        })()
    """.trimIndent()

    /** Puente mínimo para que la página avise cuántos van seleccionados. */
    inner class Puente {
        @android.webkit.JavascriptInterface
        fun contador(n: Int) {
            runOnUiThread {
                if (modoSeleccion) botonGuardar.text = if (n > 0) "⭐ Guardar seleccionados ($n)" else "⭐ Guardar seleccionados"
            }
        }

        @android.webkit.JavascriptInterface
        fun aviso(t: String) {
            runOnUiThread { android.widget.Toast.makeText(this@MainActivity, t.take(80), android.widget.Toast.LENGTH_SHORT).show() }
        }
    }

    /** Desde la notificación: Marketplace de hoy con "Seleccionar varios" ya activo. */
    private fun marketplaceSeleccion() {
        diasMarket = 1
        modoSeleccion = false
        abrir(2)
        android.widget.Toast.makeText(this, "Ponga sus filtros, baje para cargar carros y toque “🔍 Revisar Marketplace”", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun activarSeleccion(si: Boolean) {
        modoSeleccion = si
        web.evaluateJavascript(if (si) jsSelOn else jsSelOff, null)
        pintarSegmento()
        actualizarBoton(web.url.orEmpty())
        if (si) {
            android.widget.Toast.makeText(this, "Toque (un toque corto) los carros que le interesan y luego “⭐ Guardar seleccionados”", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun actualizarBoton(url: String) {
        val esFb = url.contains("facebook.com")
        when {
            esFb && modoSeleccion && !url.contains("/marketplace/item/") -> {
                botonGuardar.text = "⭐ Guardar seleccionados"
                botonGuardar.visibility = View.VISIBLE
            }
            esFb && url.contains("/marketplace/item/") -> {
                botonGuardar.text = "⭐ Guardar y volver"
                botonGuardar.visibility = View.VISIBLE
            }
            esFb && url.contains("/marketplace") -> {
                botonGuardar.text = "🔍 Revisar Marketplace"
                botonGuardar.visibility = View.VISIBLE
            }
            else -> botonGuardar.visibility = View.GONE
        }
    }

    private fun guardarSeleccionados() {
        web.evaluateJavascript(jsSelLeer) { res ->
            val arr = try {
                JSONArray(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONArray()
            }
            if (arr.length() == 0) {
                android.widget.Toast.makeText(this, "No ha seleccionado ningún carro todavía", android.widget.Toast.LENGTH_SHORT).show()
                return@evaluateJavascript
            }
            var nuevos = 0
            var repetidos = 0
            val aGuardar = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (store.existeFicha(o.optString("id"))) {
                    repetidos++
                } else {
                    val f = Compartidos.ficha(o.optString("id"), o.optString("t"), o.optString("p"), o.optString("u"), o.optString("img"), o.optString("a"))
                    f.put("l", o.optString("l"))
                    aGuardar.put(f)
                    nuevos++
                }
            }
            if (aGuardar.length() > 0) store.registrarFichas(aGuardar)
            val msg = "⭐ $nuevos guardado(s) en Detectados" + if (repetidos > 0) " · $repetidos ya estaban" else ""
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
            web.evaluateJavascript(jsSelOff, null)
            web.evaluateJavascript(jsSelOn, null)
        }
    }

    /**
     * Lee los carros de Marketplace que ya están cargados en la pantalla que el usuario está viendo
     * (con los filtros que él mismo puso). No baja la página ni navega: solo lo que ya cargó.
     */
    private val jsFbPantalla = """
        (function(){
          var RX=/marketplace(?:\\\/|\/|%2F)item(?:\\\/|\/|%2F)(\d{6,})/;
          function miles(d){return d.replace(/\B(?=(\d{3})+(?!\d))/g,'.');}
          function idDe(el){
            var h=(el.outerHTML||'').substring(0,30000);
            var m=h.match(new RegExp(RX.source,'g'));
            if(m){ var u=m.map(function(x){return x.match(RX)[1];}).filter(function(v,i,s){return s.indexOf(v)===i;}); return u.length===1?u[0]:(u.length>1?'MULTI':''); }
            return '';
          }
          function datos(el,id){
            var img=el.querySelector('img');
            var lab=[]; var x=el; for(var q=0;q<3&&x;q++){ if(x.getAttribute&&x.getAttribute('aria-label')) lab.push(x.getAttribute('aria-label')); x=x.parentElement; }
            el.querySelectorAll('[aria-label]').forEach(function(n){lab.push(n.getAttribute('aria-label'));});
            if(img&&img.getAttribute('alt')) lab.push(img.getAttribute('alt'));
            var lines=((el.innerText||'')+'\n'+lab.join('\n')).split(/\n|, (?=\$)/).map(function(x){return x.trim();}).filter(function(x){return x;});
            var p='',t='',km='',loc='';
            lines.forEach(function(l){
              if(!p && /^(\$|COP)/.test(l)){ var mm=l.match(/(?:\$|COP)\s?(\d[\d.,\s\u00a0\u202f]*)/); var dg=mm?mm[1].replace(/\D/g,''):''; if(dg){ p=miles(dg); return; } }
              if(!km && /\d.*(km|millas)/i.test(l)){ km=l; return; }
              if(!t && l.length>3 && !/^\$/.test(l) && !/^(GRATIS|Publicidad)$/i.test(l)){ t=l; return; }
              if(!loc && l!==t && /,/.test(l)) loc=l;
            });
            var cands=[]; el.querySelectorAll('img').forEach(function(im){ if(im.getAttribute('alt')) cands.push(im.getAttribute('alt')); }); lab.forEach(function(x){cands.push(x);});
            var alt=''; cands.forEach(function(c){ if(!alt && /(for sale|en venta)/i.test(c)) alt=c.replace(/\s+/g,' ').trim(); });
            if(alt){ el.querySelectorAll('img').forEach(function(im){ if((im.getAttribute('alt')||'').replace(/\s+/g,' ').trim()===alt) img=im; }); }
            var am=alt.match(/^(.*?)\s+for sale\s*-\s*(?:Used|New|Usado|Nuevo)?\s*-?\s*\$\s?([\d\s.,\u00a0\u202f]+)\s+in\s+([\s\S]*)$/i)||alt.match(/^(.*?)\s+en venta\s*-.*?\$\s?([\d\s.,\u00a0\u202f]+)\s+en\s+(.*)$/i);
            if(am){
              var tt=am[1].replace(/\+/g,' ').replace(/\s+/g,' ').trim();
              var ym=tt.match(/^(19[5-9]\d|20[0-4]\d)\s+(.*)$/); if(ym){ tt=ym[2].replace(new RegExp('\\b'+ym[1]+'\\b','g'),'').replace(/\s+/g,' ').trim()+' '+ym[1]; }
              tt=tt.replace(/\s*[-–]\s*\$[\s\S]*$/,'').trim(); if(!ym){ var y2=tt.match(/\b(19[5-9]\d|20[0-4]\d)\b/); if(y2) km=y2[1]; }
              t=tt; if(!p){ var dg2=am[2].replace(/\D/g,''); if(dg2) p=miles(dg2); } loc=am[3].trim(); if(ym) km=ym[1];
            }
            var u= id ? 'https://www.facebook.com/marketplace/item/'+id+'/' : '';
            return {id:id?'FB'+id:'',t:t,p:p,u:u,img:img?(img.currentSrc||img.src):'',a:km,l:loc};
          }
          var vistos={}, out=[], enlaces=0, sinId=0, diag=[];
          document.querySelectorAll('a[href]').forEach(function(a){
            var m=(a.getAttribute('href')||'').match(RX); if(!m) return;
            enlaces++;
            var id=m[1]; if(vistos[id]) return; vistos[id]=1;
            var el=a, n=0;
            while(el.parentElement && n<4 && (el.innerText||'').length<25){ var pa=el.parentElement; if(idDe(pa)==='MULTI') break; el=pa; n++; }
            out.push(datos(el,id));
          });
          if(out.length===0){
            var precios=[];
            document.querySelectorAll('body *').forEach(function(n){
              if(n.children.length>2) return;
              var tx=(n.innerText||'').trim();
              if(/^(\$\s?[\d\s.,\u00a0\u202f]{1,16}|GRATIS)$/.test(tx) && !(n.parentElement && (n.parentElement.innerText||'').trim()===tx && precios.indexOf(n.parentElement)>=0)) precios.push(n);
            });
            precios=precios.filter(function(n){ return !precios.some(function(o){return o!==n && n.contains(o);}); });
            precios.forEach(function(pn,ix){
              var el=pn, id='', tarjeta=null;
              for(var k=0;k<9&&el.parentElement;k++){
                el=el.parentElement;
                var cuantos=0; precios.forEach(function(o){ if(el.contains(o)) cuantos++; });
                if(cuantos>1) break;
                tarjeta=el;
                var r=idDe(el); if(r==='MULTI') break; if(r){ id=r; break; }
              }
              if(!tarjeta) return;
              if(ix<3){
                var cad=[]; var z=pn; for(var w=0;w<8&&z;w++){ var at=[]; if(z.attributes) for(var y=0;y<z.attributes.length;y++){ var A=z.attributes[y]; if(A.name!=='class'&&A.name!=='style') at.push(A.name+'='+String(A.value).substring(0,80)); } cad.push(z.tagName+'['+at.join(' ')+']'); z=z.parentElement; }
                var im=tarjeta.querySelector('img');
                diag.push('#'+ix+' '+(pn.innerText||'').trim()+' id='+id+' alt='+(im?(im.getAttribute('alt')||'').substring(0,80):'-')+'\n  '+cad.join('\n  '));
              }
              var d=datos(tarjeta,id);
              if(!id){
                sinId++;
                var base=d.p+'|'+d.t; var hs=0; for(var c=0;c<base.length;c++){hs=(hs*31+base.charCodeAt(c))|0;}
                d.id='FBH'+Math.abs(hs);
                var cm=location.pathname.match(/marketplace\/([^\/]+)/); var city=(cm&&['item','search','category','you'].indexOf(cm[1])<0)?cm[1]+'/':'';
                d.u='https://www.facebook.com/marketplace/'+city+'search/?query='+encodeURIComponent((d.t||'carro').replace(/\s(19|20)\d\d$/,''))+(d.p?'&minPrice='+d.p.replace(/\D/g,'')+'&maxPrice='+d.p.replace(/\D/g,''):'');
              }
              if(vistos[d.id]) return; vistos[d.id]=1;
              out.push(d);
            });
          }
          var html=document.documentElement.outerHTML;
          var cItem=(html.match(new RegExp(RX.source,'g'))||[]).length;
          var cLargos=(html.match(/\b\d{15,17}\b/g)||[]).length;
          return JSON.stringify({carros:out,enlaces:enlaces,sinId:sinId,url:location.href,
            txt:'items en html='+cItem+' numeros largos='+cLargos+'\n'+diag.join('\n')});
        })()
    """.trimIndent()

    private fun revisarMarketplace() {
        android.widget.Toast.makeText(this, "🔍 Leyendo los carros de la pantalla…", android.widget.Toast.LENGTH_SHORT).show()
        web.evaluateJavascript(jsFbPantalla) { res ->
            val r = try {
                JSONObject(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONObject()
            }
            val arr = r.optJSONArray("carros") ?: JSONArray()
            val cumplen = mutableListOf<JSONObject>()
            val nuevos = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val f = Compartidos.ficha(o.optString("id"), o.optString("t"), o.optString("p"), o.optString("u"), o.optString("img"), o.optString("a"))
                f.put("l", o.optString("l"))
                if (!store.pasaFiltroMarketplace(f)) continue
                cumplen.add(f)
                if (!store.existeFicha(f.optString("id"))) nuevos.add(f)
            }
            val resumen = "Marketplace: leí ${arr.length()}, ${cumplen.size} cumplen, ${nuevos.size} nuevos"
            store.diagnostico = "Revisión Marketplace " + java.text.SimpleDateFormat("dd/MM hh:mm a", java.util.Locale("es", "CO")).format(java.util.Date()) +
                "\n" + resumen + "\nEnlaces: " + r.optInt("enlaces") + " · sin código: " + r.optInt("sinId") + "\nURL: " + r.optString("url") +
                "\n" + r.optString("txt")
            mostrarResultadoMarketplace(arr.length(), cumplen.size, nuevos)
        }
    }

    private fun mostrarResultadoMarketplace(leidos: Int, cumplen: Int, nuevos: List<JSONObject>) {
        val b = android.app.AlertDialog.Builder(this)
        b.setTitle("🔍 Revisión de Marketplace")
        if (leidos == 0) {
            b.setMessage("No encontré carros en la pantalla.\n\nEspere a que cargue la página, baje un poco y vuelva a tocar Revisar. Si sigue igual, envíeme el diagnóstico desde Ajustes.")
            b.setPositiveButton("Entendido", null)
            b.show()
            return
        }
        val sb = StringBuilder("Leí $leidos carros · $cumplen cumplen sus ajustes · ${nuevos.size} nuevos\n")
        nuevos.take(12).forEach { o ->
            sb.append("\n• ").append(o.optString("t").take(40))
            if (o.optString("p").isNotBlank()) sb.append(" · $").append(o.optString("p"))
        }
        if (nuevos.size > 12) sb.append("\n… y ${nuevos.size - 12} más")
        if (nuevos.isEmpty()) sb.append("\nNo hay carros nuevos para pasar. Baje para cargar más y vuelva a revisar.")
        b.setMessage(sb.toString())
        if (nuevos.isNotEmpty()) {
            b.setPositiveButton("⭐ Pasar a Detectados (${nuevos.size})") { _, _ ->
                val a = JSONArray()
                nuevos.forEach { a.put(it) }
                store.registrarFichas(a)
                android.widget.Toast.makeText(this, "⭐ ${nuevos.size} pasado(s) a Detectados", android.widget.Toast.LENGTH_LONG).show()
            }
            b.setNegativeButton("Cancelar", null)
        } else {
            b.setPositiveButton("Entendido", null)
        }
        b.show()
    }

    private fun clave(): String = "vistosWeb$pestana"

    private fun tomarFoto() {
        foto = HashMap(store.vistos(clave()))
    }

    private fun abrir(i: Int) {
        mensajePendiente = null
        if (i != 2) modoSeleccion = false
        modoRevision = false
        pestana = i
        tomarFoto()
        tituloWeb.text = if (i == 2) "Marketplace" else "TuCarro · ${store.departamento}"
        pintarSegmento()
        banner.visibility = View.GONE
        ponerVista(V_WEB, if (i == 2) 3 else 2)
        web.loadUrl(url(i))
    }

    private val jsItemFb = """
        (function(){
          function m(n){var e=document.querySelector('meta[property="'+n+'"]');return e?(e.content||''):'';}
          var t=m('og:title')||document.title||'';
          var dsc=m('og:description'); var img=m('og:image');
          var txt=(document.body?document.body.innerText:'').substring(0,4000);
          var pm=(t+' '+dsc+' '+txt).match(/\$\s?(\d{1,3}(?:[.\s,]\d{3})+)/);
          var h1=document.querySelector('h1'); if(h1&&h1.innerText.trim().length>3) t=h1.innerText.trim();
          return JSON.stringify({t:t,dsc:dsc.substring(0,120),img:img,p:pm?pm[1].replace(/[\s,]/g,'.'):'',u:location.href.split('?')[0]});
        })()
    """.trimIndent()

    private fun idDeUrl(url: String): String? {
        Regex("/marketplace/item/(\\d+)").find(url)?.let { return "FB" + it.groupValues[1] }
        Regex("MCO-?(\\d{6,})").find(url)?.let { return "MCO" + it.groupValues[1] }
        return null
    }

    /** Si la publicación abierta ya no está disponible, se quita de Detectados. */
    private fun revisarFinalizada(url: String) {
        val id = idDeUrl(url) ?: return
        if (url.contains("carros.tucarro.com.co") || !store.existeFicha(id)) return
        handler.postDelayed({
            web.evaluateJavascript(
                "(function(){var t=(document.body?document.body.innerText:'').toLowerCase();" +
                    "var k=['publicación finalizada','publicacion finalizada','publicación pausada','publicacion pausada'," +
                    "'esta publicación ya no está disponible','ya no está disponible','this listing is no longer available'];" +
                    "for(var i=0;i<k.length;i++){if(t.indexOf(k[i])>=0)return k[i];}return '';})()",
            ) { r ->
                val motivo = r?.trim('"').orEmpty()
                if (motivo.isNotBlank() && web.url.orEmpty() == url) {
                    store.quitarFicha(id)
                    android.widget.Toast.makeText(this, "Ya no está publicado: lo quité de Detectados", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }, 2500)
    }

    private fun guardarMarketplace() {
        val actual = web.url.orEmpty()
        val m = Regex("/marketplace/item/(\\d+)").find(actual)
        if (m == null) {
            android.widget.Toast.makeText(this, "Abra primero una publicación de Marketplace", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        web.evaluateJavascript(jsItemFb) { res ->
            val o = try {
                JSONObject(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONObject()
            }
            val ficha = Compartidos.ficha(
                "FB" + m.groupValues[1],
                o.optString("t"), o.optString("p"), "https://www.facebook.com/marketplace/item/${m.groupValues[1]}/",
                o.optString("img"), o.optString("dsc"),
            )
            if (store.existeFicha(ficha.optString("id"))) {
                android.widget.Toast.makeText(this, "Ya estaba en Detectados", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                store.registrarFichas(JSONArray().put(ficha))
                android.widget.Toast.makeText(this, "⭐ Guardado en Detectados", android.widget.Toast.LENGTH_SHORT).show()
            }
            if (web.canGoBack()) web.goBack()
        }
    }

    // ------------------------------------------------------------------ LISTAS

    private fun prepararLista(titulo: String, nav: Int) {
        tituloLista.text = titulo
        lista.removeAllViews()
        listaScroll.scrollTo(0, 0)
        ponerVista(V_LISTA, nav)
    }

    // ---- revisión de varias fuentes (TuCarro + CarroYa), siempre iniciada por un toque
    private var pasos: List<Paso> = emptyList()
    private var pasoIdx = 0
    private var intentosPaso = 0
    private val fotos = HashMap<String, Map<String, Long>>()
    private val nuevosRev = mutableListOf<JSONObject>()
    private val resumenRev = mutableListOf<String>()
    private var anteriorRev = ""

    private fun revisar() {
        modoRevision = true
        pestana = 0
        pasos = Fuentes.pasos(store)
        pasoIdx = 0
        fotos.clear()
        pasos.map { it.clave }.distinct().forEach { fotos[it] = HashMap(store.vistos(it)) }
        nuevosRev.clear()
        resumenRev.clear()
        anteriorRev = store.ultimaRevision
        store.diagnostico = ""
        prepararLista("Revisando…", 0)
        mostrarCargando()
        tituloWeb.text = "Revisión"
        segmento.visibility = View.GONE
        cargarPaso()
        reloj.removeCallbacksAndMessages(null)
        reloj.postDelayed({ if (modoRevision) terminarRevision() }, 150_000)
    }

    private fun mostrarCargando() {
        lista.removeAllViews()
        val cargando = LinearLayout(this)
        cargando.orientation = LinearLayout.VERTICAL
        cargando.gravity = Gravity.CENTER
        cargando.setPadding(0, d(60f), 0, d(60f))
        cargando.addView(ProgressBar(this))
        val nombre = pasos.getOrNull(pasoIdx)?.nombre ?: ""
        cargando.addView(Estilo.texto(this, "Consultando $nombre · ${pasoIdx + 1} de ${pasos.size}", 14f, Estilo.GRIS).also { it.gravity = Gravity.CENTER; it.setPadding(0, d(14f), 0, 0) })
        lista.addView(cargando)
    }

    private fun cargarPaso() {
        val paso = pasos.getOrNull(pasoIdx) ?: return terminarRevision()
        mostrarCargando()
        // si la página no carga en 25 s, se pasa a la siguiente fuente
        handler.removeCallbacksAndMessages(null)
        val idx = pasoIdx
        handler.postDelayed({
            if (modoRevision && pasoIdx == idx) {
                resumenRev.add("${paso.nombre}: no respondió")
                pasoIdx++
                cargarPaso()
            }
        }, 25_000)
        web.loadUrl(paso.url)
    }

    private var bajadas = 0
    private val acumCY = LinkedHashMap<String, JSONObject>()
    private var sinNuevosCY = 0

    /** Lee, baja una pantalla, vuelve a leer… hasta que no aparezcan más carros (máx. 25 paradas). */
    private fun recorrerCarroYa(paso: Paso) {
        if (!modoRevision || pasos.getOrNull(pasoIdx) != paso) return
        web.evaluateJavascript(paso.js) { res ->
            val n = Fuentes.juntar(acumCY, res)
            sinNuevosCY = if (n == 0) sinNuevosCY + 1 else 0
            bajadas++
            web.evaluateJavascript(Fuentes.JS_PASITO) { fin ->
                val alFinal = fin == "true"
                if (bajadas < 26 && !(alFinal && sinNuevosCY >= 2) && sinNuevosCY < 4) {
                    handler.postDelayed({ recorrerCarroYa(paso) }, 900)
                } else {
                    terminarPaso(paso, JSONArray(acumCY.values.toList()))
                }
            }
        }
    }

    private fun analizarPaso() {
        val paso = pasos.getOrNull(pasoIdx) ?: return
        if (paso.nombre == "CarroYa" && bajadas == 0) {
            bajadas = 1
            acumCY.clear()
            sinNuevosCY = 0
            tituloWeb.text = "Revisando CarroYa…"
            segmento.visibility = View.GONE
            mostrarBanner("🔍 Revisando CarroYa · no toque la pantalla, ya casi termina")
            ponerVista(V_WEB, 0)
            web.evaluateJavascript(Fuentes.JS_ARRIBA, null)
            handler.postDelayed({ recorrerCarroYa(paso) }, 800)
            return
        }
        web.evaluateJavascript(paso.js) { res ->
            if (!modoRevision || pasos.getOrNull(pasoIdx) != paso) return@evaluateJavascript
            val arr = try {
                JSONArray(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONArray()
            }
            if (arr.length() == 0 && intentosPaso < 3) {
                intentosPaso++
                handler.postDelayed({ analizarPaso() }, 2500)
                return@evaluateJavascript
            }
            if (arr.length() == 0) {
                web.evaluateJavascript("(function(){var b=document.body?document.body.innerHTML:'';var m=b.search(/\\$\\s?\\d{1,3}(\\.\\d{3}){2,}/);var a=Math.max(0,(m<0?0:m)-2000);return location.href+'\\n'+b.length+' precio@'+m+'\\n'+b.substring(a,a+3500);})()") { snip ->
                    val t = try { JSONTokener(snip).nextValue() as String } catch (e: Exception) { "" }
                    store.diagnostico = "Página sin resultados (${paso.nombre}):\n$t"
                }
            }
            terminarPaso(paso, arr)
        }
    }

    private fun terminarPaso(paso: Paso, arr: JSONArray) {
        if (paso.nombre == "CarroYa") {
            banner.visibility = View.GONE
            ponerVista(V_LISTA, 0)
        }
        run {
            if (paso.nombre == "CarroYa" && arr.length() < 5) {
                web.evaluateJavascript(Fuentes.JS_TEXTO) { tx ->
                    val t = try { JSONTokener(tx).nextValue() as String } catch (e: Exception) { "" }
                    store.diagnostico = store.diagnostico + "\n\nTexto de CarroYa (leí ${arr.length()}):\n" + t
                }
            }
            val r = Fuentes.procesar(store, paso, arr, fotos[paso.clave] ?: emptyMap())
            nuevosRev.addAll(r.nuevos.filter { n -> nuevosRev.none { it.optString("id") == n.optString("id") } })
            resumenRev.add(
                when {
                    arr.length() == 0 -> "${paso.nombre}: sin resultados leídos"
                    r.primera -> "${paso.nombre}: leí ${arr.length()}, ${r.filtrados.length()} cumplen sus ajustes (primera revisión)"
                    else -> "${paso.nombre}: leí ${arr.length()}, ${r.filtrados.length()} cumplen, ${r.nuevos.size} nuevos"
                },
            )
            if (paso.nombre == "TuCarro" && r.nuevos.isNotEmpty()) {
                web.evaluateJavascript(jsResaltar(r.nuevos.map { it.getString("id") }), null)
            }
            pasoIdx++
            if (pasoIdx < pasos.size) cargarPaso() else terminarRevision()
        }
    }

    private fun terminarRevision() {
        if (!modoRevision) return
        modoRevision = false
        handler.removeCallbacksAndMessages(null)
        reloj.removeCallbacksAndMessages(null)
        store.ultimaRevision = SimpleDateFormat("hh:mm a", Locale("es", "CO")).format(Date())
        val desde = if (anteriorRev.isNotBlank()) " desde las $anteriorRev" else ""
        if (nuevosRev.isEmpty()) {
            prepararLista("Nada nuevo$desde", 0)
        } else {
            prepararLista("🆕 ${nuevosRev.size} nuevo(s)$desde", 0)
            nuevosRev.forEach { lista.addView(tarjeta(it, true)) }
        }
        lista.addView(Estilo.espacio(this, 8f))
        lista.addView(vacio(resumenRev.joinToString("\n")))
        val hora = SimpleDateFormat("dd/MM hh:mm a", Locale("es", "CO")).format(Date())
        val previo = store.diagnostico
        store.diagnostico = "Revisión $hora\n" + resumenRev.joinToString("\n") + "\n" + previo
        lista.addView(Estilo.espacio(this, 10f))
        lista.addView(Estilo.boton(this, "Ver TuCarro hoy completo") { abrir(0) })
    }

    private fun precioNum(o: JSONObject): Long =
        o.optString("p").replace(".", "").replace(",", "").trim().toLongOrNull() ?: Long.MAX_VALUE

    private var filtro = 0
    private var periodo = 2 // 0 = hoy, 1 = 5 días, 2 = todo

    private fun esMarketplace(o: JSONObject) = o.optString("f") == "Marketplace"

    /** orden: 0 = más recientes, 1 = menor precio, 2 = mayor precio */
    private fun mostrarDetectados(orden: Int) {
        modoRevision = false
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0)
        val desdeMs = when (periodo) {
            0 -> cal.timeInMillis
            1 -> cal.timeInMillis - 4L * 24 * 3600 * 1000
            else -> 0L
        }
        val todasSin = store.fichas().filter { it.optLong("d") >= desdeMs && store.pasaFiltro(it) }
        val todas = when (filtro) {
            1 -> todasSin.filter { it.has("s") && it.optString("s").isBlank() && !esMarketplace(it) }
            2 -> todasSin.filter { !esMarketplace(it) }
            3 -> todasSin.filter { esMarketplace(it) }
            else -> todasSin
        }
        val ordenadas = when (orden) {
            1 -> todas.sortedBy { precioNum(it) }
            2 -> todas.sortedByDescending { if (precioNum(it) == Long.MAX_VALUE) -1L else precioNum(it) }
            else -> todas.sortedByDescending { it.optLong("d") }
        }
        prepararLista("Detectados (${todas.size})", 1)
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        listOf("Recientes", "Menor precio", "Mayor precio").forEachIndexed { i, t ->
            val p = LinearLayout.LayoutParams(-2, -2)
            p.setMargins(0, 0, d(8f), 0)
            chips.addView(Estilo.chip(this, t, i == orden) { mostrarDetectados(i) }, p)
        }
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(chips)
        lista.addView(hs)
        lista.addView(Estilo.espacio(this, 8f))
        val chips2 = LinearLayout(this)
        chips2.orientation = LinearLayout.HORIZONTAL
        listOf("Todos", "👤 Particulares", "TuCarro", "Marketplace").forEachIndexed { i, t ->
            val p = LinearLayout.LayoutParams(-2, -2)
            p.setMargins(0, 0, d(8f), 0)
            chips2.addView(Estilo.chip(this, t, i == filtro) { filtro = i; mostrarDetectados(orden) }, p)
        }
        val hs2 = HorizontalScrollView(this)
        hs2.isHorizontalScrollBarEnabled = false
        hs2.addView(chips2)
        lista.addView(hs2)
        lista.addView(Estilo.espacio(this, 8f))
        val chips3 = LinearLayout(this)
        chips3.orientation = LinearLayout.HORIZONTAL
        listOf("📅 Hoy", "Últimos 5 días", "Todo").forEachIndexed { i, t ->
            val p = LinearLayout.LayoutParams(-2, -2)
            p.setMargins(0, 0, d(8f), 0)
            chips3.addView(Estilo.chip(this, t, i == periodo) { periodo = i; mostrarDetectados(orden) }, p)
        }
        lista.addView(chips3)
        lista.addView(Estilo.texto(this, "Mantenga presionado un carro para quitarlo.", 11f, Estilo.GRIS).also { it.setPadding(0, d(8f), 0, 0) })
        lista.addView(Estilo.espacio(this, 10f))
        if (todas.isEmpty()) {
            lista.addView(
                vacio(
                    if (filtro == 3) "Aún no ha guardado carros de Marketplace.\nAbra una publicación en 🛒 y toque “⭐ Guardar en Detectados”,\no compártala desde Facebook a Jerocar."
                    else "No hay carros con este filtro todavía.",
                ),
            )
        }
        ordenadas.take(150).forEach { lista.addView(tarjeta(it)) }
    }

    private fun mostrarGuardados() {
        modoRevision = false
        pestana = 0
        val arr = try {
            JSONArray(store.ultimosNuevos)
        } catch (e: Exception) {
            JSONArray()
        }
        prepararLista("🆕 ${arr.length()} nuevo(s)", 0)
        lista.addView(Estilo.texto(this, "Revisado a las ${store.ultimaRevision}", 13f, Estilo.GRIS))
        lista.addView(Estilo.espacio(this, 8f))
        for (i in 0 until arr.length()) lista.addView(tarjeta(arr.getJSONObject(i), true))
        lista.addView(Estilo.espacio(this, 8f))
        lista.addView(Estilo.boton(this, "Ver TuCarro hoy completo") { abrir(0) })
    }

    private fun tarjeta(o: JSONObject, nuevo: Boolean = false): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(d(10f), d(10f), d(12f), d(10f))
        card.background = Estilo.fondo(Estilo.TARJETA, 16f, this, if (nuevo) Estilo.NARANJA else Estilo.BORDE)

        val img = ImageView(this)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        img.background = Estilo.fondo(Estilo.TARJETA2, 12f, this)
        img.outlineProvider = ViewOutlineProvider.BACKGROUND
        img.clipToOutline = true
        card.addView(img, LinearLayout.LayoutParams(d(104f), d(80f)))
        val src = o.optString("img")
        if (src.startsWith("http")) {
            Thread {
                try {
                    val bmp = URL(src).openStream().use { BitmapFactory.decodeStream(it) }
                    runOnUiThread { img.setImageBitmap(bmp) }
                } catch (e: Exception) {
                    // sin foto
                }
            }.start()
        }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(d(12f), 0, 0, 0)
        val etiquetas = LinearLayout(this)
        etiquetas.orientation = LinearLayout.HORIZONTAL
        fun etiqueta(t: String, fondo: Int, color: Int) {
            val b = Estilo.texto(this, t, 10f, color, true)
            b.setPadding(d(7f), d(2f), d(7f), d(2f))
            b.background = Estilo.fondo(fondo, 7f, this)
            b.maxLines = 1
            val p = LinearLayout.LayoutParams(-2, -2)
            p.setMargins(0, 0, d(5f), d(4f))
            etiquetas.addView(b, p)
        }
        if (nuevo) etiqueta("NUEVO", Estilo.NARANJA, Color.WHITE)
        val fuente = o.optString("f").ifBlank { "TuCarro" }
        if (fuente == "Marketplace") {
            etiqueta("Marketplace", Color.parseColor("#1877F2"), Color.WHITE)
        } else {
            etiqueta(fuente, Color.parseColor("#FFE600"), Color.parseColor("#1A1A1A"))
        }
        val vendedor = o.optString("s")
        if (vendedor.isNotBlank()) {
            etiqueta("🏪 $vendedor", Estilo.TARJETA2, Estilo.GRIS)
        } else if (o.has("s")) {
            etiqueta("👤 Particular", Color.parseColor("#123B2C"), Estilo.VERDE)
        }
        col.addView(etiquetas)
        val t = Estilo.texto(this, o.optString("t"), 15f, Estilo.TEXTO, true)
        t.maxLines = 2
        col.addView(t)
        val precio = o.optString("p")
        if (precio.isNotBlank()) col.addView(Estilo.texto(this, "$ $precio", 17f, Estilo.VERDE, true))
        val extra = listOf(o.optString("a"), o.optString("l")).filter { it.isNotBlank() }.joinToString("\n")
        if (extra.isNotBlank()) col.addView(Estilo.texto(this, extra, 12f, Estilo.GRIS).also { it.maxLines = 3 })
        if (o.has("d")) {
            val det = SimpleDateFormat("dd/MM hh:mm a", Locale("es", "CO")).format(Date(o.optLong("d")))
            col.addView(Estilo.texto(this, "● Detectado $det", 11f, Estilo.CIAN))
        }
        card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))

        val u = o.optString("u")
        val abrirEsta = {
            modoRevision = false
            pestana = 0
            tituloWeb.text = if (u.contains("facebook.com")) "Marketplace" else "Publicación"
            segmento.visibility = View.GONE
            banner.visibility = View.GONE
            ponerVista(V_WEB, 2)
            web.loadUrl(u)
        }
        val escribir = Estilo.texto(this, "💬  Escribir al vendedor", 12.5f, Estilo.CIAN, true)
        escribir.setPadding(d(10f), d(6f), d(10f), d(6f))
        escribir.background = Estilo.fondo(Estilo.TARJETA2, 10f, this, Estilo.BORDE)
        escribir.setOnClickListener {
            Mensajes.dialogo(this, store.plantilla, o) { msg ->
                abrirEsta()
                mensajePendiente = msg
                mostrarBanner("💬 Mensaje copiado · toque “Contactar” o “WhatsApp” del vendedor. Si es chat: mantenga presionado › Pegar")
            }
        }
        col.addView(escribir, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = d(8f) })
        card.setOnClickListener {
            modoRevision = false
            pestana = 0
            tituloWeb.text = if (u.contains("facebook.com")) "Marketplace" else "Publicación"
            segmento.visibility = View.GONE
            banner.visibility = View.GONE
            ponerVista(V_WEB, 2)
            web.loadUrl(u)
        }
        val cont = LinearLayout(this)
        cont.orientation = LinearLayout.VERTICAL
        cont.setPadding(0, d(5f), 0, d(5f))
        cont.addView(card)
        card.setOnLongClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("¿Quitar de Detectados?")
                .setMessage(o.optString("t"))
                .setPositiveButton("Quitar") { _, _ ->
                    store.quitarFicha(o.optString("id"))
                    cont.visibility = View.GONE
                }
                .setNegativeButton("Cancelar", null)
                .show()
            true
        }
        return cont
    }

    private fun mostrarBanner(t: String) {
        banner.text = t
        banner.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------------ ANÁLISIS

    private fun analizar() {
        web.evaluateJavascript(JS_LISTA) { res ->
            val arr = try {
                JSONArray(JSONTokener(res).nextValue() as String)
            } catch (e: Exception) {
                JSONArray()
            }
            if (arr.length() == 0) return@evaluateJavascript
            if (!web.url.orEmpty().let { it.contains("carros.tucarro.com.co") || it.contains("carros.mercadolibre.com.co") }) return@evaluateJavascript

            val hora = SimpleDateFormat("hh:mm a", Locale("es", "CO")).format(Date())
            val anterior = store.ultimaRevision
            val vistos = store.vistos(clave())
            val primera = foto.isEmpty()
            val ahora = System.currentTimeMillis()
            val nuevos = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.getString("id")
                if (!foto.containsKey(id) && store.pasaFiltro(o)) {
                    nuevos.add(o)
                    if (!vistos.containsKey(id) && !primera) {
                        val p = o.optString("p")
                        store.agregarHistorial(
                            "${SimpleDateFormat("dd/MM hh:mm a", Locale("es", "CO")).format(Date())} · 🆕 ${o.optString("t")}" +
                                (if (p.isNotBlank()) " · $$p" else "") + "\n" + o.optString("u"),
                        )
                    }
                }
                if (!vistos.containsKey(id)) vistos[id] = ahora
            }
            store.guardarVistos(vistos, clave())
            val filtrados = JSONArray()
            for (i in 0 until arr.length()) if (store.pasaFiltro(arr.getJSONObject(i))) filtrados.put(arr.getJSONObject(i))
            store.registrarFichas(filtrados)
            if (pestana == 0) store.ultimaRevision = hora

            val desde = if (anterior.isNotBlank()) " desde las $anterior" else ""
            if (modoRevision) {
                modoRevision = false
                reloj.removeCallbacksAndMessages(null)
                when {
                    primera -> {
                        prepararLista("✅ Primera revisión", 0)
                        lista.addView(vacio("Guardé ${filtrados.length()} carros publicados hoy que cumplen sus ajustes.\nDesde la próxima vez le muestro solo los nuevos."))
                    }
                    nuevos.isEmpty() -> {
                        prepararLista("Nada nuevo", 0)
                        lista.addView(vacio("Sin carros nuevos$desde.\n${filtrados.length()} publicados hoy que cumplen sus ajustes, todos ya vistos."))
                    }
                    else -> {
                        prepararLista("🆕 ${nuevos.size} nuevo(s)$desde", 0)
                        nuevos.forEach { lista.addView(tarjeta(it, true)) }
                        web.evaluateJavascript(jsResaltar(nuevos.map { it.getString("id") }), null)
                    }
                }
                lista.addView(Estilo.espacio(this, 10f))
                lista.addView(Estilo.boton(this, "Ver TuCarro hoy completo") { ponerVista(V_WEB, 2) })
            } else if (vista == V_WEB) {
                when {
                    primera -> mostrarBanner("Primera revisión: guardé ${arr.length()} carros. Desde ahora le marco los nuevos.")
                    nuevos.isEmpty() -> mostrarBanner("Sin carros nuevos$desde · ${arr.length()} en pantalla")
                    else -> {
                        mostrarBanner("🆕 ${nuevos.size} nuevo(s)$desde · marcados en naranja")
                        web.evaluateJavascript(jsResaltar(nuevos.map { it.getString("id") }), null)
                    }
                }
            }
        }
    }
}
