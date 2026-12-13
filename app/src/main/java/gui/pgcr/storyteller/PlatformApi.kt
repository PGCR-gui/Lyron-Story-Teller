package gui.pgcr.storyteller

import androidx.compose.ui.graphics.ImageBitmap

// ---------------------------------------------------------------------------
// Camada de plataforma (parte comum): contratos que o resto do app usa no lugar de APIs do Android.
// Cada plataforma fornece a sua implementação: PlatformAndroid.kt (celular/tablet) e, no projeto desktop/,
// a versão do Windows. Este arquivo não pode importar nada de android.*.
// ---------------------------------------------------------------------------

/**
 * Armazenamento chave-valor persistente (no Android: SharedPreferences; no Windows: arquivo JSON).
 * A forma da API imita a do SharedPreferences de propósito, para a troca nos chamadores ser mínima.
 */
internal interface KeyValueStore {
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun getStringSet(key: String, defValue: Set<String>?): Set<String>?
    fun contains(key: String): Boolean

    /** Começa uma edição; nada é gravado até chamar [KeyValueEditor.apply] (ou [KeyValueEditor.commit]). */
    fun edit(): KeyValueEditor
}

internal interface KeyValueEditor {
    fun putString(key: String, value: String?): KeyValueEditor
    fun putInt(key: String, value: Int): KeyValueEditor
    fun putLong(key: String, value: Long): KeyValueEditor
    fun putFloat(key: String, value: Float): KeyValueEditor
    fun putBoolean(key: String, value: Boolean): KeyValueEditor
    fun putStringSet(key: String, values: Set<String>?): KeyValueEditor
    fun remove(key: String): KeyValueEditor
    fun clear(): KeyValueEditor

    /** Grava sem bloquear. */
    fun apply()

    /** Grava e espera terminar; devolve se deu certo. */
    fun commit(): Boolean
}

/** Memória que uma imagem decodificada ocupa (4 bytes por pixel). */
internal fun ImageBitmap.byteSize(): Int = width * height * 4

/**
 * Cache em memória que descarta os menos usados quando passa de [maxWeight]. Versão comum do android.util.LruCache:
 * [weigher] diz quanto cada valor pesa (padrão 1 = conta entradas; para imagens use [byteSize]).
 */
internal class LruMemoryCache<K : Any, V : Any>(
    private val maxWeight: Int,
    private val weigher: (V) -> Int = { 1 }
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var weight = 0

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun put(key: K, value: V) {
        map.put(key, value)?.let { weight -= weigher(it) }
        weight += weigher(value)
        val iterator = map.entries.iterator()
        while (weight > maxWeight && iterator.hasNext()) {
            val eldest = iterator.next()
            weight -= weigher(eldest.value)
            iterator.remove()
        }
    }

    @Synchronized
    fun evictAll() {
        map.clear()
        weight = 0
    }
}
