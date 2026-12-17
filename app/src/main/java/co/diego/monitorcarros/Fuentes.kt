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
          var out=[], seen={};
          var as=document.querySelectorAll('a[href]');
          for (var i=0;i<as.length;i++){
            var a=as[i], h=a.href||'';
            if(h.indexOf('carroya.com')<0) continue;
            var m=h.match(/[\/\-_](\d{6,})(?:[\/?#]|$)/); if(!m) continue;
            var id='CY'+m[1]; if(seen[id]) continue;
            var card=a, k=0;
            while(card && k<7 && (card.innerText||'').indexOf('$')<0){ card=card.parentElement; k++; }
            if(!card) continue;
            var tx=card.innerText||''; if(tx.indexOf('$')<0 || tx.length>900) continue;
            var lines=tx.split('\n').map(function(x){return x.trim();}).filter(function(x){return x.length>0&&x.length<90;});
            var p='',t='',yr='',km='',loc='';
            lines.forEach(function(l){
              if(!p){ var pm=l.match(/\$\s?([\d.]{5,})/); if(pm){ p=pm[1]; return; } }
              if(!km && /\bkm\b/i.test(l)){ km=l; return; }
              if(!yr && /^(19|20)\d{2}$/.test(l)){ yr=l; return; }
              if(!t && l.length>4 && !/^\d/.test(l) && !/^\$/.test(l)){ t=l; return; }
              if(!loc && l.length>3) loc=l;
            });
            if(!t) continue;
            var img=card.querySelector('img');
            seen[id]=1;
            out.push({id:id,t:t.substring(0,90),p:p,u:h.split('?')[0],img:img?(img.currentSrc||img.src||''):'',
                      a:[yr,km].filter(function(x){return x;}).join(' · '),l:loc,f:'CarroYa'});
          }
          return JSON.stringify(out);
        })()
    """.trimIndent()

    private fun ciudad(store: Store): String =
        TuCarro.slug(store.ciudades.split(",").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "bucaramanga")

    fun pasos(store: Store): List<Paso> = listOf(
        Paso("TuCarro", TuCarro.url(store, 1), MainActivity.JS_LISTA, "vistosWeb0", "carros.tucarro.com.co"),
        Paso("CarroYa", "https://www.carroya.com/carros/usados/${ciudad(store)}/", JS_CARROYA, "vistosCY", "carroya.com"),
        Paso("CarroYa", "https://www.carroya.com/camionetas/usados/${ciudad(store)}/", JS_CARROYA, "vistosCY", "carroya.com"),
    )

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
