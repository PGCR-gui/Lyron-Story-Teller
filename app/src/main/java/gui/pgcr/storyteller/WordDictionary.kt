package gui.pgcr.storyteller

import android.content.Context

/** Maior palavra guardada no dicionário (a maior grade do caça-palavras tem 12 colunas). */
internal const val DICT_MAX_LEN = 12

/**
 * Dicionário de português (assets/dictionary/lexico.txt + verbos.txt). Serve para validar as palavras extras
 * do Caça-Palavras: qualquer palavra do dicionário achada na grade, mesmo fora da lista, vale como bônus.
 *
 * As chaves são a forma "limpa" (a–z, sem acento, como em [stripAccents]); o valor é a grafia com acento.
 * Carregar lê ~150 mil linhas: chame fora da thread principal (o resultado fica em cache depois da 1ª vez).
 */
internal class WordDictionary private constructor(private val map: HashMap<String, String>) {
    val size: Int get() = map.size

    /**
     * Grafia (com acento) de [key] se ela for uma palavra do dicionário, ou null. Plurais simples
     * (-s, -es, -ns) também valem, já que o dicionário só traz as formas de dicionário.
     */
    fun lookup(key: String): String? {
        if (key.length < INDEX_MIN_LEN || key.length > DICT_MAX_LEN) return null
        map[key]?.let { return it }
        if (key.endsWith("ns")) {
            map[key.dropLast(2) + "m"]?.let { return it.dropLast(1) + "ns" }
        }
        if (key.endsWith("es")) {
            map[key.dropLast(2)]?.let { return it + "es" }
        }
        if (key.endsWith("s")) {
            map[key.dropLast(1)]?.let { return it + "s" }
        }
        return null
    }

    fun contains(key: String): Boolean = lookup(key) != null

    companion object {
        private val lock = Any()

        @Volatile
        private var cached: WordDictionary? = null

        fun load(context: Context): WordDictionary {
            cached?.let { return it }
            synchronized(lock) {
                cached?.let { return it }
                val map = HashMap<String, String>(200_000)
                for (name in listOf("lexico.txt", "verbos.txt")) {
                    runCatching {
                        context.applicationContext.assets.open("dictionary/$name")
                            .bufferedReader(Charsets.UTF_8)
                            .useLines { lines ->
                                for (raw in lines) {
                                    val w = raw.trim().trimStart('\uFEFF').lowercase()
                                    if (w.length < INDEX_MIN_LEN || w.length > DICT_MAX_LEN) continue
                                    val key = stripAccents(w)
                                    if (key.length != w.length || !key.all { it in 'a'..'z' }) continue
                                    if (!map.containsKey(key)) map[key] = w
                                }
                            }
                    }
                }
                val dict = WordDictionary(map)
                cached = dict
                return dict
            }
        }
    }
}
