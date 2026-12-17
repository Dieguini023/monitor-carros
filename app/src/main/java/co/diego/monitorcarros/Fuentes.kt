package co.diego.monitorcarros

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Una página que se revisa con un toque del usuario (TuCarro, CarroYa…). */
data class Paso(val nombre: String, val url: String, val js: String, val clave: String, val marca: String)

object Fuentes {
    /** Lee las tarjetas de CarroYa (página armada con JavaScript). */
    val JS_CARROYA = """
        (function(){
          function hash(x){var h=0;for(var i=0;i<x.length;i++){h=((h<<5)-h)+x.charCodeAt(i);h|=0;}return Math.abs(h);}
          // precio de carro: $ 65.000.000 / $65,000,000 / $ 65 000 000 / $65000000 / 65.000.000 COP
          var RX=/(?:\$|COP)\s?(\d{2,3}(?:[.,'\s\u00a0]\d{3}){2}|\d{8,9})(?!\d)/, RXG=/(?:\$|COP)\s?(?:\d{2,3}(?:[.,'\s\u00a0]\d{3}){2}|\d{8,9})(?!\d)/g;
          var MARCAS=/(chevrolet|renault|mazda|kia|toyota|nissan|hyundai|ford|volkswagen|suzuki|honda|mitsubishi|jeep|bmw|mercedes|audi|peugeot|citro[eë]n|fiat|byd|jac|chery|subaru|volvo|dodge|ram|mini|ssangyong|kgm|dfsk|great wall|haval|mg|seat|skoda|land rover|porsche|lexus|chrysler|changan|jetour|foton|isuzu|daihatsu|cupra|tesla|geely|gwm|baic)/i;
          var NO=/(certificad|destacad|financ|cuota|nuevo|usado|oferta|precio|vendid|reserv|garant|ver m[aá]s|contactar|whatsapp)/i;
          function cuantos(el){return ((el.innerText||'').match(RXG)||[]).length;}
          var out=[], seen={}, usados=[];
          var all=document.body?document.body.querySelectorAll('*'):[];
          for(var i=0;i<all.length;i++){
            var e=all[i];
            if(e.children.length>2) continue;
            var tx=(e.innerText||e.textContent||'');
            if(tx.length>40 || !RX.test(tx)) continue;
            // subir mientras el contenedor tenga un solo precio: ese es la tarjeta del carro
            var card=e;
            while(card.parentElement && card.parentElement!==document.body && cuantos(card.parentElement)===1) card=card.parentElement;
            if(usados.indexOf(card)>=0) continue;
            usados.push(card);
            var ct=card.innerText||''; if(ct.length<15 || ct.length>1200) continue;
            var lines=ct.split('\n').map(function(x){return x.trim();}).filter(function(x){return x.length>0&&x.length<90;});
            var p='',t='',yr='',km='',loc='',tAlt='';
            lines.forEach(function(l){
              if(!p){ var pm=l.match(RX); if(pm){ var dg=pm[1].replace(/\D/g,''); p=dg.replace(/\B(?=(\d{3})+(?!\d))/g,'.'); return; } }
              if(!km && /\bkm\b/i.test(l) && /\d/.test(l)){ km=l; return; }
              if(!yr){ var ym=l.match(/^(19|20)\d{2}$/); if(ym){ yr=l; return; } }
              if(/^[\d$]/.test(l) || /km/i.test(l) || l.length<4) return;
              if(!t && MARCAS.test(l) && !NO.test(l)){ t=l; return; }
              if(!tAlt && !NO.test(l)){ tAlt=l; return; }
              if(!loc && !NO.test(l)) loc=l;
            });
            if(!t) t=tAlt; else if(!loc && tAlt && tAlt!==t) loc=tAlt;
            if(!t || !p) continue;
            if(!yr){ var y2=(t+' '+ct).match(/\b(19[5-9]\d|20[0-4]\d)\b/); if(y2) yr=y2[1]; }
            var a=card.querySelector('a[href]')||card.closest('a[href]');
            var u=a?a.href.split('?')[0]:location.href;
            var dm=a?a.href.match(/(\d{4,})/):null;
            var id='CY'+(dm?dm[1]:hash(t+'|'+p+'|'+km));
            if(seen[id]) continue; seen[id]=1;
            var img=card.querySelector('img');
            out.push({id:id,t:t.substring(0,90),p:p,u:u,img:img?(img.currentSrc||img.src||''):'',
                      a:[yr,km].filter(function(x){return x;}).join(' · '),l:loc,f:'CarroYa'});
          }
          return JSON.stringify(out);
        })()
    """.trimIndent()

    private fun ciudad(store: Store): String =
        TuCarro.slug(store.ciudades.split(",").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "bucaramanga")

    fun pasos(store: Store): List<Paso> = listOf(
        Paso("TuCarro", TuCarro.url(store, 1), MainActivity.JS_LISTA, "vistosWeb0", "carros.tucarro.com.co"),
        Paso("CarroYa", "https://www.carroya.com/carros-y-camionetas/usado/${ciudad(store)}", JS_CARROYA, "vistosCY", "carroya.com"),
    )

    /**
     * Para páginas que solo dibujan lo que está en pantalla (CarroYa):
     * se les dice que todo está a la vista, y así dibujan todos los carros.
     */
    const val JS_TODO_VISIBLE = "(function(){try{Object.defineProperty(document,'visibilityState',{get:function(){return 'visible';}});Object.defineProperty(document,'hidden',{get:function(){return false;}});}catch(e){}" +
        "var O=window.IntersectionObserver;if(!O)return;function V(cb,opt){var o=new O(cb,opt);var ob=o.observe.bind(o);" +
        "o.observe=function(el){ob(el);setTimeout(function(){try{var r=el.getBoundingClientRect();cb([{isIntersecting:true,intersectionRatio:1,target:el,boundingClientRect:r,intersectionRect:r,rootBounds:null,time:Date.now()}],o);}catch(e){}},60);};return o;}" +
        "V.prototype=O.prototype;window.IntersectionObserver=V;})();"

    fun prepararWeb(w: android.webkit.WebView) {
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, JS_TODO_VISIBLE, setOf("https://www.carroya.com", "https://carroya.com"))
            }
        } catch (e: Exception) {
            // si el celular no lo soporta, se sigue igual
        }
    }

    /** Texto visible de la lista (para el diagnóstico). */
    const val JS_TEXTO = "(function(){var t=document.body?document.body.innerText:'';var i=t.search(/resultado|veh[ií]culos encontrados|\\$/i);if(i<0)i=0;return location.href+'\\n'+t.length+'\\n'+t.substring(i,i+3000);})()"

    /** Baja hasta el final para que la página cargue más carros antes de leer. */
    const val JS_BAJAR = "window.scrollTo(0, document.body ? document.body.scrollHeight : 0); true"
    const val JS_ARRIBA = "window.scrollTo(0, 0); true"
    /** Baja una pantalla; devuelve true si ya llegó al final. */
    const val JS_PASITO = "(function(){var y=window.scrollY;window.scrollBy(0, Math.max(300, window.innerHeight*0.8));return (window.scrollY===y)||(window.innerHeight+window.scrollY>=document.body.scrollHeight-5);})()"

    /** Junta lo leído en cada parada sin repetir. Devuelve cuántos agregó. */
    fun juntar(acum: LinkedHashMap<String, JSONObject>, res: String?): Int {
        val arr = try {
            JSONArray(org.json.JSONTokener(res).nextValue() as String)
        } catch (e: Exception) {
            JSONArray()
        }
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id")
            if (id.isNotBlank() && !acum.containsKey(id)) {
                acum[id] = o
                n++
            }
        }
        return n
    }

    class Resultado(val filtrados: JSONArray, val nuevos: List<JSONObject>, val primera: Boolean)

    /** Compara con lo ya visto, guarda en Detectados lo que cumple Ajustes y devuelve lo nuevo. */
    fun procesar(store: Store, paso: Paso, arr: JSONArray, foto: Map<String, Long>): Resultado {
        val vistos = store.vistos(paso.clave)
        val primera = foto.isEmpty()
        val ahora = System.currentTimeMillis()
        val filtrados = JSONArray()
        val nuevos = mutableListOf<JSONObject>()
        val hora = SimpleDateFormat("dd/MM hh:mm a", Locale("es", "CO")).format(Date())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id")
            val pasa = store.pasaFiltro(o)
            if (pasa) filtrados.put(o)
            if (pasa && !primera && !foto.containsKey(id)) {
                nuevos.add(o)
                if (!vistos.containsKey(id)) {
                    val p = o.optString("p")
                    store.agregarHistorial("$hora · 🆕 [${paso.nombre}] ${o.optString("t")}" + (if (p.isNotBlank()) " · $$p" else "") + "\n" + o.optString("u"))
                }
            }
            if (!vistos.containsKey(id)) vistos[id] = ahora
        }
        store.guardarVistos(vistos, paso.clave)
        store.registrarFichas(filtrados)
        return Resultado(filtrados, nuevos, primera)
    }
}
